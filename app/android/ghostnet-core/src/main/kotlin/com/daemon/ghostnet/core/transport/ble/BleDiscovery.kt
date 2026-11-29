package com.daemon.ghostnet.core.transport.ble

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.bluetooth.le.AdvertiseCallback
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertiseSettings
import android.bluetooth.le.BluetoothLeAdvertiser
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelUuid
import android.os.SystemClock
import com.daemon.ghostnet.core.peers.DiscoveryAdvertisement
import com.daemon.ghostnet.core.peers.DiscoverySnapshot
import com.daemon.ghostnet.core.peers.DiscoveryState
import com.daemon.ghostnet.core.peers.DiscoveryTransport
import com.daemon.ghostnet.core.peers.PeerTable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.security.SecureRandom
import java.util.UUID

/** All radio operations and callback updates are serialized on the main dispatcher. */
@SuppressLint("MissingPermission") // Checked at every entry and tick; SecurityException handles revocation races.
public class BleDiscovery(private val context: Context) : DiscoveryTransport {
    public var onSighting: ((android.bluetooth.BluetoothDevice, String) -> Unit)? = null
    public var onRadioLost: (() -> Unit)? = null
    public fun identify(token: String, name: String, publicId: String) { handler.post { table.identify(token, name, publicId); mutableState.value = mutableState.value.copy(peers = table.snapshot(mutableState.value.state == DiscoveryState.DISCOVERING)) } }
    private val handler = Handler(Looper.getMainLooper())
    private val table = PeerTable(SystemClock::elapsedRealtime)
    private val mutableState = MutableStateFlow(DiscoverySnapshot(DiscoveryState.IDLE))
    override val state: StateFlow<DiscoverySnapshot> = mutableState.asStateFlow()
    private val uuid = ParcelUuid(UUID.fromString(DiscoveryAdvertisement.SERVICE_UUID))
    private var scanner: BluetoothLeScanner? = null
    private var advertiser: BluetoothLeAdvertiser? = null
    private var scanCallback: ScanCallback? = null
    private var advertiseCallback: AdvertiseCallback? = null
    private var deadline = 0L
    private var lastStart = Long.MIN_VALUE
    private var denied = false
    private var blocked = false
    private var ownToken: String? = null
    public val localToken: String? get() = ownToken

