package com.daemon.ghostnet.core.transport

import android.bluetooth.BluetoothManager
import android.content.Context
import android.net.wifi.WifiManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

public enum class Radio { BLUETOOTH, WIFI }

public data class RadioStatus(public val bluetoothOn: Boolean = true, public val wifiOn: Boolean = true) {
    public fun isOn(radio: Radio): Boolean = if (radio == Radio.BLUETOOTH) bluetoothOn else wifiOn
}

/** Shows Android's own enable prompt for [radio]. Returns false when no prompt could be shown. */
public fun interface RadioEnabler {
    public fun request(radio: Radio): Boolean
}

/**
 * Decides when to ask Android to turn a radio back on.
 *
 * Android does not let apps switch Wi-Fi or Bluetooth on silently, so the only allowed route is the
 * system prompt. The policy asks at once when a radio goes off, then backs off so a user who keeps
 * declining is not nagged.
 */
public object RadioEnablePolicy {
    public const val RETRY_MS: Long = 30_000
    public const val QUIET_MS: Long = 300_000
    public const val BURST: Int = 3

    /** [requests] counts prompts since the radio was last seen on. */
    public fun due(on: Boolean, now: Long, lastRequestAt: Long?, requests: Int): Boolean {
        if (on) return false
        if (lastRequestAt == null) return true
        val wait = if (requests >= BURST) QUIET_MS else RETRY_MS
        return now - lastRequestAt >= wait
    }
}

/** Watches Wi-Fi and Bluetooth and asks for them to be turned on while the network is wanted. */
public class RadioGuard(context: Context, private val clock: () -> Long) {
    private val bluetooth = context.getSystemService(BluetoothManager::class.java)?.adapter
    private val wifi = context.applicationContext.getSystemService(WifiManager::class.java)
    private val mutableStatus = MutableStateFlow(RadioStatus())
    public val status: StateFlow<RadioStatus> = mutableStatus.asStateFlow()
    @Volatile public var enabler: RadioEnabler? = null
    private val lastRequest = mutableMapOf<Radio, Long>()
    private val requests = mutableMapOf<Radio, Int>()

    public fun read(): RadioStatus {
        val value = RadioStatus(
            bluetoothOn = bluetooth == null || bluetooth.isEnabled,
            wifiOn = wifi == null || wifi.isWifiEnabled,
        )
        mutableStatus.value = value
        return value
    }

    /** Call about every few seconds while the network is wanted and the app can show UI. */
    @Synchronized public fun ensure(wanted: Set<Radio>) {
        val value = read()
        val prompt = enabler
        for (radio in Radio.entries) {
            if (value.isOn(radio)) { requests[radio] = 0; lastRequest.remove(radio); continue }
            if (radio !in wanted || prompt == null) continue
            val now = clock()
            if (!RadioEnablePolicy.due(false, now, lastRequest[radio], requests[radio] ?: 0)) continue
            if (prompt.request(radio)) { lastRequest[radio] = now; requests[radio] = (requests[radio] ?: 0) + 1 }
        }
    }
}
