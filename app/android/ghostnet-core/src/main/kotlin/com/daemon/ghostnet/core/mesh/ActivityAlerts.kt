package com.daemon.ghostnet.core.mesh

public enum class AlertKind { REQUEST, MESSAGE, BROADCAST }

/**
 * One thing the user should hear about. `text` never holds private message content; broadcasts
 * are public, so their text is allowed.
 */
public data class ActivityAlert(
    public val id: String,
    public val kind: AlertKind,
    public val title: String,
    public val text: String,
    /** Where the user would read it: `messages`, `peer:<id>` or `broadcast`. The UI reports the same values as being viewed. */
    public val target: String,
)

/**
 * Compares two consecutive mesh snapshots and reports what is new. The first loaded snapshot is a
 * baseline, so history that already existed never alerts.
 */
public object ActivityAlerts {
    public fun plan(previous: MeshSnapshot?, current: MeshSnapshot): List<ActivityAlert> {
        if (previous == null || !previous.loaded || !current.loaded) return emptyList()
        val alerts = mutableListOf<ActivityAlert>()
        for (peer in current.peers) {
            if (!isRequest(peer)) continue
            val before = previous.peers.firstOrNull { it.id == peer.id }
            if (before != null && isRequest(before)) continue
            alerts += ActivityAlert("request:${peer.id}", AlertKind.REQUEST, "${peer.name} wants to connect", "Tap to review the request.", "messages")
        }
        val known = previous.messages.mapTo(HashSet()) { "${it.sender}:${it.id}" }
        for (message in current.messages) {
            if (message.outgoing || "${message.sender}:${message.id}" in known) continue
            if (message.emergency) {
                if (current.emergencyMuted) continue
                val name = current.peers.firstOrNull { it.id == message.sender }?.name ?: UNKNOWN_SENDER
                alerts += ActivityAlert(
                    "broadcast:${message.sender}:${message.id}", AlertKind.BROADCAST,
                    "Nearby broadcast · $name ${senderTag(message.sender)}", message.body, "broadcast",
                )
            } else {
                val name = current.peers.firstOrNull { it.id == message.peerId }?.name ?: "a nearby phone"
                alerts += ActivityAlert("message:${message.sender}:${message.id}", AlertKind.MESSAGE, "New message from $name", "Tap to open the chat.", "peer:${message.peerId}")
            }
        }
        return alerts
    }

    /** `#` plus the first 4 characters of the sender's fingerprint (the start of the public ID). */
    public fun senderTag(senderId: String): String = "#" + senderId.take(4).uppercase()

    private fun isRequest(peer: MeshPeerView): Boolean = peer.confirmedRemote && !peer.confirmedLocal && peer.trust != "BLOCKED"

    private const val UNKNOWN_SENDER: String = "Unknown ghost"
}

/** Allows at most `max` alerts in any `windowMs`, so a flood of requests cannot flood the shade. */
public class AlertLimiter(private val max: Int, private val windowMs: Long, private val clock: () -> Long) {
    private val times = ArrayDeque<Long>()

    @Synchronized
    public fun allow(): Boolean {
        val now = clock()
        while (times.isNotEmpty() && now - times.first() >= windowMs) times.removeFirst()
        if (times.size >= max) return false
        times.addLast(now)
        return true
    }
}
