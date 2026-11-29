package com.daemon.ghostnet.core.transport

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.daemon.ghostnet.core.mesh.ConnectionMode
import com.daemon.ghostnet.core.mesh.MeshLink
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/** NSD advertises only a random alias. Identity/name are learned through signed Mesh HELLO. */
@Suppress("DEPRECATION")
public class LanTransport(
    private val context: Context, private val scope: CoroutineScope,
    private val onOpen: (MeshLink) -> Unit, private val onFrame: (MeshLink,ByteArray) -> Unit,
    private val onClose: (String) -> Unit,
) {
    private val nsd = context.getSystemService(NsdManager::class.java)
    private val connectivity = context.getSystemService(ConnectivityManager::class.java)
    private val mutableState = MutableStateFlow(AdapterSnapshot("LOCAL_WIFI"))
    public val state: StateFlow<AdapterSnapshot> = mutableState.asStateFlow()
    private val links = ConcurrentHashMap<String,StreamMeshLink>()
    private val connecting = ConcurrentHashMap.newKeySet<String>()
    private val resolveMutex = Mutex()
    private val foundServices = ConcurrentHashMap<String,NsdServiceInfo>()
    private val serviceAddresses = ConcurrentHashMap<String,List<String>>()
    private val endpoints = ConcurrentHashMap<String,Pair<String,ConnectionMode>>()
    @Volatile private var wanted = false
    @Volatile private var nextServerAttempt = 0L
    private val handler = Handler(Looper.getMainLooper())
    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) { handler.post { if(wanted) { start();maintain() } } }
        override fun onLost(network: Network) { handler.post {
            if(wanted) { closeMode(ConnectionMode.LOCAL_WIFI);foundServices.clear();stopDiscovery();refresh();start() }
        } }
    }
    init {
        try { connectivity?.registerNetworkCallback(NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).build(),networkCallback) }
        catch (_: SecurityException) { mutableState.value = AdapterSnapshot("LOCAL_WIFI","PERMISSION_REQUIRED") }
    }
    @Volatile private var active = false
    @Volatile private var generation = 0L
    @Volatile private var hotspotHost = false
    @Volatile private var joinedNetwork: Network? = null
    private var host: ServerSocket? = null
    private var registration: NsdManager.RegistrationListener? = null
    private var discovery: NsdManager.DiscoveryListener? = null
    private var discoveryStop: Job? = null
    private var serviceName = ""
    public val port: Int get() = host?.localPort ?: 0
    public fun setHotspotHost(value: Boolean) { hotspotHost = value }
    public fun setJoinedNetwork(network: Network?) { joinedNetwork = network }
    public fun refresh(): AdapterSnapshot {
        val hasWifi = hotspotHost || joinedNetwork != null || connectivity?.allNetworks?.any { network -> connectivity.getNetworkCapabilities(network)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true } == true
        if(nsd == null) mutableState.value = AdapterSnapshot("LOCAL_WIFI","UNSUPPORTED")
        else if(!hasWifi) { if(active) release(); mutableState.value = AdapterSnapshot("LOCAL_WIFI","DISABLED",detail = "JOIN_WIFI_FIRST") }
        else if(mutableState.value.state in listOf("DISABLED","UNSUPPORTED")) mutableState.value = AdapterSnapshot("LOCAL_WIFI")
        return mutableState.value
    }

    public fun maintain() {
        start()
        if(active) foundServices.values.toList().forEach { queueResolve(it,generation) }
    }
    @Synchronized public fun start() {
        wanted = true
        if(refresh().state in listOf("DISABLED","UNSUPPORTED")) return
        if (active) { discover(); return }
        if (nsd == null) { mutableState.value = AdapterSnapshot("LOCAL_WIFI","UNSUPPORTED"); return }
        if(SystemClock.elapsedRealtime() < nextServerAttempt) return
        active = true
        val attempt = ++generation
        scope.launch(Dispatchers.IO) {
            try {
                val server = ServerSocket()
                try { server.reuseAddress = true;server.bind(InetSocketAddress(PORT)) } catch(e: IOException) { server.close();throw e }
                if (!active || generation != attempt) { server.close(); return@launch }
                host = server
                register(server.localPort,attempt)
                discover()
                while (active && generation == attempt) {
                    val socket = server.accept()
                    if (!isLocal(socket.inetAddress) || links.size >= 8) { socket.close(); continue }
                    val known = connectivity?.allNetworks?.flatMap { connectivity.getLinkProperties(it)?.linkAddresses?.map { address -> address.address.hostAddress } ?: emptyList() } ?: emptyList()
                    val mode = if(hotspotHost && socket.localAddress.hostAddress !in known) ConnectionMode.HOTSPOT else ConnectionMode.LOCAL_WIFI
                    attach(socket,mode,attempt)
                }
            } catch (_: IOException) { failServer(attempt,"LAN_SOCKET_FAILED") }
            catch (_: SecurityException) { failServer(attempt,"PERMISSION_REQUIRED") }
        }
    }

    private fun failServer(attempt: Long, code: String) {
        if (!active || generation != attempt) return
        val wasHost = hotspotHost;val network = joinedNetwork
        release();hotspotHost = wasHost;joinedNetwork = network;nextServerAttempt = SystemClock.elapsedRealtime()+5_000;fail(code)
    }
    private fun register(port: Int, attempt: Long) {
        serviceName = "ghostnet-${UUID.randomUUID().toString().replace("-", "").take(16)}"
        val listener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(info: NsdServiceInfo) { if(active && generation == attempt) serviceName = info.serviceName }
            override fun onRegistrationFailed(info: NsdServiceInfo, errorCode: Int) { if(active && generation == attempt) fail("LAN_ADVERTISE_FAILED") }
            override fun onServiceUnregistered(info: NsdServiceInfo) = Unit
            override fun onUnregistrationFailed(info: NsdServiceInfo, errorCode: Int) = Unit
        }
        registration = listener
        nsd?.registerService(NsdServiceInfo().apply { serviceName = this@LanTransport.serviceName; serviceType = TYPE; setPort(port) },NsdManager.PROTOCOL_DNS_SD,listener)
    }

    private fun discover() {
        if (!active || discovery != null) return
        val attempt = generation
        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(type: String) { if(active && generation == attempt) mutableState.value = AdapterSnapshot("LOCAL_WIFI","DISCOVERING") }
            override fun onServiceFound(info: NsdServiceInfo) {
                if (!active || generation != attempt || info.serviceName == serviceName || !info.serviceName.startsWith("ghostnet-")) return
                if(foundServices.size < 16 || foundServices.containsKey(info.serviceName)) foundServices[info.serviceName] = info
                queueResolve(info,attempt)
            }
            override fun onServiceLost(info: NsdServiceInfo) { if(generation == attempt) { foundServices.remove(info.serviceName); serviceAddresses.remove(info.serviceName) } }
            override fun onDiscoveryStopped(type: String) = Unit
            override fun onStartDiscoveryFailed(type: String, errorCode: Int) { if(active && generation == attempt) { fail("LAN_DISCOVERY_FAILED"); stopDiscovery() } }
            override fun onStopDiscoveryFailed(type: String, errorCode: Int) = Unit
        }
        discovery = listener
        try {
            if (Build.VERSION.SDK_INT >= 33 && joinedNetwork != null) nsd?.discoverServices(TYPE,NsdManager.PROTOCOL_DNS_SD,joinedNetwork,context.mainExecutor,listener)
            else nsd?.discoverServices(TYPE,NsdManager.PROTOCOL_DNS_SD,listener)
            discoveryStop?.cancel()
            discoveryStop = scope.launch { delay(60_000); stopDiscovery(); if(active) mutableState.value = mutableState.value.copy(state = if(links.isEmpty()) "READY" else "CONNECTED") }
        } catch (_: SecurityException) { fail("PERMISSION_REQUIRED"); stopDiscovery() }
    }

    private data class ResolvedService(val port: Int, val addresses: List<InetAddress>, val network: Network?)

    private fun hasEndpoint(address: InetAddress, mode: ConnectionMode): Boolean {
        val key = addressKey(address)
        return endpoints.values.any { it.first == key && it.second == mode }
    }

    private fun isServiceConnected(serviceName: String, mode: ConnectionMode): Boolean =
        serviceAddresses[serviceName]?.any { key -> endpoints.values.any { it.first == key && it.second == mode } } == true

    private fun queueResolve(info: NsdServiceInfo, attempt: Long) {
        val mode = if (joinedNetwork != null) ConnectionMode.HOTSPOT else ConnectionMode.LOCAL_WIFI
        if(!active || generation != attempt || connecting.size >= 16 || links.size >= 8 || isServiceConnected(info.serviceName,mode) || !connecting.add(info.serviceName)) return
        scope.launch {
            try {
                val target = resolveMutex.withLock { if(active && generation == attempt) resolve(info,attempt,mode) else null }
                if(target != null) {
                    for((index,address) in target.addresses.withIndex()) {
                        if(!active || generation != attempt || links.size >= 8 || isServiceConnected(info.serviceName,mode)) break
                        val network = joinedNetwork ?: target.network ?: wifiNetwork(address)
                        if(connectBlocking(address,target.port,network,mode,"",attempt,reportFailure = index == target.addresses.lastIndex)) break
                    }
                }
            }
            finally { delay(5_000);connecting.remove(info.serviceName) }
        }
    }
    private fun wifiNetwork(address: InetAddress): Network? = connectivity?.allNetworks?.firstOrNull { network ->
        connectivity.getNetworkCapabilities(network)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true &&
            connectivity.getLinkProperties(network)?.routes?.any { it.matches(address) } == true
    }
    private suspend fun resolve(info: NsdServiceInfo, attempt: Long, mode: ConnectionMode): ResolvedService? {
        val done = kotlinx.coroutines.CompletableDeferred<NsdServiceInfo?>()
        try {
            nsd?.resolveService(info,object : NsdManager.ResolveListener {
                override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) { done.complete(null) }
                override fun onServiceResolved(serviceInfo: NsdServiceInfo) { done.complete(serviceInfo) }
            })
            val result = kotlinx.coroutines.withTimeoutOrNull(8_000) { done.await() } ?: return null
            if(result.port !in 1..65535 || !active || generation != attempt) return null
            val addresses = if(Build.VERSION.SDK_INT >= 34) result.hostAddresses else listOfNotNull(result.host)
            val ordered = filterPeerAddresses(addresses,ownAddressKeys())
            if(ordered.isEmpty()) { foundServices.remove(info.serviceName); serviceAddresses.remove(info.serviceName); return null }
            if(serviceAddresses.size < 16 || serviceAddresses.containsKey(info.serviceName)) serviceAddresses[info.serviceName] = ordered.map(::addressKey)
            if(ordered.any { hasEndpoint(it,mode) }) return null
            val resolvedNetwork = if(Build.VERSION.SDK_INT >= 33) result.network else null
            return ResolvedService(result.port,ordered.take(2),resolvedNetwork)
        } catch (_: SecurityException) { fail("PERMISSION_REQUIRED"); return null }
    }

    private fun ownAddressKeys(): Set<String> = try {
        java.net.NetworkInterface.getNetworkInterfaces()?.toList()?.flatMap { it.inetAddresses.toList() }?.map(::addressKey)?.toSet() ?: emptySet()
    } catch (_: java.net.SocketException) { emptySet() }

    public fun connect(address: String, port: Int, network: Network? = joinedNetwork, mode: ConnectionMode = ConnectionMode.LOCAL_WIFI, expectedPeerId: String = "") {
        if (!active || links.size >= 8) return
        val attempt = generation
        scope.launch(Dispatchers.IO) {
            try {
                val host = InetAddress.getByName(address)
                connectBlocking(host,port,network,mode,expectedPeerId,attempt,reportFailure = true)
            } catch (_: IOException) { if(active && generation == attempt && links.isEmpty()) fail("LAN_CONNECT_FAILED") }
        }
    }

    private suspend fun connectBlocking(host: InetAddress, port: Int, network: Network?, mode: ConnectionMode, expectedPeerId: String, attempt: Long, reportFailure: Boolean): Boolean = kotlinx.coroutines.withContext(Dispatchers.IO) {
        val socket = network?.socketFactory?.createSocket() ?: Socket()
        val watchdog = scope.launch { delay(10_000); try { socket.close() } catch (_: IOException) { } }
        try {
            if (!isLocal(host) || port !in 1..65535) throw IOException("NOT_LOCAL")
            if(hasEndpoint(host,mode)) { socket.close(); return@withContext true }
            socket.connect(InetSocketAddress(host,port),8_000)
            attach(socket,mode,attempt,expectedPeerId)
            true
        } catch (_: IOException) {
            try { socket.close() } catch (_: IOException) { }
            if(reportFailure && active && generation == attempt && links.isEmpty()) fail("LAN_CONNECT_FAILED")
            false
        }
        finally { watchdog.cancel() }
    }

    private fun attach(socket: Socket, mode: ConnectionMode, attempt: Long, expectedPeerId: String = "") {
        if (!active || generation != attempt || links.size >= 8) { socket.close(); return }
        val link = StreamMeshLink(mode,socket.getInputStream(),socket.getOutputStream(),{ socket.close() },scope,onFrame,{ id ->
            links.remove(id);endpoints.remove(id); onClose(id)
            if(active) mutableState.value = mutableState.value.copy(state = if(links.isEmpty()) "READY" else "CONNECTED")
        },expectedPeerId)
        links[link.id] = link
        endpoints[link.id] = addressKey(socket.inetAddress) to mode
        mutableState.value = mutableState.value.copy(state = "CONNECTED",errorCode = "")
        onOpen(link); link.start()
    }

    private fun fail(code: String) { mutableState.value = mutableState.value.copy(state = "ERROR",errorCode = code) }
    public fun closeMode(mode: ConnectionMode) { links.values.toList().filter { it.mode == mode }.forEach { it.close() } }
    private fun stopDiscovery() {
        val listener = discovery; discovery = null
        if(listener != null) try { nsd?.stopServiceDiscovery(listener) } catch (_: IllegalArgumentException) { } catch (_: SecurityException) { }
    }
    @Synchronized private fun release() {
        active = false; generation++; discoveryStop?.cancel(); stopDiscovery()
        registration?.let { try { nsd?.unregisterService(it) } catch (_: IllegalArgumentException) { } catch (_: SecurityException) { } }; registration = null
        try { host?.close() } catch (_: IOException) { }; host = null
        links.values.toList().forEach { it.close() }; links.clear();endpoints.clear(); connecting.clear();foundServices.clear(); serviceAddresses.clear()
        mutableState.value = AdapterSnapshot("LOCAL_WIFI")
    }
    @Synchronized public fun stop() { wanted = false;release();joinedNetwork = null;hotspotHost = false;nextServerAttempt = 0 }
    public companion object {
        public const val PORT: Int = 8989
        private const val TYPE = "_ghostnet._tcp."
        internal fun isLocal(address: InetAddress): Boolean = address.isSiteLocalAddress || address.isLinkLocalAddress || address.isLoopbackAddress || (address.address.size == 16 && address.address[0].toInt() and 0xfe == 0xfc)
        internal fun addressKey(address: InetAddress): String = address.address.joinToString("") { "%02x".format(it) }
        internal fun prioritizeLocalAddresses(addresses: List<InetAddress>): List<InetAddress> =
            addresses.filter(::isLocal).distinctBy(::addressKey).sortedBy { it.address.size }
        internal fun filterPeerAddresses(addresses: List<InetAddress>, ownKeys: Set<String>): List<InetAddress> =
            prioritizeLocalAddresses(addresses).filterNot { addressKey(it) in ownKeys }
    }
}
