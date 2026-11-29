package com.daemon.ghostnet.core.transport

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.LinkProperties
import android.net.wifi.SoftApConfiguration
import android.net.wifi.WifiManager
import android.net.wifi.WifiNetworkSpecifier
import android.os.Build
import android.os.Handler
import android.os.Looper
import com.daemon.ghostnet.core.mesh.ConnectionMode
import com.daemon.ghostnet.core.mesh.MeshFailure
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.net.NetworkInterface
import java.util.concurrent.ConcurrentHashMap

/** Local-only AP lifecycle plus explicitly accepted, encrypted offers from known contacts. */
@SuppressLint("MissingPermission")
public class HotspotTransport(private val context: Context, private val scope: CoroutineScope, private val lan: LanTransport) {
    private val wifi = context.getSystemService(WifiManager::class.java)
    private val connectivity = context.getSystemService(ConnectivityManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private val mutableState = MutableStateFlow(AdapterSnapshot("HOTSPOT"))
    public val state: StateFlow<AdapterSnapshot> = mutableState.asStateFlow()
    private var reservation: WifiManager.LocalOnlyHotspotReservation? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private var generation = 0L
    private val offers = ConcurrentHashMap<String,Pair<Long,String>>()
    public fun offeredPeers(): List<String> { offers.entries.removeAll { it.value.first <= System.currentTimeMillis() }; return offers.keys.sorted() }
    public fun offer(peerId: String, payload: String) {
        if(payload.toByteArray().size > 1000 || offers.size >= 8) return
        try { validate(JSONObject(payload)); offers[peerId] = System.currentTimeMillis()+120_000 to payload }
        catch (_: org.json.JSONException) { return } catch (_: MeshFailure) { return }
        mutableState.value = mutableState.value.copy(detail = "INVITE_RECEIVED",candidates = offers.keys.sorted())
    }
    private fun availability(): String? = when {
        Build.VERSION.SDK_INT < 33 || wifi == null -> "UNSUPPORTED"
        context.checkSelfPermission(Manifest.permission.NEARBY_WIFI_DEVICES) != PackageManager.PERMISSION_GRANTED -> "PERMISSION_REQUIRED"
        else -> null
    }
    public fun refresh(): AdapterSnapshot {
        val unavailable = availability()
        if(unavailable != null) mutableState.value = AdapterSnapshot("HOTSPOT",unavailable)
        else if(mutableState.value.state in listOf("UNSUPPORTED","PERMISSION_REQUIRED")) mutableState.value = AdapterSnapshot("HOTSPOT")
        return mutableState.value
    }
    public fun start() { handler.post {
        val blocked = availability()
        if(blocked != null) { mutableState.value = AdapterSnapshot("HOTSPOT",blocked); return@post }
        if(reservation != null || mutableState.value.state == "STARTING") return@post
        val attempt = ++generation
        mutableState.value = AdapterSnapshot("HOTSPOT","STARTING")
        try {
            wifi?.startLocalOnlyHotspot(object : WifiManager.LocalOnlyHotspotCallback() {
                override fun onStarted(value: WifiManager.LocalOnlyHotspotReservation) {
                    if(attempt != generation) { value.close(); return }
                    reservation = value; lan.setHotspotHost(true); lan.start()
                    val config = value.softApConfiguration
                    mutableState.value = AdapterSnapshot("HOTSPOT","HOSTING",networkName = config.ssid ?: "",networkPassword = config.passphrase ?: "")
                }
                override fun onStopped() { if(attempt == generation) { reservation = null; lan.setHotspotHost(false);lan.closeMode(ConnectionMode.HOTSPOT); mutableState.value = AdapterSnapshot("HOTSPOT") } }
                override fun onFailed(reason: Int) { if(attempt == generation) mutableState.value = AdapterSnapshot("HOTSPOT","ERROR",errorCode = "HOTSPOT_START_$reason") }
            },handler)
            scope.launch { delay(15_000); if(attempt == generation && mutableState.value.state == "STARTING") { stop(); mutableState.value = AdapterSnapshot("HOTSPOT","ERROR",errorCode = "HOTSPOT_TIMEOUT") } }
        } catch (_: SecurityException) { mutableState.value = AdapterSnapshot("HOTSPOT","PERMISSION_REQUIRED") }
    } }
    public fun invitation(): String {
        val config = reservation?.softApConfiguration ?: throw MeshFailure("HOTSPOT_NOT_RUNNING")
        if(lan.port == 0) throw MeshFailure("HOTSPOT_STARTING")
        val addresses = NetworkInterface.getNetworkInterfaces().toList().flatMap { it.inetAddresses.toList() }
            .filter { it.isSiteLocalAddress && !it.isLoopbackAddress }.mapNotNull { it.hostAddress }.distinct().take(4)
        return JSONObject().put("ssid",config.ssid).put("password",config.passphrase ?: "")
            .put("security",config.securityType).put("port",lan.port).put("addresses",JSONArray(addresses)).toString()
    }
    private fun validate(offer: JSONObject) {
        val ssid = offer.getString("ssid"); val password = offer.getString("password")
        if(ssid.isBlank() || ssid.toByteArray().size > 32 || password.length > 128 || offer.getInt("port") !in 0..65535 || offer.getJSONArray("addresses").length() > 4 || (offer.getJSONArray("addresses").length() > 0 && offer.getInt("port") == 0)) throw MeshFailure("INVALID_NETWORK_INVITE")
    }
    public fun accept(peerId: String) {
        val record = offers.remove(peerId)?.takeIf { it.first > System.currentTimeMillis() } ?: throw MeshFailure("NETWORK_INVITE_EXPIRED")
        join(record.second,peerId)
    }
    public fun join(payload: String, peerId: String = "") { handler.post {
        if(availability() != null) { mutableState.value = AdapterSnapshot("HOTSPOT",availability() ?: "UNSUPPORTED"); return@post }
        try {
            if(payload.length > 1500) throw MeshFailure("INVALID_NETWORK_INVITE")
            val details = JSONObject(payload); validate(details)
            val ssid = details.getString("ssid"); val password = details.getString("password")
            val builder = WifiNetworkSpecifier.Builder().setSsid(ssid)
            if(password.isNotEmpty()) {
                if(details.optInt("security") == SoftApConfiguration.SECURITY_TYPE_WPA3_SAE) builder.setWpa3Passphrase(password)
                else builder.setWpa2Passphrase(password)
            }
            networkCallback?.let { try { connectivity?.unregisterNetworkCallback(it) } catch (_: IllegalArgumentException) { } }
            val attempt = ++generation
            val gatewayDialed = java.util.concurrent.atomic.AtomicBoolean(false)
            fun connectGateway(network: Network, properties: LinkProperties?) {
                if(details.getJSONArray("addresses").length() != 0 || attempt != generation) return
                val gateway = properties?.routes?.firstOrNull { it.isDefaultRoute && it.gateway?.isSiteLocalAddress == true }?.gateway?.hostAddress ?: return
                if(gatewayDialed.compareAndSet(false,true)) lan.connect(gateway,LanTransport.PORT,network,ConnectionMode.HOTSPOT,peerId)
            }
            mutableState.value = AdapterSnapshot("HOTSPOT","CONNECTING")
            val callback = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    if(attempt != generation) return
                    lan.setJoinedNetwork(network); lan.start()
                    val addresses = details.getJSONArray("addresses")
                    for(i in 0 until addresses.length()) lan.connect(addresses.getString(i),details.getInt("port"),network,ConnectionMode.HOTSPOT,peerId)
                    connectGateway(network,connectivity?.getLinkProperties(network))
                    mutableState.value = AdapterSnapshot("HOTSPOT","JOINED",networkName = ssid)
                }
                override fun onLinkPropertiesChanged(network: Network, properties: LinkProperties) { connectGateway(network,properties) }
                override fun onUnavailable() { if(attempt == generation) mutableState.value = AdapterSnapshot("HOTSPOT","ERROR",errorCode = "HOTSPOT_JOIN_FAILED") }
                override fun onLost(network: Network) { if(attempt == generation) { lan.setJoinedNetwork(null);lan.closeMode(ConnectionMode.HOTSPOT); mutableState.value = AdapterSnapshot("HOTSPOT","ERROR",errorCode = "HOTSPOT_LOST") } }
            }
            networkCallback = callback
            connectivity?.requestNetwork(NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).setNetworkSpecifier(builder.build()).build(),callback,30_000)
        } catch (_: SecurityException) { mutableState.value = AdapterSnapshot("HOTSPOT","PERMISSION_REQUIRED") }
        catch (_: IllegalArgumentException) { mutableState.value = AdapterSnapshot("HOTSPOT","ERROR",errorCode = "INVALID_NETWORK_INVITE") }
        catch (_: org.json.JSONException) { mutableState.value = AdapterSnapshot("HOTSPOT","ERROR",errorCode = "INVALID_NETWORK_INVITE") }
        catch (_: MeshFailure) { mutableState.value = AdapterSnapshot("HOTSPOT","ERROR",errorCode = "INVALID_NETWORK_INVITE") }
    } }
    public fun stop() { handler.post {
        generation++
        lan.closeMode(ConnectionMode.HOTSPOT)
        reservation?.close(); reservation = null
        networkCallback?.let { try { connectivity?.unregisterNetworkCallback(it) } catch (_: IllegalArgumentException) { } }; networkCallback = null
        lan.setHotspotHost(false); lan.setJoinedNetwork(null); offers.clear()
        mutableState.value = AdapterSnapshot("HOTSPOT")
    } }
}