    private val bluetoothReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == BluetoothAdapter.ACTION_STATE_CHANGED) {
                release()
                onRadioLost?.invoke()
                publishAvailability()
            }
        }
    }

    init {
        val filter = IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED)
        // Bluetooth broadcasts originate from a privileged system process, not necessarily the system UID.
        if (Build.VERSION.SDK_INT >= 33) {
            context.registerReceiver(bluetoothReceiver, filter, Context.RECEIVER_EXPORTED)
        } else {
            context.registerReceiver(bluetoothReceiver, filter)
        }
        // The first externally visible snapshot must reflect the OS, not an assumed idle radio.
        publishAvailability()
    }

    override suspend fun refresh(): DiscoverySnapshot = withContext(Dispatchers.Main.immediate) {
        val availability = availability()
        if (availability != DiscoveryState.IDLE) {
            release()
            onRadioLost?.invoke()
            publishAvailability()
        } else if (mutableState.value.state != DiscoveryState.DISCOVERING) {
            publishAvailability()
        }
        mutableState.value
    }

    override suspend fun permissionDenied(permanently: Boolean): DiscoverySnapshot = withContext(Dispatchers.Main.immediate) {
        denied = true
        blocked = permanently
        release()
        publishAvailability()
        mutableState.value
    }

    override suspend fun start(): DiscoverySnapshot = withContext(Dispatchers.Main.immediate) {
        if (mutableState.value.state == DiscoveryState.DISCOVERING) return@withContext mutableState.value
        if (availability() != DiscoveryState.IDLE) {
            publishAvailability()
            return@withContext mutableState.value
        }
        val now = SystemClock.elapsedRealtime()
        if (lastStart != Long.MIN_VALUE && now - lastStart < RESTART_GUARD_MS) {
            mutableState.value = DiscoverySnapshot(DiscoveryState.ERROR, errorCode = "SCAN_COOLDOWN")
            return@withContext mutableState.value
        }
        denied = false
        blocked = false
        table.clear()
        val token = DiscoveryAdvertisement.encode(ByteArray(8).also { SecureRandom().nextBytes(it) })
        ownToken = DiscoveryAdvertisement.decode(token)
        try {
            val adapter = adapter() ?: return@withContext publishAvailability()
            scanner = adapter.bluetoothLeScanner
            if (scanner == null) return@withContext fail("SCANNER_UNAVAILABLE")
            deadline = now + SESSION_MS
            lastStart = now
            mutableState.value = DiscoverySnapshot(
                DiscoveryState.DISCOVERING,
                canAdvertise = adapter.isMultipleAdvertisementSupported,
                remainingSeconds = 60,
            )
            val callback = object : ScanCallback() {
                override fun onScanResult(callbackType: Int, result: ScanResult) {
                    handler.post {
                        if (scanCallback !== this || mutableState.value.state != DiscoveryState.DISCOVERING) return@post
                        val peerToken = DiscoveryAdvertisement.decode(result.scanRecord?.getServiceData(uuid)) ?: return@post
                        if (peerToken == ownToken) return@post
                        table.observe(peerToken, result.rssi)
                        onSighting?.invoke(result.device, peerToken)
                        publishPeers()
                    }
                }

                override fun onScanFailed(errorCode: Int) {
                    handler.post {
                        if (scanCallback === this) fail("SCAN_FAILED_$errorCode")
                    }
                }
            }
            scanCallback = callback
            val filter = ScanFilter.Builder()
                .setServiceData(uuid, byteArrayOf(DiscoveryAdvertisement.VERSION), byteArrayOf(0xff.toByte()))
                .build()
            scanner?.startScan(listOf(filter), ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_BALANCED).build(), callback)
            advertiser = if (adapter.isMultipleAdvertisementSupported) adapter.bluetoothLeAdvertiser else null
            advertiser?.let { radio ->
                val callbackAd = object : AdvertiseCallback() {
                    override fun onStartSuccess(settingsInEffect: AdvertiseSettings?) {
                        handler.post {
                            if (advertiseCallback === this && mutableState.value.state == DiscoveryState.DISCOVERING) {
                                mutableState.value = mutableState.value.copy(advertising = true)
                            }
                        }
                    }

                    override fun onStartFailure(errorCode: Int) {
                        handler.post {
                            if (advertiseCallback === this) {
                                mutableState.value = mutableState.value.copy(advertising = false, errorCode = "ADVERTISE_FAILED_$errorCode")
                            }
                        }
                    }
                }
                advertiseCallback = callbackAd
                val settings = AdvertiseSettings.Builder()
                    .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_BALANCED)
                    .setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_MEDIUM)
                    .setConnectable(true).setTimeout(SESSION_MS.toInt()).build()
                val data = AdvertiseData.Builder().setIncludeDeviceName(false).addServiceData(uuid, token).build()
                radio.startAdvertising(settings, data, callbackAd)
            }
            handler.postDelayed(tick, 1_000)
        } catch (_: SecurityException) {
            fail("PERMISSION_REVOKED")
        } catch (_: IllegalStateException) {
            fail("RADIO_UNAVAILABLE")
        } catch (_: IllegalArgumentException) {
            fail("INVALID_RADIO_CONFIGURATION")
        }
        mutableState.value
    }

    override suspend fun stop(): DiscoverySnapshot = withContext(Dispatchers.Main.immediate) {
        release()
        publishAvailability()
    }

    private val tick = object : Runnable {
        override fun run() {
            if (availability() != DiscoveryState.IDLE || SystemClock.elapsedRealtime() >= deadline) {
                if (availability() != DiscoveryState.IDLE) onRadioLost?.invoke()
                release()
                publishAvailability()
                return
            }
            publishPeers()
            handler.postDelayed(this, 1_000)
        }
    }

    private fun publishPeers() {
        mutableState.value = mutableState.value.copy(
            peers = table.snapshot(true),
            remainingSeconds = ((deadline - SystemClock.elapsedRealtime()).coerceAtLeast(0) / 1_000).toInt(),
        )
    }

    private fun publishAvailability(): DiscoverySnapshot {
        val current = availability()
        val canAdvertise = try { current == DiscoveryState.IDLE && adapter()?.isMultipleAdvertisementSupported == true } catch (_: SecurityException) { false }
        return DiscoverySnapshot(
            current, canAdvertise = canAdvertise, peers = table.snapshot(false),
            errorCode = if (current == DiscoveryState.PERMISSION_DENIED && blocked) "PERMISSION_BLOCKED" else null,
        ).also { mutableState.value = it }
    }

    private fun adapter(): BluetoothAdapter? = context.getSystemService(BluetoothManager::class.java)?.adapter

    private fun availability(): DiscoveryState {
        if (!context.packageManager.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH_LE) || adapter() == null) return DiscoveryState.UNSUPPORTED
        if (PERMISSIONS.any { context.checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }) {
            return if (denied) DiscoveryState.PERMISSION_DENIED else DiscoveryState.PERMISSION_REQUIRED
        }
        return try { if (adapter()?.isEnabled == true) DiscoveryState.IDLE else DiscoveryState.DISABLED } catch (_: SecurityException) { DiscoveryState.PERMISSION_REQUIRED }
    }

    private fun release() {
        handler.removeCallbacks(tick)
        val scan = scanCallback
        val ad = advertiseCallback
        scanCallback = null
        advertiseCallback = null
        try { if (scan != null) scanner?.stopScan(scan) } catch (_: SecurityException) { /* Permission revoked. */ } catch (_: IllegalStateException) { /* Radio disabled. */ }
        try { if (ad != null) advertiser?.stopAdvertising(ad) } catch (_: SecurityException) { /* Permission revoked. */ } catch (_: IllegalStateException) { /* Radio disabled. */ }
        scanner = null
        advertiser = null
        ownToken = null
    }

    private fun fail(code: String): DiscoverySnapshot {
        release()
        return DiscoverySnapshot(DiscoveryState.ERROR, errorCode = code).also { mutableState.value = it }
    }

    public companion object {
        public val PERMISSIONS: Array<String> = arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_ADVERTISE, Manifest.permission.BLUETOOTH_CONNECT)
        private const val SESSION_MS = 60_000L
        private const val RESTART_GUARD_MS = 10_000L
    }
}
