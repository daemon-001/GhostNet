package com.daemon.ghostnet.core.mesh

import com.daemon.ghostnet.core.identity.DisplayName
import com.daemon.ghostnet.core.identity.PublicIdentity
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.security.MessageDigest

public class MeshFailure(public val code: String) : Exception(code)

/** Versioned, length-delimited canonical bytes. Decode limits apply before allocation. */
public object Wire {
    public const val MAX_FRAME: Int = 4096
    public fun encode(block: DataOutputStream.() -> Unit): ByteArray = ByteArrayOutputStream().use { buffer ->
        DataOutputStream(buffer).use { it.block() }
        buffer.toByteArray().also { if (it.size > MAX_FRAME) throw MeshFailure("FRAME_TOO_LARGE") }
    }
    public fun <T> decode(bytes: ByteArray, block: DataInputStream.() -> T): T {
        if (bytes.isEmpty() || bytes.size > MAX_FRAME) throw MeshFailure("FRAME_TOO_LARGE")
        try {
            return DataInputStream(ByteArrayInputStream(bytes)).use { input ->
                val result = input.block()
                if (input.available() != 0) throw MeshFailure("TRAILING_DATA")
                result
            }
        } catch (e: MeshFailure) { throw e } catch (_: java.io.IOException) { throw MeshFailure("MALFORMED") }
    }
    public fun DataOutputStream.blob(value: ByteArray, max: Int = MAX_FRAME) {
        if (value.size > max) throw MeshFailure("FIELD_TOO_LARGE")
        writeShort(value.size); write(value)
    }
    public fun DataInputStream.blob(max: Int): ByteArray {
        val size = readUnsignedShort()
        if (size > max || size > available()) throw MeshFailure("MALFORMED")
        return ByteArray(size).also { readFully(it) }
    }
    public fun DataOutputStream.text(value: String, max: Int) { blob(value.toByteArray(Charsets.UTF_8), max) }
    public fun DataInputStream.text(max: Int): String = utf8(blob(max))
    public fun utf8(value: ByteArray): String = try {
        Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(value)).toString()
    } catch (_: java.nio.charset.CharacterCodingException) { throw MeshFailure("INVALID_UTF8") }
    public fun hash(value: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(value)
    public fun hex(value: ByteArray): String = value.joinToString("") { "%02x".format(it.toInt() and 255) }
}

public enum class PacketKind { HELLO, PROOF, TRUST, DATA, RECEIPT, RELAY_ACK, EMERGENCY, LINK_POLICY, CONTACT, NETWORK_INVITE, PING, PONG, CAPABILITIES }

public data class MeshPacket(
    public val id: String,
    public val identity: PublicIdentity,
    public val recipient: String,
    public val createdAt: Long,
    public val expiresAt: Long,
    public val kind: PacketKind,
    public val payload: ByteArray,
    public val hopLimit: Int = 5,
    public val hops: Int = 0,
    public val signature: ByteArray = byteArrayOf(),
) {
    public val sender: String get() = identity.publicIdHex()
    public fun authenticatedBytes(): ByteArray = with(Wire) { encode {
        writeInt(0x474E5032); writeByte(2); text(id, 32); blob(identity.encoded(), 65); text(recipient, 64)
        writeLong(createdAt); writeLong(expiresAt); writeByte(kind.ordinal); writeByte(hopLimit); blob(payload, 2048)
    } }
    public fun encoded(): ByteArray = with(Wire) { encode { blob(authenticatedBytes(), 3000); writeByte(hops); blob(signature, 64) } }
    public fun signed(crypto: MeshCrypto): MeshPacket = copy(signature = crypto.sign(authenticatedBytes()))
    public companion object {
        public fun decode(bytes: ByteArray, now: Long): MeshPacket = with(Wire) { decode(bytes) {
            val canonical = blob(3000)
            val hops = readUnsignedByte()
            val signature = blob(64)
            val packet = decode(canonical) {
                if (readInt() != 0x474E5032 || readUnsignedByte() != 2) throw MeshFailure("WRONG_VERSION")
                val id = text(32)
                val identity = PublicIdentity.decode(blob(65)) ?: throw MeshFailure("INVALID_IDENTITY")
                val recipient = text(64)
                val created = readLong(); val expires = readLong()
                val kind = PacketKind.entries.getOrNull(readUnsignedByte()) ?: throw MeshFailure("INVALID_TYPE")
                val limit = readUnsignedByte(); val payload = blob(2048)
                if (!id.matches(Regex("[0-9a-f]{32}")) || (recipient.isNotEmpty() && !recipient.matches(Regex("[0-9a-f]{64}")))) throw MeshFailure("INVALID_ID")
                if (limit !in 1..8 || hops > limit || signature.size != 64) throw MeshFailure("INVALID_HOPS")
                if (created < 0 || expires <= now || created > now + 120_000 || expires <= created || expires - created > 86_400_000) throw MeshFailure("EXPIRED")
                if ((kind in listOf(PacketKind.HELLO,PacketKind.EMERGENCY)) != recipient.isEmpty()) throw MeshFailure("INVALID_RECIPIENT")
                MeshPacket(id, identity, recipient, created, expires, kind, payload, limit, hops, signature)
            }
            packet
        } }
    }
}

public data class PeerHello(public val name: String, public val nonce: ByteArray) {
    public fun encoded(): ByteArray = with(Wire) { encode { text(name, 128); blob(nonce, 32) } }
    public companion object {
        public fun decode(bytes: ByteArray): PeerHello = with(Wire) { decode(bytes) {
            val raw = text(128)
            val name = DisplayName.normalize(raw)?.takeIf { it == raw } ?: throw MeshFailure("INVALID_NAME")
            val nonce = blob(32)
            if (nonce.size != 32) throw MeshFailure("INVALID_CHALLENGE")
            PeerHello(name, nonce)
        } }
    }
}

/** Bounded GATT framing, including strict offsets and timeout; frames never reach routing partially. */
public class FrameAssembler(private val clock: () -> Long) {
    private var buffer: ByteArray? = null
    private var position = 0
    private var sequence = 0
    private var expires = 0L
    private var absoluteDeadline = 0L
    public fun accept(chunk: ByteArray): ByteArray? {
        if (chunk.size < 12 || chunk.size > 512) throw MeshFailure("INVALID_CHUNK")
        val header = ByteBuffer.wrap(chunk)
        val id = header.int; val total = header.int; val offset = header.int
        if (total !in 1..Wire.MAX_FRAME || offset < 0 || offset + chunk.size - 12 > total) throw MeshFailure("INVALID_CHUNK")
        if (offset == 0) { buffer = ByteArray(total); position = 0; sequence = id; expires = clock() + 15_000; absoluteDeadline = clock() + 60_000 }
        val target = buffer ?: throw MeshFailure("MISSING_CHUNK")
        if (clock() > expires || clock() > absoluteDeadline || id != sequence || total != target.size || offset != position) { buffer = null; throw MeshFailure("INVALID_CHUNK_ORDER") }
        chunk.copyInto(target, position, 12)
        position += chunk.size - 12
        expires = clock() + 15_000
        if (position == target.size) { buffer = null; return target }
        return null
    }
    public companion object {
        public fun chunks(frame: ByteArray, id: Int, mtu: Int): List<ByteArray> {
            require(frame.size in 1..Wire.MAX_FRAME)
            val payload = (mtu - 15).coerceIn(5, 497)
            return frame.asList().chunked(payload).mapIndexed { index, part ->
                ByteBuffer.allocate(12 + part.size).putInt(id).putInt(frame.size).putInt(index * payload).put(part.toByteArray()).array()
            }
        }
    }
}
