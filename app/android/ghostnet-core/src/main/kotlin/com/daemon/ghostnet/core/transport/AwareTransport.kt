package com.daemon.ghostnet.core.transport

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.aware.AttachCallback
import android.net.wifi.aware.DiscoverySession
import android.net.wifi.aware.DiscoverySessionCallback
import android.net.wifi.aware.PeerHandle
import android.net.wifi.aware.PublishConfig
import android.net.wifi.aware.PublishDiscoverySession
import android.net.wifi.aware.SubscribeConfig
import android.net.wifi.aware.SubscribeDiscoverySession
import android.net.wifi.aware.WifiAwareManager
import android.net.wifi.aware.WifiAwareNetworkInfo
import android.net.wifi.aware.WifiAwareNetworkSpecifier
import android.net.wifi.aware.WifiAwareSession
import android.os.Build
import android.os.Handler
import android.os.Looper
import com.daemon.ghostnet.core.mesh.ConnectionMode
import com.daemon.ghostnet.core.mesh.MeshLink
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.SecureRandom
import java.util.Base64
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/** Hardware-gated NAN data paths. App identity/E2E encryption remain independent of discovery. */
@SuppressLint("MissingPermission")
public class AwareTransport(
    private val context: Context, private val scope: CoroutineScope,
    private val onOpen: (MeshLink) -> Unit, private val onFrame: (MeshLink,ByteArray) -> Unit,
    private val onClose: (String) -> Unit,
) {
    private val manager = context.getSystemService(WifiAwareManager::class.java)
    private val connectivity = context.getSystemService(ConnectivityManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private val mutableState = MutableStateFlow(AdapterSnapshot("WIFI_AWARE"))
    public val state: StateFlow<AdapterSnapshot> = mutableState.asStateFlow()
    private var attachment: WifiAwareSession? = null
    private var publisher: PublishDiscoverySession? = null
    private var subscriber: SubscribeDiscoverySession? = null
    private val paths = ConcurrentHashMap<String,Path>()
    private val links = ConcurrentHashMap<String,StreamMeshLink>()
    private var generation = 0L
    private var token = ""
    @Volatile private var running = false
    private class Path(val key: String, val peer: PeerHandle, val secret: String, val attempt: Long) {
        var callback: ConnectivityManager.NetworkCallback? = null
        var server: ServerSocket? = null
        @Volatile var peerAddress: InetAddress? = null
        @Volatile var connected = false
        @Volatile var dialing = false
        var link: StreamMeshLink? = null
    }
    public fun refresh(): AdapterSnapshot {
        val unavailable = when {
            Build.VERSION.SDK_INT < 33 || manager == null || !context.packageManager.hasSystemFeature(PackageManager.FEATURE_WIFI_AWARE) -> "UNSUPPORTED"
            context.checkSelfPermission(Manifest.permission.NEARBY_WIFI_DEVICES) != PackageManager.PERMISSION_GRANTED -> "PERMISSION_REQUIRED"
            !manager.isAvailable -> "DISABLED"
            else -> null
        }
        if(unavailable != null) { if(running) stop(); mutableState.value = AdapterSnapshot("WIFI_AWARE",unavailable) }
        else if(mutableState.value.state in listOf("UNSUPPORTED","PERMISSION_REQUIRED","DISABLED")) mutableState.value = AdapterSnapshot("WIFI_AWARE")
        return mutableState.value
    }
    public fun start() { handler.post {
        if(refresh().state in listOf("UNSUPPORTED","PERMISSION_REQUIRED","DISABLED")) return@post
        if(running) return@post
        running = true; val attempt = ++generation
        token = UUID.randomUUID().toString().replace("-", "").take(16)
        mutableState.value = AdapterSnapshot("WIFI_AWARE","STARTING")
        try { manager?.attach(object : AttachCallback() {
            override fun onAttached(session: WifiAwareSession) {
                if(!running || attempt != generation) { session.close(); return }
                attachment = session; advertise(session,attempt); discover(session,attempt)
            }
            override fun onAttachFailed() { if(attempt == generation) { running = false; mutableState.value = AdapterSnapshot("WIFI_AWARE","ERROR",errorCode = "AWARE_ATTACH_FAILED") } }
        },handler) } catch (_: SecurityException) { running = false;mutableState.value = AdapterSnapshot("WIFI_AWARE","PERMISSION_REQUIRED") }
        scope.launch { delay(12_000); if(running && attempt == generation && attachment == null) { stop(); mutableState.value = AdapterSnapshot("WIFI_AWARE","ERROR",errorCode = "AWARE_START_TIMEOUT") } }
    } }
    private fun advertise(session: WifiAwareSession, attempt: Long) {
        session.publish(PublishConfig.Builder().setServiceName(SERVICE).setServiceSpecificInfo(token.toByteArray()).build(),object : DiscoverySessionCallback() {
            override fun onPublishStarted(value: PublishDiscoverySession) { if(!running || attempt != generation) value.close() else { publisher = value; mutableState.value = AdapterSnapshot("WIFI_AWARE","DISCOVERING") } }
            override fun onSessionConfigFailed() { fail("AWARE_PUBLISH_FAILED",attempt) }
            override fun onMessageReceived(peerHandle: PeerHandle, message: ByteArray) {
                if(!running || attempt != generation || message.size > 200 || paths.size >= 3) return
                try {
                    val value = JSONObject(String(message,Charsets.UTF_8))
                    if(value.optString("type") != "request") return
                    val secret = value.getString("secret")
                    if(!secret.matches(Regex("[a-zA-Z0-9_-]{32}"))) return
                    val key = "publisher:${peerHandle.hashCode()}"
                    if(paths.containsKey(key)) return
                    val path = Path(key,peerHandle,secret,attempt)
                    path.server = ServerSocket(0)
                    paths[key] = path
                    request(publisher ?: return,path,true)
                    publisher?.sendMessage(peerHandle,1,"{\"type\":\"ready\"}".toByteArray())
                    scope.launch(Dispatchers.IO) {
                        try {
                            val socket = path.server?.accept() ?: return@launch
                            if(path.peerAddress == null || socket.inetAddress != path.peerAddress) { socket.close(); closePath(path); return@launch }
                            attach(socket,path)
                        } catch (_: IOException) { if(running) closePath(path) }
                    }
                } catch (_: org.json.JSONException) { }
                catch (_: IOException) { fail("AWARE_SOCKET_FAILED",attempt) }
                catch (_: SecurityException) { fail("PERMISSION_REQUIRED",attempt) }
            }
        },handler)
    }
    private fun discover(session: WifiAwareSession, attempt: Long) {
        session.subscribe(SubscribeConfig.Builder().setServiceName(SERVICE).build(),object : DiscoverySessionCallback() {
            override fun onSubscribeStarted(value: SubscribeDiscoverySession) { if(!running || attempt != generation) value.close() else subscriber = value }
            override fun onSessionConfigFailed() { fail("AWARE_DISCOVERY_FAILED",attempt) }
            override fun onServiceDiscovered(peerHandle: PeerHandle, serviceSpecificInfo: ByteArray, matchFilter: MutableList<ByteArray>?) {
                if(!running || attempt != generation || paths.size >= 3 || serviceSpecificInfo.size != 16) return
                val other = String(serviceSpecificInfo,Charsets.US_ASCII)
                if(!other.matches(Regex("[a-f0-9]{16}")) || token >= other) return
                val key = "subscriber:${peerHandle.hashCode()}"
                if(paths.containsKey(key)) return
                val secret = Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(24).also { SecureRandom().nextBytes(it) })
                val path = Path(key,peerHandle,secret,attempt); paths[key] = path
                subscriber?.sendMessage(peerHandle,1,JSONObject().put("type","request").put("secret",secret).toString().toByteArray())
                scope.launch { delay(30_000); if(!path.connected) closePath(path) }
            }
            override fun onMessageReceived(peerHandle: PeerHandle, message: ByteArray) {
                val path = paths["subscriber:${peerHandle.hashCode()}"] ?: return
                if(message.contentEquals("{\"type\":\"ready\"}".toByteArray()) && path.callback == null) request(subscriber ?: return,path,false)
            }
        },handler)
    }
    private fun request(session: DiscoverySession, path: Path, server: Boolean) {
        if(!running || generation != path.attempt) { closePath(path); return }
        val builder = WifiAwareNetworkSpecifier.Builder(session,path.peer).setPskPassphrase(path.secret)
        if(server) builder.setPort(path.server?.localPort ?: return)
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                if(!running || generation != path.attempt) return
                val info = capabilities.transportInfo as? WifiAwareNetworkInfo ?: return
                path.peerAddress = info.peerIpv6Addr
                if(!server && !path.connected && !path.dialing && info.port in 1..65535) {
                    path.dialing = true
                    scope.launch(Dispatchers.IO) {
                        try { attach(network.socketFactory.createSocket(info.peerIpv6Addr,info.port),path) }
                        catch (_: IOException) { closePath(path); fail("AWARE_CONNECT_FAILED",path.attempt) }
                    }
                }
            }
            override fun onUnavailable() { closePath(path); fail("AWARE_UNAVAILABLE",path.attempt) }
            override fun onLost(network: Network) { closePath(path) }
        }
        path.callback = callback
        try {
            connectivity?.requestNetwork(NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI_AWARE).removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).setNetworkSpecifier(builder.build()).build(),callback,30_000)
            scope.launch { delay(30_000); if(!path.connected) closePath(path) }
        } catch (_: SecurityException) { closePath(path); fail("PERMISSION_REQUIRED",path.attempt) }
        catch (_: IllegalArgumentException) { closePath(path); fail("AWARE_UNAVAILABLE",path.attempt) }
    }
    private fun attach(socket: Socket, path: Path) {
        if(!running || generation != path.attempt || !paths.containsKey(path.key)) { socket.close(); return }
        val link = StreamMeshLink(ConnectionMode.WIFI_AWARE,socket.getInputStream(),socket.getOutputStream(),{ socket.close() },scope,onFrame,{ id -> links.remove(id);onClose(id);closePath(path) })
        path.connected = true; path.link = link;links[link.id] = link
        mutableState.value = AdapterSnapshot("WIFI_AWARE","CONNECTED")
        onOpen(link);link.start()
    }
    private fun fail(code: String, attempt: Long) { if(running && generation == attempt) mutableState.value = mutableState.value.copy(state = "ERROR",errorCode = code) }
    private fun closePath(path: Path) {
        if(!paths.remove(path.key,path)) return
        path.link?.close()
        try { path.server?.close() } catch (_: IOException) { }
        path.callback?.let { try { connectivity?.unregisterNetworkCallback(it) } catch (_: IllegalArgumentException) { } }
        if(running && links.isEmpty()) mutableState.value = AdapterSnapshot("WIFI_AWARE","READY")
    }
    public fun stop() {
        running = false;generation++
        paths.values.toList().forEach(::closePath);links.values.toList().forEach { it.close() };links.clear()
        subscriber?.close();publisher?.close();attachment?.close()
        subscriber = null;publisher = null;attachment = null
        mutableState.value = AdapterSnapshot("WIFI_AWARE")
    }
    private companion object { const val SERVICE = "ghostnet.mesh.v2" }
}
