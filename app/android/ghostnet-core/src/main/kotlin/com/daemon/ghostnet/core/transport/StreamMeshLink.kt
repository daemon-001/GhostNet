package com.daemon.ghostnet.core.transport

import com.daemon.ghostnet.core.mesh.ConnectionMode
import com.daemon.ghostnet.core.mesh.MeshLink
import com.daemon.ghostnet.core.mesh.Wire
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/** Shared bounded whole-frame/ACK protocol for RFCOMM and local TCP adapters. */
public class StreamMeshLink(
    initialMode: ConnectionMode,
    input: InputStream,
    output: OutputStream,
    private val shutdown: () -> Unit,
    private val scope: CoroutineScope,
    private val onFrame: (MeshLink,ByteArray) -> Unit,
    private val onClose: (String) -> Unit,
    override val expectedPeerId: String = "",
) : MeshLink {
    override val id: String = "${initialMode.name}:${UUID.randomUUID()}"
    @Volatile private var currentMode = initialMode
    override val mode: ConnectionMode get() = currentMode
    override val transport: String get() = mode.label
    override fun updateNetworkMode(value: ConnectionMode) {
        if(currentMode in listOf(ConnectionMode.LOCAL_WIFI,ConnectionMode.HOTSPOT) && value in listOf(ConnectionMode.LOCAL_WIFI,ConnectionMode.HOTSPOT)) currentMode = value
    }
    private val input = DataInputStream(input)
    private val output = DataOutputStream(output)
    private val ended = AtomicBoolean(false)
    private val writes = Mutex()
    private val sequence = AtomicInteger()
    private val acknowledgements = ConcurrentHashMap<Int,CompletableDeferred<Unit>>()

    public fun start() {
        scope.launch(Dispatchers.IO) {
            try {
                while (!ended.get()) {
                    val first = input.read()
                    if (first == -1) break
                    val watchdog = scope.launch { delay(15_000); close() }
                    try {
                        val size = (first shl 24) or (input.readUnsignedByte() shl 16) or (input.readUnsignedByte() shl 8) or input.readUnsignedByte()
                        val serial = input.readInt()
                        if (size == 0) { acknowledgements[serial]?.complete(Unit); continue }
                        if (size !in 1..Wire.MAX_FRAME) throw IOException("INVALID_FRAME_SIZE")
                        val bytes = ByteArray(size)
                        input.readFully(bytes)
                        onFrame(this@StreamMeshLink,bytes)
                        scope.launch { try { write(byteArrayOf(),serial) } catch (_: IOException) { close() } }
                    } finally { watchdog.cancel() }
                }
            } catch (_: IOException) { /* close reports loss without exception text. */ }
            finally { close() }
        }
    }

    private suspend fun write(frame: ByteArray, serial: Int) = writes.withLock {
        if (ended.get()) throw IOException("LINK_CLOSED")
        val watchdog = scope.launch { delay(10_000); close() }
        try {
            withContext(Dispatchers.IO) {
                output.writeInt(frame.size); output.writeInt(serial)
                output.write(frame); output.flush()
            }
        } finally { watchdog.cancel() }
    }

    override suspend fun send(frame: ByteArray) {
        if (frame.isEmpty() || frame.size > Wire.MAX_FRAME || ended.get()) throw IOException("INVALID_FRAME")
        val serial = sequence.incrementAndGet()
        val done = CompletableDeferred<Unit>()
        acknowledgements[serial] = done
        try { write(frame,serial); withTimeout(15_000) { done.await() } }
        catch (e: TimeoutCancellationException) { close(); throw IOException("FRAME_TIMEOUT",e) }
        finally { acknowledgements.remove(serial) }
    }

    override fun close() {
        if (!ended.compareAndSet(false,true)) return
        try { shutdown() } catch (_: IOException) { }
        acknowledgements.values.forEach { it.completeExceptionally(IOException("LINK_CLOSED")) }
        acknowledgements.clear()
        onClose(id)
    }
}

public data class AdapterSnapshot(
    public val mode: String,
    public val state: String = "IDLE",
    public val errorCode: String = "",
    public val detail: String = "",
    public val inviteCode: String = "",
    public val networkName: String = "",
    public val networkPassword: String = "",
    public val candidates: List<String> = emptyList(),
)
