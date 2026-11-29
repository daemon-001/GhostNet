package com.daemon.ghostnet.core.transport

import android.Manifest
import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.wifi.WpsInfo
import android.net.wifi.p2p.WifiP2pConfig
import android.net.wifi.p2p.WifiP2pDevice
import android.net.wifi.p2p.WifiP2pInfo
import android.net.wifi.p2p.WifiP2pManager
import android.net.wifi.p2p.nsd.WifiP2pDnsSdServiceInfo
import android.net.wifi.p2p.nsd.WifiP2pDnsSdServiceRequest
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.daemon.ghostnet.core.mesh.MeshFailure
import com.daemon.ghostnet.core.mesh.MeshLink
import com.daemon.ghostnet.core.mesh.Wire
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

public data class WifiSnapshot(public val state: String = "IDLE", public val peers: List<String> = emptyList(), public val errorCode: String = "", public val remainingSeconds: Int = 0)

/** Optional Android 13+ Wi-Fi Direct transport. No Internet endpoint or cloud discovery is used. */
@SuppressLint("MissingPermission")
public class WifiDirectTransport(private val context: Context, private val scope: CoroutineScope, private val onOpen: (MeshLink) -> Unit, private val onFrame: (MeshLink, ByteArray) -> Unit, private val onClose: (String) -> Unit) {
    private val handler = Handler(Looper.getMainLooper())
    private val manager = context.getSystemService(WifiP2pManager::class.java)
    private val mutableState = MutableStateFlow(WifiSnapshot())
    private val channel = manager?.initialize(context, Looper.getMainLooper()) { mutableState.value = WifiSnapshot("ERROR", errorCode = "WIFI_CHANNEL_LOST") }
    public val state: StateFlow<WifiSnapshot> = mutableState.asStateFlow()
    private val candidates = ConcurrentHashMap<String, WifiP2pDevice>()
    private val links = ConcurrentHashMap<String, SocketLink>()
    @Volatile private var running = false
    private var generation = 0L
    private var server: ServerSocket? = null
    private var localService: WifiP2pDnsSdServiceInfo? = null
    private var serviceRequest: WifiP2pDnsSdServiceRequest? = null
    private var deadline = 0L
    private var scanStartedAt = Long.MIN_VALUE
    private var permissionBlocked = false
    @Volatile private var connectingSocket = false
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (!running) return
            if (intent?.action == WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION && intent.getIntExtra(WifiP2pManager.EXTRA_WIFI_STATE, 0) != WifiP2pManager.WIFI_P2P_STATE_ENABLED) {
                scope.launch { stop(); mutableState.value = WifiSnapshot("DISABLED") }
            } else if (intent?.action == WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION) {
                try { manager?.requestConnectionInfo(channel, ::connectionInfo) } catch (_: SecurityException) { scope.launch { stop() }; mutableState.value = WifiSnapshot("PERMISSION_REQUIRED") }
            }
        }
    }
    init {
        val filter = IntentFilter().apply { addAction(WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION); addAction(WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION) }
        if (Build.VERSION.SDK_INT >= 33) context.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED) else context.registerReceiver(receiver, filter)
    }
    public suspend fun refresh(): WifiSnapshot = withContext(Dispatchers.Main.immediate) {
        val unavailable = when {
            Build.VERSION.SDK_INT < 33 || manager == null || channel == null || !context.packageManager.hasSystemFeature(PackageManager.FEATURE_WIFI_DIRECT) -> "UNSUPPORTED"
            context.checkSelfPermission(Manifest.permission.NEARBY_WIFI_DEVICES) != PackageManager.PERMISSION_GRANTED -> "PERMISSION_REQUIRED"
            context.getSystemService(android.net.wifi.WifiManager::class.java)?.isWifiEnabled == false -> "DISABLED"
            else -> null
        }
        if (unavailable != null) {
            if (running) stop()
            mutableState.value = WifiSnapshot(unavailable, errorCode = if (permissionBlocked) "PERMISSION_BLOCKED" else "")
        }
        else if (mutableState.value.state in listOf("UNSUPPORTED", "PERMISSION_REQUIRED", "PERMISSION_DENIED", "DISABLED")) { permissionBlocked = false; mutableState.value = WifiSnapshot() }
        mutableState.value
    }
    public suspend fun denied(blocked: Boolean): WifiSnapshot = withContext(Dispatchers.Main.immediate) { permissionBlocked = blocked; WifiSnapshot("PERMISSION_DENIED", errorCode = if (blocked) "PERMISSION_BLOCKED" else "").also { mutableState.value = it } }
    public suspend fun maintain() {
        val status = refresh().state
        if(status in listOf("UNSUPPORTED","PERMISSION_REQUIRED","PERMISSION_DENIED","DISABLED")) return
        if(!running || (links.isEmpty() && SystemClock.elapsedRealtime() >= deadline + 5_000)) discover()
        else if(running && links.isEmpty()) withContext(Dispatchers.Main.immediate) {
            try { manager?.requestConnectionInfo(channel, ::connectionInfo) } catch (_: SecurityException) { }
        }
    }
    public suspend fun discover(): WifiSnapshot = withContext(Dispatchers.Main.immediate) {
        val current = refresh()
        if (current.state in listOf("UNSUPPORTED", "PERMISSION_REQUIRED", "PERMISSION_DENIED", "DISABLED")) return@withContext current
        if (context.getSystemService(LocationManager::class.java)?.isLocationEnabled == false) return@withContext WifiSnapshot("ERROR", errorCode = "LOCATION_MODE_REQUIRED").also { mutableState.value = it }
        val now = SystemClock.elapsedRealtime()
        if (scanStartedAt != Long.MIN_VALUE && now - scanStartedAt < 10_000) throw MeshFailure("SCAN_COOLDOWN")
        scanStartedAt = now; deadline = now + 60_000; running = true; candidates.clear()
        val attempt = ++generation
        fun checkRunning() { if (!running || generation != attempt) throw MeshFailure("WIFI_DISCOVERY_STOPPED") }
        manager?.setDnsSdResponseListeners(channel, { instance, type, device ->
            val normalized = type.trimEnd('.').removeSuffix(".local")
            val token = instance.substringBefore('.').removePrefix("ghostnet-")
            if (running && generation == attempt && SystemClock.elapsedRealtime() < deadline && normalized == "_ghostnet._tcp" && token.matches(Regex("[a-f0-9]{16}")) && candidates.size < 32) {
                candidates[token] = device; mutableState.value = mutableState.value.copy(peers = candidates.keys.sorted())
            }
        }, { _, _, _ -> /* TXT data is not identity. */ })
        try {
        if (localService == null) {
            val service = WifiP2pDnsSdServiceInfo.newInstance("ghostnet-${UUID.randomUUID().toString().replace("-", "").take(16)}", "_ghostnet._tcp", mapOf("version" to "2"))
            localService = service
            action { listener -> manager?.addLocalService(channel, service, listener) }; checkRunning()
        }
        serviceRequest?.let { old -> action { listener -> manager?.removeServiceRequest(channel, old, listener) }; checkRunning() }
        val request = WifiP2pDnsSdServiceRequest.newInstance("_ghostnet._tcp")
        serviceRequest = request
        action { listener -> manager?.addServiceRequest(channel, request, listener) }; checkRunning()
        action { listener -> manager?.discoverServices(channel, listener) }; checkRunning()
        mutableState.value = WifiSnapshot("DISCOVERING", candidates.keys.sorted(), remainingSeconds = 60)
        handler.removeCallbacks(tick); handler.postDelayed(tick, 1_000)
        mutableState.value
        } catch (e: Exception) {
            if (generation == attempt) stop()
            throw e
        }
    }
    public suspend fun connect(token: String): WifiSnapshot = withContext(Dispatchers.Main.immediate) {
        if (!running) throw MeshFailure("WIFI_DISCOVERY_STOPPED")
        val attempt = generation
        val device = candidates[token] ?: throw MeshFailure("WIFI_PEER_LOST")
        val config = WifiP2pConfig().apply { deviceAddress = device.deviceAddress; wps.setup = WpsInfo.PBC }
        action { listener -> manager?.connect(channel, config, listener) }
        if (!running || attempt != generation) throw MeshFailure("WIFI_DISCOVERY_STOPPED")
        mutableState.value = mutableState.value.copy(state = "CONNECTING", errorCode = "")
        manager?.requestConnectionInfo(channel, ::connectionInfo)
        handler.postDelayed({ if (running && generation == attempt && mutableState.value.state == "CONNECTING" && links.isEmpty()) { mutableState.value = mutableState.value.copy(state = "ERROR", errorCode = "WIFI_CONNECT_TIMEOUT") } }, 30_000)
        mutableState.value
    }
    private suspend fun action(block: (WifiP2pManager.ActionListener) -> Unit) {
        try {
            withTimeout(8_000) {
                val done = CompletableDeferred<Unit>()
                block(object : WifiP2pManager.ActionListener { override fun onSuccess() { done.complete(Unit) }; override fun onFailure(reason: Int) { done.completeExceptionally(MeshFailure("WIFI_ACTION_$reason")) } })
                done.await()
            }
        } catch (_: kotlinx.coroutines.TimeoutCancellationException) { throw MeshFailure("WIFI_ACTION_TIMEOUT") }
    }
    private fun connectionInfo(info: WifiP2pInfo) {
        if (!running) return
        if (!info.groupFormed || info.groupOwnerAddress == null) {
            links.values.toList().forEach { it.close() }
            try { server?.close() } catch (_: IOException) { }
            server = null
            return
        }
        if (info.isGroupOwner) {
            if (server != null) return
            val host = ServerSocket()
            server = host
            scope.launch {
                try {
                    host.reuseAddress = true; host.bind(InetSocketAddress(info.groupOwnerAddress, PORT))
                    while (running && !host.isClosed) {
                        val socket = host.accept()
                        if (links.size >= 3) { socket.close(); continue }
                        if (running && server === host) attach(socket) else socket.close()
                    }
                } catch (_: IOException) { if (running) mutableState.value = mutableState.value.copy(state = "ERROR", errorCode = "WIFI_SOCKET_FAILED") }
            }
        } else if (links.isEmpty() && !connectingSocket) {
            connectingSocket = true
            scope.launch {
                val socket = Socket()
                try { socket.connect(InetSocketAddress(info.groupOwnerAddress, PORT), 10_000); if (running) attach(socket) else socket.close() }
                catch (_: IOException) { socket.close(); mutableState.value = mutableState.value.copy(state = "ERROR", errorCode = "WIFI_SOCKET_FAILED") }
                finally { connectingSocket = false }
            }
        }
    }
    private fun attach(socket: Socket) {
        val link = SocketLink(socket)
        links[link.id] = link
        mutableState.value = mutableState.value.copy(state = "CONNECTED", errorCode = "")
        onOpen(link)
        scope.launch {
            try {
                val input = DataInputStream(socket.getInputStream())
                while (running && !socket.isClosed) {
                    socket.soTimeout = 0
                    val first = input.read()
                    if (first == -1) break
                    socket.soTimeout = 10_000
                    val size = (first shl 24) or (input.readUnsignedByte() shl 16) or (input.readUnsignedByte() shl 8) or input.readUnsignedByte()
                    val sequence = input.readInt()
                    if (size == 0) { link.acknowledge(sequence); continue }
                    if (size !in 1..Wire.MAX_FRAME) throw IOException("INVALID_FRAME_SIZE")
                    val bytes = ByteArray(size); input.readFully(bytes); onFrame(link, bytes)
                    scope.launch { try { link.sendAck(sequence) } catch (_: IOException) { link.close() } }
                }
            } catch (_: IOException) { /* Connection loss is reported by close. */ }
            finally { link.close() }
        }
    }
    private inner class SocketLink(private val socket: Socket) : MeshLink {
        override val id: String = "wifi:${UUID.randomUUID()}"
        override val transport: String = "Wi-Fi Direct"
        private val mutex = Mutex()
        private val output = DataOutputStream(socket.getOutputStream())
        private val sequence = AtomicInteger()
        private val acknowledgements = ConcurrentHashMap<Int, CompletableDeferred<Unit>>()
        @Volatile private var closed = false
        fun acknowledge(id: Int) { acknowledgements[id]?.complete(Unit) }
        suspend fun sendAck(id: Int) { write(byteArrayOf(), id) }
        private suspend fun write(frame: ByteArray, id: Int) { mutex.withLock {
            if (closed || frame.size > Wire.MAX_FRAME) throw IOException("LINK_CLOSED")
            val watchdog = scope.launch { delay(10_000); close() }
            try { withContext(Dispatchers.IO) { output.writeInt(frame.size); output.writeInt(id); output.write(frame); output.flush() } }
            finally { watchdog.cancel() }
        } }
        override suspend fun send(frame: ByteArray) {
            if (frame.isEmpty()) throw IOException("INVALID_FRAME")
            val id = sequence.incrementAndGet(); val ack = CompletableDeferred<Unit>(); acknowledgements[id] = ack
            try { write(frame,id); withTimeout(10_000) { ack.await() } }
            catch (e: kotlinx.coroutines.TimeoutCancellationException) { close(); throw IOException("FRAME_TIMEOUT",e) }
            finally { acknowledgements.remove(id) }
        }
        override fun close() {
            synchronized(this) { if (closed) return; closed = true }
            try { socket.close() } catch (_: IOException) { }
            acknowledgements.values.forEach { it.completeExceptionally(IOException("LINK_CLOSED")) }; acknowledgements.clear()
            links.remove(id); onClose(id)
            if (links.isEmpty() && running) mutableState.value = mutableState.value.copy(state = if (SystemClock.elapsedRealtime() < deadline) "DISCOVERING" else "READY")
        }
    }
    public suspend fun stop(): WifiSnapshot = withContext(Dispatchers.Main.immediate) {
        running = false; generation++; handler.removeCallbacks(tick)
        links.values.toList().forEach { it.close() }; links.clear()
        try { server?.close() } catch (_: IOException) { }
        server = null
        try {
            if (channel != null) {
                manager?.stopPeerDiscovery(channel, null); manager?.cancelConnect(channel, null)
                localService?.let { manager?.removeLocalService(channel, it, null) }
                serviceRequest?.let { manager?.removeServiceRequest(channel, it, null) }
                manager?.removeGroup(channel, null)
            }
        } catch (_: SecurityException) { /* Permission was revoked; sockets are already closed. */ }
        localService = null; serviceRequest = null; candidates.clear()
        WifiSnapshot().also { mutableState.value = it }
    }
    private val tick = object : Runnable {
        override fun run() {
            if (!running) return
            val remaining = ((deadline - SystemClock.elapsedRealtime()).coerceAtLeast(0) / 1000).toInt()
            mutableState.value = mutableState.value.copy(remainingSeconds = remaining)
            if (remaining == 0) {
                try { manager?.stopPeerDiscovery(channel, null); serviceRequest?.let { manager?.removeServiceRequest(channel, it, null) } } catch (_: SecurityException) { }
                serviceRequest = null
                if (links.isEmpty()) mutableState.value = mutableState.value.copy(state = "READY")
            } else handler.postDelayed(this, 1_000)
        }
    }
    private companion object { const val PORT = 8988 }
}
