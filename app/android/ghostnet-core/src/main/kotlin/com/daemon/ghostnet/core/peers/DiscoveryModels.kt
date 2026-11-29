package com.daemon.ghostnet.core.peers

import kotlinx.coroutines.flow.StateFlow

/** Foreground discovery only. A sighting is neither a connection nor a trusted identity. */
public enum class DiscoveryState {
    IDLE, DISCOVERING, PERMISSION_REQUIRED, PERMISSION_DENIED, DISABLED, UNSUPPORTED, ERROR,
}

public data class DiscoveredPeer(
    public val token: String,
    public val rssi: Int,
    public val lastSeenElapsedMs: Long,
    public val state: String,
    public val displayName: String? = null,
    public val publicId: String? = null,
)

public data class DiscoverySnapshot(
    public val state: DiscoveryState,
    public val advertising: Boolean = false,
    public val canAdvertise: Boolean = false,
    public val peers: List<DiscoveredPeer> = emptyList(),
    public val remainingSeconds: Int = 0,
    public val errorCode: String? = null,
)

/** No Android or React Native dependencies; a fake can drive the same UI contract. */
public interface DiscoveryTransport {
    public val state: StateFlow<DiscoverySnapshot>
    public suspend fun refresh(): DiscoverySnapshot
    public suspend fun start(): DiscoverySnapshot
    public suspend fun stop(): DiscoverySnapshot
    public suspend fun permissionDenied(permanently: Boolean): DiscoverySnapshot
}

/** Bounded peer sightings. Tokens are random radio aliases, never Bluetooth addresses. */
public class PeerTable(private val clock: () -> Long, private val capacity: Int = 64) {
    private val peers = linkedMapOf<String, DiscoveredPeer>()

    public fun observe(token: String, rssi: Int) {
        if (!token.matches(Regex("[0-9a-f]{16}")) || rssi !in -127..20) return
        if (token !in peers && peers.size >= capacity) return
        val old = peers[token]
        peers[token] = DiscoveredPeer(token, rssi, clock(), "DISCOVERED", old?.displayName, old?.publicId)
    }

    public fun identify(token: String, name: String, publicId: String) { peers[token]?.let { peers[token] = it.copy(displayName = name, publicId = publicId) } }

    public fun snapshot(active: Boolean): List<DiscoveredPeer> {
        val now = clock()
        peers.entries.removeAll { now - it.value.lastSeenElapsedMs >= RETENTION_MS }
        return peers.values.map {
            it.copy(state = if (active && now - it.lastSeenElapsedMs < FRESH_MS) "DISCOVERED" else "KNOWN")
        }.sortedByDescending { it.lastSeenElapsedMs }
    }

    public fun clear(): Unit = peers.clear()

    private companion object {
        const val FRESH_MS = 30_000L
        const val RETENTION_MS = 120_000L
    }
}

/** Legacy service-data payload: version byte + eight random bytes (30 bytes with AD overhead). */
public object DiscoveryAdvertisement {
    public const val SERVICE_UUID: String = "8d94f0e7-3a62-4f91-b6e5-47686f73744e"
    public const val VERSION: Byte = 1

    public fun encode(randomToken: ByteArray): ByteArray {
        require(randomToken.size == 8)
        return byteArrayOf(VERSION) + randomToken
    }

    public fun decode(payload: ByteArray?): String? {
        if (payload == null || payload.size != 9 || payload[0] != VERSION) return null
        return payload.drop(1).joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }
}
