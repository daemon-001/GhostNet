package com.daemon.ghostnet.core.mesh

/** Role of this phone in the self-forming local Wi-Fi tree. */
public enum class NetworkRole {
    /** No trusted peer needs a Wi-Fi path, or none is in reach. */
    SEARCHING,
    /** Hosts a local-only hotspot and has not joined another phone's hotspot. */
    ROOT,
    /** Joined to a parent hotspot and also hosts its own, which extends the network. */
    HUB,
    /** Joined to a parent hotspot and does not host. */
    LEAF,
}

/** A trusted contact that currently has a live authenticated link of any kind. */
public data class NetworkPeer(public val id: String, public val onHotspot: Boolean)

/** Everything the policy may look at. Pure data so the policy runs without a device. */
public data class NetworkSnapshot(
    public val localId: String,
    /** True when the radio can host a hotspot and stay joined to another one at the same time. */
    public val concurrent: Boolean,
    public val hosting: Boolean,
    public val hostStarting: Boolean,
    public val joined: Boolean,
    public val joining: Boolean,
    public val peers: List<NetworkPeer>,
    /** Peer IDs that sent a hotspot invitation that has not expired. */
    public val offers: List<String>,
    /** How long a trusted peer has continuously lacked a Wi-Fi path. Zero when none does. */
    public val unlinkedForMs: Long,
)

public sealed interface NetworkAction {
    public data object StartHosting : NetworkAction
    public data object StopHosting : NetworkAction
    public data class Join(public val peerId: String) : NetworkAction
    public data class Invite(public val peerId: String) : NetworkAction
}

/**
 * Chooses Root, Hub or Leaf behaviour from radio capability and what is around.
 *
 * A phone that can host and stay joined at once (concurrent) extends the network. A phone that can only
 * do one at a time hosts only when it is alone, and otherwise joins. Offers from peers whose ID sorts
 * lower win, so two phones that both start hosting settle on one parent instead of joining each other.
 */
public object NetworkRolePolicy {
    /** A single-radio phone waits this long for an invitation before it hosts. */
    public const val HOST_GRACE_MS: Long = 8_000

    public fun role(state: NetworkSnapshot): NetworkRole = when {
        state.hosting && state.joined -> NetworkRole.HUB
        state.hosting -> NetworkRole.ROOT
        state.joined -> NetworkRole.LEAF
        else -> NetworkRole.SEARCHING
    }

    public fun decide(state: NetworkSnapshot): List<NetworkAction> {
        val unlinked = state.peers.filter { !it.onHotspot }
        val busy = state.hostStarting || state.joining
        val offer = state.offers.filter { it < state.localId || !state.hosting }.minOrNull()
        if (!state.joined && !state.joining && offer != null) {
            if (!state.hosting || state.concurrent) return listOf(NetworkAction.Join(offer))
            // A single-radio phone cannot keep clients and join, so it only yields while it has none.
            if (state.peers.none { it.onHotspot }) return listOf(NetworkAction.StopHosting, NetworkAction.Join(offer))
        }
        if (busy) return emptyList()
        if (!state.hosting) {
            if (state.joined && !state.concurrent) return emptyList()
            if (unlinked.isEmpty()) return emptyList()
            val ready = state.concurrent || state.unlinkedForMs >= HOST_GRACE_MS
            return if (ready) listOf(NetworkAction.StartHosting) else emptyList()
        }
        if (state.peers.isEmpty()) return listOf(NetworkAction.StopHosting)
        return unlinked.map { NetworkAction.Invite(it.id) }
    }
}
