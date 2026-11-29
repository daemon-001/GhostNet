package com.daemon.ghostnet.core.transport.ble

import android.annotation.SuppressLint
import android.bluetooth.*
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.daemon.ghostnet.core.log.GhostLog
import com.daemon.ghostnet.core.log.AndroidLogSink
import com.daemon.ghostnet.core.log.LogField
import com.daemon.ghostnet.core.mesh.FrameAssembler
import com.daemon.ghostnet.core.mesh.MeshFailure
import com.daemon.ghostnet.core.mesh.MeshLink
import com.daemon.ghostnet.core.peers.DiscoveryAdvertisement
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.IOException
import java.nio.ByteBuffer
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/** GATT only moves bounded opaque frames. Key exchange, trust, and routing live in MeshService. */
@SuppressLint("MissingPermission")
public class BleMeshTransport(
    private val context: Context, private val scope: CoroutineScope,
    private val onOpen: (MeshLink) -> Unit, private val onFrame: (MeshLink, ByteArray) -> Unit,
    private val onClose: (String) -> Unit,
) {
    private val log = GhostLog(AndroidLogSink())
    private val handler = Handler(Looper.getMainLooper())
    private val serviceId = UUID.fromString(DiscoveryAdvertisement.SERVICE_UUID)
    private val writeId = UUID.fromString("8d94f0e8-3a62-4f91-b6e5-47686f73744e")
    private val notifyId = UUID.fromString("8d94f0e9-3a62-4f91-b6e5-47686f73744e")
    private val cccd = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
    private val links = ConcurrentHashMap<String, Link>()
    private val deviceTokens = ConcurrentHashMap<String, String>()
    private val serverMtus = ConcurrentHashMap<String, Int>()
    private val reconnectAt = mutableMapOf<String, Long>()
    private val candidates = ConcurrentHashMap<String, Candidate>()
    private val sequence = AtomicInteger()
    private var server: BluetoothGattServer? = null
    private var serviceReady: CompletableDeferred<Unit>? = null
    private var outbound: BluetoothGattCharacteristic? = null

    private data class Candidate(val device: BluetoothDevice, val token: String, val initiate: Boolean, val firstObservedAt: Long, val observedAt: Long, var attempts: Int = 0)

    public suspend fun start(): Unit = withContext(Dispatchers.Main.immediate) {
        if (server != null) {
            awaitService()
            return@withContext
        }
        val manager = context.getSystemService(BluetoothManager::class.java) ?: throw IOException("BLE_UNAVAILABLE")
        serviceReady = CompletableDeferred()
        val opened = manager.openGattServer(context, serverCallbacks) ?: throw IOException("GATT_SERVER_UNAVAILABLE")
        server = opened
        val service = BluetoothGattService(serviceId, BluetoothGattService.SERVICE_TYPE_PRIMARY)
        service.addCharacteristic(BluetoothGattCharacteristic(writeId, BluetoothGattCharacteristic.PROPERTY_WRITE, BluetoothGattCharacteristic.PERMISSION_WRITE))
        val notifications = BluetoothGattCharacteristic(notifyId, BluetoothGattCharacteristic.PROPERTY_INDICATE, BluetoothGattCharacteristic.PERMISSION_READ)
        notifications.addDescriptor(BluetoothGattDescriptor(cccd, BluetoothGattDescriptor.PERMISSION_READ or BluetoothGattDescriptor.PERMISSION_WRITE))
        outbound = notifications
        service.addCharacteristic(notifications)
        try {
            if (!opened.addService(service)) throw IOException("GATT_SERVICE_FAILED")
            awaitService()
        } catch (e: Exception) {
            try { opened.close() } catch (_: SecurityException) { }
            if (server === opened) { server = null; outbound = null }
            throw e
        }
    }
    private suspend fun awaitService() {
        try {
            withTimeout(8_000) { (serviceReady ?: throw MeshFailure("BLE_START_STOPPED")).await() }
        } catch (_: kotlinx.coroutines.TimeoutCancellationException) {
            // A radio deadline is an operation failure, not cancellation of the bridge's caller.
            throw MeshFailure("BLE_START_TIMEOUT")
        }
    }
    public fun observe(device: BluetoothDevice, token: String, initiate: Boolean = true) {
        handler.post {
            if (!deviceTokens.containsKey(device.address) && deviceTokens.size >= 64) return@post
            deviceTokens[device.address] = token
            val now = SystemClock.elapsedRealtime()
            candidates.entries.removeAll { now - it.value.observedAt > CANDIDATE_TTL_MS }
            val previous = candidates[device.address]?.takeIf { it.token == token }
            val candidate = if (previous != null || candidates.size < 16) {
                Candidate(device, token, initiate, previous?.firstObservedAt ?: now, now, previous?.attempts ?: 0).also { candidates[device.address] = it }
            } else null
            if (initiate && tryConnect(device, token, now)) candidate?.let { it.attempts++ }
        }
    }
    public fun maintain() {
        handler.post {
            if (server == null || links.size >= 3) return@post
            val now = SystemClock.elapsedRealtime()
            candidates.entries.removeAll { now - it.value.observedAt > CANDIDATE_TTL_MS }
            for (candidate in candidates.values) {
                if ((!candidate.initiate && now - candidate.firstObservedAt < FALLBACK_DELAY_MS) || candidate.attempts >= 3) continue
                if (tryConnect(candidate.device, candidate.token, now)) candidate.attempts++
            }
        }
    }
    private fun tryConnect(device: BluetoothDevice, token: String, now: Long): Boolean {
        if (server == null || links.values.any { it.device.address == device.address || it.token == token } || links.size >= 3) return false
        reconnectAt.entries.removeAll { now >= it.value }
        if (token !in reconnectAt && reconnectAt.size >= 64) return false
        if (now < (reconnectAt[token] ?: 0)) return false
        reconnectAt[token] = now + 5_000
        // A late disconnect from an older attempt must never remove a returning session.
        val link = Link("ble:client:${UUID.randomUUID()}", device, true, token)
        links[link.id] = link
        try {
            link.gatt = device.connectGatt(context, false, clientCallbacks(link), BluetoothDevice.TRANSPORT_LE)
            handler.postDelayed({ if (!link.started) link.closeBecause("SETUP_TIMEOUT") }, 12_000)
            return true
        } catch (_: SecurityException) { link.close() } catch (_: IllegalStateException) { link.close() }
        return false
    }
    public fun tokenFor(linkId: String): String? = links[linkId]?.let { it.token ?: deviceTokens[it.device.address] }
    public suspend fun stop(): Unit = withContext(Dispatchers.Main.immediate) {
        links.values.toList().forEach { it.closeNow("REQUESTED") }
        links.clear(); deviceTokens.clear(); reconnectAt.clear(); serverMtus.clear(); candidates.clear()
        serviceReady?.completeExceptionally(IOException("LINK_CLOSED")); serviceReady = null
        try { server?.close() } catch (_: SecurityException) { }
        server = null; outbound = null
    }

    private inner class Link(override val id: String, val device: BluetoothDevice, val client: Boolean, val token: String?) : MeshLink {
        override val transport: String = "Bluetooth LE"
        var gatt: BluetoothGatt? = null
        var write: BluetoothGattCharacteristic? = null
        var mtu = 23
        @Volatile var started = false
        @Volatile var ended = false
        var operation: CompletableDeferred<Unit>? = null
        val assembler = FrameAssembler(SystemClock::elapsedRealtime)
        val frameAcks = ConcurrentHashMap<Int, CompletableDeferred<Unit>>()
        val writeMutex = Mutex()
        fun opened() { if (!started && !ended) { started = true; onOpen(this) } }
        fun receive(bytes: ByteArray) {
            if (ended) return
            opened()
            if (bytes.size == 8 && ByteBuffer.wrap(bytes).int == ACK_MAGIC) {
                frameAcks[ByteBuffer.wrap(bytes, 4, 4).int]?.complete(Unit); return
            }
            try {
                assembler.accept(bytes)?.let { complete ->
                    val frameId = ByteBuffer.wrap(bytes).int
                    scope.launch { try { writeMutex.withLock { writeChunk(ByteBuffer.allocate(8).putInt(ACK_MAGIC).putInt(frameId).array()) } } catch (_: IOException) { close() } }
                    onFrame(this, complete)
                }
            } catch (e: MeshFailure) { closeBecause(e.code) }
        }
        override suspend fun send(frame: ByteArray) {
            if (ended || !started) throw IOException("LINK_CLOSED")
            val id = sequence.incrementAndGet()
            val ack = CompletableDeferred<Unit>()
            frameAcks[id] = ack
            try {
                val chunks = FrameAssembler.chunks(frame,id,mtu)
                withTimeout((chunks.size * 300L).coerceIn(15_000,60_000)) {
                    writeMutex.withLock { for (chunk in chunks) writeChunk(chunk) }
                    ack.await()
                }
            } catch (e: kotlinx.coroutines.TimeoutCancellationException) { closeBecause("FRAME_TIMEOUT"); throw IOException("FRAME_TIMEOUT", e) }
            finally { frameAcks.remove(id) }
        }
        suspend fun writeChunk(bytes: ByteArray) {
            try {
                withTimeout(8_000) {
                    val done = CompletableDeferred<Unit>()
                    withContext(Dispatchers.Main.immediate) {
                        if (ended) throw IOException("LINK_CLOSED")
                        operation = done
                        val ok = if (client) {
                            val characteristic = write ?: throw IOException("GATT_NOT_READY")
                            val conn = gatt ?: throw IOException("LINK_CLOSED")
                            if (Build.VERSION.SDK_INT >= 33) conn.writeCharacteristic(characteristic, bytes, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT) == BluetoothStatusCodes.SUCCESS
                            else { characteristic.value = bytes; characteristic.writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT; conn.writeCharacteristic(characteristic) }
                        } else {
                            val notifications = outbound ?: throw IOException("GATT_NOT_READY")
                            val host = server ?: throw IOException("LINK_CLOSED")
                            if (Build.VERSION.SDK_INT >= 33) host.notifyCharacteristicChanged(device, notifications, true, bytes) == BluetoothStatusCodes.SUCCESS
                            else { notifications.value = bytes; host.notifyCharacteristicChanged(device, notifications, true) }
                        }
                        if (!ok) { operation = null;closeBecause("WRITE_REJECTED"); throw IOException("GATT_WRITE_FAILED") }
                    }
                    done.await()
                }
            } catch (e: kotlinx.coroutines.TimeoutCancellationException) { closeBecause("CHUNK_TIMEOUT");throw IOException("CHUNK_TIMEOUT", e) }
            catch (e: SecurityException) { throw IOException("PERMISSION_REVOKED", e) }
        }
        fun complete(status: Int) { val pending = operation; operation = null; if (status == BluetoothGatt.GATT_SUCCESS) pending?.complete(Unit) else pending?.completeExceptionally(IOException("GATT_STATUS")) }
        override fun close() { closeBecause("REQUESTED") }
        fun closeBecause(reason: String) { handler.post { closeNow(reason) } }
        fun closeNow(reason: String) {
            if (ended) return
            ended = true
            log.warn("ble.link_closed",LogField.Code("reason",reason),LogField.Code("role",if(client) "CLIENT" else "SERVER"))
            operation?.completeExceptionally(IOException("LINK_CLOSED")); operation = null
            frameAcks.values.forEach { it.completeExceptionally(IOException("LINK_CLOSED")) }; frameAcks.clear()
            links.remove(id)
            if (client) {
                try { gatt?.disconnect() } catch (_: SecurityException) { }
                try { gatt?.close() } catch (_: SecurityException) { }
                gatt = null
            } else try { server?.cancelConnection(device) } catch (_: SecurityException) { }
            onClose(id)
        }
    }
    private fun clientCallbacks(link: Link): BluetoothGattCallback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) { handler.post {
            if (link.ended) return@post
            if (status != BluetoothGatt.GATT_SUCCESS || newState == BluetoothProfile.STATE_DISCONNECTED) { link.closeBecause("DISCONNECTED_$status"); return@post }
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                link.gatt = gatt
                try { if (!gatt.requestMtu(517)) gatt.discoverServices() } catch (_: SecurityException) { link.close() }
            }
        } }
        override fun onMtuChanged(gatt: BluetoothGatt, mtu: Int, status: Int) { handler.post {
            if (link.ended) return@post
            link.mtu = if (status == BluetoothGatt.GATT_SUCCESS) mtu.coerceIn(23, 517) else 23
            try { if (!gatt.discoverServices()) link.close() } catch (_: SecurityException) { link.close() }
        } }
        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) { handler.post {
            if (link.ended || status != BluetoothGatt.GATT_SUCCESS) { link.closeBecause("DISCOVERY_STATUS_$status"); return@post }
            val service = gatt.getService(serviceId)
            link.write = service?.getCharacteristic(writeId)
            val notify = service?.getCharacteristic(notifyId)
            val descriptor = notify?.getDescriptor(cccd)
            if (link.write == null || notify == null || descriptor == null) { link.closeBecause("SERVICE_MISSING"); return@post }
            try {
                if (!gatt.setCharacteristicNotification(notify, true)) { link.close(); return@post }
                val ok = if (Build.VERSION.SDK_INT >= 33) gatt.writeDescriptor(descriptor, BluetoothGattDescriptor.ENABLE_INDICATION_VALUE) == BluetoothStatusCodes.SUCCESS
                else { descriptor.value = BluetoothGattDescriptor.ENABLE_INDICATION_VALUE; gatt.writeDescriptor(descriptor) }
                if (!ok) link.close()
            } catch (_: SecurityException) { link.close() }
        } }
        override fun onDescriptorWrite(gatt: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) { handler.post { if (status == BluetoothGatt.GATT_SUCCESS && descriptor.uuid == cccd) link.opened() else link.closeBecause("SUBSCRIBE_STATUS_$status") } }
        override fun onCharacteristicWrite(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, status: Int) { handler.post { link.complete(status) } }
        override fun onCharacteristicChanged(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, value: ByteArray) { if (characteristic.uuid == notifyId) handler.post { link.receive(value) } }
        @Deprecated("Legacy Android callback") override fun onCharacteristicChanged(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic) { if (Build.VERSION.SDK_INT < 33 && characteristic.uuid == notifyId) { val copy = characteristic.value?.copyOf() ?: return; handler.post { link.receive(copy) } } }
    }
    private val serverCallbacks = object : BluetoothGattServerCallback() {
        override fun onServiceAdded(status: Int, service: BluetoothGattService) { if (status == BluetoothGatt.GATT_SUCCESS) serviceReady?.complete(Unit) else serviceReady?.completeExceptionally(IOException("GATT_SERVICE_FAILED")) }
        override fun onConnectionStateChange(device: BluetoothDevice, status: Int, newState: Int) { handler.post {
            val existing = links.values.firstOrNull { !it.client && it.device.address == device.address }
            if (newState == BluetoothProfile.STATE_DISCONNECTED || status != BluetoothGatt.GATT_SUCCESS) { serverMtus.remove(device.address);existing?.close() }
            // Android reports shared ACL connectivity here even for our outgoing GATT client.
            // An incoming MeshLink exists only after this device subscribes to our characteristic.
        } }
        override fun onMtuChanged(device: BluetoothDevice, mtu: Int) { handler.post {
            if(serverMtus.size < 64 || serverMtus.containsKey(device.address)) serverMtus[device.address] = mtu.coerceIn(23,517)
            links.values.firstOrNull { !it.client && it.device.address == device.address }?.mtu = mtu.coerceIn(23, 517)
        } }
        override fun onDescriptorWriteRequest(device: BluetoothDevice, requestId: Int, descriptor: BluetoothGattDescriptor, preparedWrite: Boolean, responseNeeded: Boolean, offset: Int, value: ByteArray) { handler.post {
            var link = links.values.firstOrNull { !it.client && it.device.address == device.address }
            val subscription = descriptor.uuid == cccd && !preparedWrite && offset == 0 && value.contentEquals(BluetoothGattDescriptor.ENABLE_INDICATION_VALUE)
            if(subscription && link == null && links.size < 3) {
                link = Link("ble:server:${UUID.randomUUID()}",device,false,deviceTokens[device.address])
                link.mtu = serverMtus[device.address] ?: 23
                links[link.id] = link
            }
            val valid = link != null && subscription
            try { if (responseNeeded) server?.sendResponse(device, requestId, if (valid) BluetoothGatt.GATT_SUCCESS else BluetoothGatt.GATT_REQUEST_NOT_SUPPORTED, 0, null) } catch (_: SecurityException) { link?.close() }
            if (valid) link?.opened()
        } }
        override fun onCharacteristicWriteRequest(device: BluetoothDevice, requestId: Int, characteristic: BluetoothGattCharacteristic, preparedWrite: Boolean, responseNeeded: Boolean, offset: Int, value: ByteArray) { handler.post {
            val link = links.values.firstOrNull { !it.client && it.device.address == device.address }
            val valid = link?.started == true && characteristic.uuid == writeId && !preparedWrite && offset == 0 && value.size in 8..512
            try { if (responseNeeded) server?.sendResponse(device, requestId, if (valid) BluetoothGatt.GATT_SUCCESS else BluetoothGatt.GATT_REQUEST_NOT_SUPPORTED, 0, null) } catch (_: SecurityException) { link?.close() }
            if (valid) link?.receive(value)
        } }
        override fun onNotificationSent(device: BluetoothDevice, status: Int) { handler.post { links.values.firstOrNull { !it.client && it.device.address == device.address }?.complete(status) } }
    }
    private companion object { const val ACK_MAGIC = 0x474E4143; const val CANDIDATE_TTL_MS = 45_000L; const val FALLBACK_DELAY_MS = 6_000L }
}
