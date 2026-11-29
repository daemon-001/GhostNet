package com.daemon.ghostnet.core.mesh

/** Pure relay decisions; persistence, crypto verification, and radio effects stay outside. */
public object RoutingPolicy {
    public fun rejection(packet: MeshPacket, enabled: Boolean, senderTrusted: Boolean, recipientTrusted: Boolean): String? = when {
        !enabled -> "RELAY_DISABLED"
        packet.hops >= packet.hopLimit -> "HOP_LIMIT"
        packet.kind == PacketKind.EMERGENCY -> null
        !senderTrusted && !recipientTrusted -> "RELAY_POLICY"
        else -> null
    }
    public fun retryDelay(id: String, attempt: Int): Long = (2_000L shl attempt.coerceIn(0,5)) + (id.hashCode().toLong() and 1023)
    public fun eligible(neighbor: String, origin: String, blocked: Boolean): Boolean = neighbor != origin && !blocked
}
