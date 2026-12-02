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
import com.daemon.ghostnet.core.mesh.HotspotControl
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

/**
 * Local-only AP lifecycle plus explicitly accepted, encrypted offers from known contacts.
 *
 * Hosting and joining are tracked separately. A phone whose radio supports station and access-point
 * operation together can do both (a hub); otherwise the network orchestrator keeps it to one.
 */
@SuppressLint("MissingPermission")
public class HotspotTransport(private val context: Context, private val scope: CoroutineScope, private val lan: LanTransport) : HotspotControl {
    private data class Part(val state: String = "IDLE", val errorCode: String = "", val name: String = "", val password: String = "")
    private val wifi = context.getSystemService(WifiManager::class.java)
    private val connectivity = context.getSystemService(ConnectivityManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private val mutableState = MutableStateFlow(AdapterSnapshot("HOTSPOT"))
    public val state: StateFlow<AdapterSnapshot> = mutableState.asStateFlow()
    private var reservation: WifiManager.LocalOnlyHotspotReservation? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private var hostGeneration = 0L
    private var joinGeneration = 0L
    @Volatile private var host = Part()
    @Volatile private var join = Part()
    private val offers = ConcurrentHashMap<String,Pair<Long,String>>()

    override val concurrent: Boolean get() = Build.VERSION.SDK_INT >= 30 && wifi?.isStaApConcurrencySupported == true
    override val hosting: Boolean get() = host.state == "HOSTING"
    override val hostStarting: Boolean get() = host.state == "STARTING"
    override val joined: Boolean get() = join.state == "JOINED"
    override val joining: Boolean get() = join.state == "CONNECTING"

    @Synchronized private fun publish() {
        val offered = offers.entries.filter { it.value.first > System.currentTimeMillis() }.map { it.key }.sorted()
        val inviteDetail = if (offered.isNotEmpty()) "INVITE_RECEIVED" else ""
        mutableState.value = when {
            host.state == "HOSTING" -> AdapterSnapshot("HOTSPOT","HOSTING",detail = if (join.state == "JOINED") "HUB" else inviteDetail,networkName = host.name,networkPassword = host.password,candidates = offered)
            host.state == "STARTING" -> AdapterSnapshot("HOTSPOT","STARTING",detail = inviteDetail,candidates = offered)
            join.state == "CONNECTING" -> AdapterSnapshot("HOTSPOT","CONNECTING",detail = inviteDetail,candidates = offered)
            join.state == "JOINED" -> AdapterSnapshot("HOTSPOT","JOINED",detail = inviteDetail,networkName = join.name,candidates = offered)
            join.state == "ERROR" -> AdapterSnapshot("HOTSPOT","ERROR",errorCode = join.errorCode,detail = inviteDetail,candidates = offered)
            host.state == "ERROR" -> AdapterSnapshot("HOTSPOT","ERROR",errorCode = host.errorCode,detail = inviteDetail,candidates = offered)
            else -> AdapterSnapshot("HOTSPOT",host.state,detail = inviteDetail,candidates = offered)
        }
    }
    private fun setHost(value: Part) { host = value; publish() }
    private fun setJoin(value: Part) { join = value; publish() }

    override fun offeredPeers(): List<String> { offers.entries.removeAll { it.value.first <= System.currentTimeMillis() }; return offers.keys.sorted() }
    public fun offer(peerId: String, payload: String) {
        if(payload.toByteArray().size > 1000 || offers.size >= 8) return
        try { validate(JSONObject(payload)); offers[peerId] = System.currentTimeMillis()+120_000 to payload }
        catch (_: org.json.JSONException) { return } catch (_: MeshFailure) { return }
        publish()
    }
    private fun availability(): String? = when {
        Build.VERSION.SDK_INT < 33 || wifi == null -> "UNSUPPORTED"
        context.checkSelfPermission(Manifest.permission.NEARBY_WIFI_DEVICES) != PackageManager.PERMISSION_GRANTED -> "PERMISSION_REQUIRED"
        else -> null
    }
    public fun refresh(): AdapterSnapshot {
        val unavailable = availability()
        if(unavailable != null) { if(host.state in setOf("IDLE","UNSUPPORTED","PERMISSION_REQUIRED")) setHost(Part(unavailable)) }
        else if(host.state in setOf("UNSUPPORTED","PERMISSION_REQUIRED")) setHost(Part())
        else publish()
        return mutableState.value
    }
    override fun startHosting() { start() }
    override fun stopHosting() { handler.post { releaseHost() } }
    public fun start() { handler.post {
        val blocked = availability()
        if(blocked != null) { setHost(Part(blocked)); return@post }
        if(reservation != null || host.state == "STARTING") return@post
        if(join.state in setOf("JOINED","CONNECTING") && !concurrent) { setHost(Part("ERROR","HOTSPOT_CONCURRENCY_UNSUPPORTED")); return@post }
        val attempt = ++hostGeneration
        setHost(Part("STARTING"))
        try {
            wifi?.startLocalOnlyHotspot(object : WifiManager.LocalOnlyHotspotCallback() {
                override fun onStarted(value: WifiManager.LocalOnlyHotspotReservation) {
                    if(attempt != hostGeneration) { value.close(); return }
                    reservation = value; lan.setHotspotHost(true); lan.start()
                    val config = value.softApConfiguration
                    setHost(Part("HOSTING",name = config.ssid ?: "",password = config.passphrase ?: ""))
                }
                override fun onStopped() { if(attempt == hostGeneration) { reservation = null; lan.setHotspotHost(false); if(join.state != "JOINED") lan.closeMode(ConnectionMode.HOTSPOT); setHost(Part()) } }
                override fun onFailed(reason: Int) { if(attempt == hostGeneration) setHost(Part("ERROR","HOTSPOT_START_$reason")) }
            },handler)
            scope.launch { delay(15_000); handler.post { if(attempt == hostGeneration && host.state == "STARTING") { releaseHost(); setHost(Part("ERROR","HOTSPOT_TIMEOUT")) } } }
        } catch (_: SecurityException) { setHost(Part("PERMISSION_REQUIRED")) }
    } }
    override fun invitation(): String {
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
    override fun accept(peerId: String) {
        val record = offers.remove(peerId)?.takeIf { it.first > System.currentTimeMillis() } ?: throw MeshFailure("NETWORK_INVITE_EXPIRED")
        join(record.second,peerId)
    }
    public fun join(payload: String, peerId: String = "") { handler.post {
        if(availability() != null) { setJoin(Part(availability() ?: "UNSUPPORTED")); return@post }
        if(host.state in setOf("HOSTING","STARTING") && !concurrent) { setJoin(Part("ERROR","HOTSPOT_CONCURRENCY_UNSUPPORTED")); return@post }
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
            val attempt = ++joinGeneration
            val gatewayDialed = java.util.concurrent.atomic.AtomicBoolean(false)
            fun connectGateway(network: Network, properties: LinkProperties?) {
                if(details.getJSONArray("addresses").length() != 0 || attempt != joinGeneration) return
                val gateway = properties?.routes?.firstOrNull { it.isDefaultRoute && it.gateway?.isSiteLocalAddress == true }?.gateway?.hostAddress ?: return
                if(gatewayDialed.compareAndSet(false,true)) lan.connect(gateway,LanTransport.PORT,network,ConnectionMode.HOTSPOT,peerId)
            }
            setJoin(Part("CONNECTING"))
            val callback = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    if(attempt != joinGeneration) return
                    lan.setJoinedNetwork(network); lan.start()
                    val addresses = details.getJSONArray("addresses")
                    for(i in 0 until addresses.length()) lan.connect(addresses.getString(i),details.getInt("port"),network,ConnectionMode.HOTSPOT,peerId)
                    connectGateway(network,connectivity?.getLinkProperties(network))
                    setJoin(Part("JOINED",name = ssid))
                }
                override fun onLinkPropertiesChanged(network: Network, properties: LinkProperties) { connectGateway(network,properties) }
                override fun onUnavailable() { if(attempt == joinGeneration) setJoin(Part("ERROR","HOTSPOT_JOIN_FAILED")) }
                override fun onLost(network: Network) { if(attempt == joinGeneration) { lan.setJoinedNetwork(null);lan.closeMode(ConnectionMode.HOTSPOT); setJoin(Part("ERROR","HOTSPOT_LOST")) } }
            }
            networkCallback = callback
            connectivity?.requestNetwork(NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).setNetworkSpecifier(builder.build()).build(),callback,30_000)
        } catch (_: SecurityException) { setJoin(Part("PERMISSION_REQUIRED")) }
        catch (_: IllegalArgumentException) { setJoin(Part("ERROR","INVALID_NETWORK_INVITE")) }
        catch (_: org.json.JSONException) { setJoin(Part("ERROR","INVALID_NETWORK_INVITE")) }
        catch (_: MeshFailure) { setJoin(Part("ERROR","INVALID_NETWORK_INVITE")) }
    } }
    private fun releaseHost() {
        hostGeneration++
        reservation?.close(); reservation = null
        lan.setHotspotHost(false)
        if(join.state != "JOINED") lan.closeMode(ConnectionMode.HOTSPOT)
        setHost(Part())
    }
    private fun releaseJoin() {
        joinGeneration++
        networkCallback?.let { try { connectivity?.unregisterNetworkCallback(it) } catch (_: IllegalArgumentException) { } }; networkCallback = null
        lan.setJoinedNetwork(null)
        if(host.state != "HOSTING") lan.closeMode(ConnectionMode.HOTSPOT)
        setJoin(Part())
    }
    /** Leaves a joined hotspot without touching one hosted here. */
    public fun leave() { handler.post { releaseJoin() } }
    public fun stop() { handler.post {
        lan.closeMode(ConnectionMode.HOTSPOT)
        releaseHost(); releaseJoin(); offers.clear(); publish()
    } }
}
