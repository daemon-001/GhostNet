package com.daemon.ghostnet.core.mesh

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The part of the hotspot adapter the orchestrator drives. Kept small so tests can fake it. */
public interface HotspotControl {
    public val concurrent: Boolean
    public val hosting: Boolean
    public val hostStarting: Boolean
    public val joined: Boolean
    public val joining: Boolean
    public fun offeredPeers(): List<String>
    public fun startHosting()
    public fun stopHosting()
    public fun accept(peerId: String)
    public fun invitation(): String
}

/**
 * Applies [NetworkRolePolicy] on every reconcile tick. It owns hotspot hosting, joining and inviting, so
 * no screen has to. Invitations only go to trusted contacts over an already authenticated link.
 */
public class NetworkOrchestrator(
    private val hotspot: HotspotControl,
    private val invite: suspend (peerId: String, payload: String) -> Unit,
    private val clock: () -> Long,
) {
    private val mutableRole = MutableStateFlow(NetworkRole.SEARCHING)
    public val role: StateFlow<NetworkRole> = mutableRole.asStateFlow()
    private var unlinkedSince: Long? = null
    private var lastHostAttempt = Long.MIN_VALUE / 2
    private val lastInvite = mutableMapOf<String, Long>()

    /** Trusted, currently connected contacts only. */
    public suspend fun reconcile(localId: String, contacts: List<MeshPeerView>) {
        val now = clock()
        val peers = contacts.filter { it.trust == "TRUSTED" && it.connected }.map { peer ->
            NetworkPeer(peer.id, peer.connections.any { it.mode == ConnectionMode.HOTSPOT.name && it.online })
        }
        unlinkedSince = if (peers.any { !it.onHotspot }) unlinkedSince ?: now else null
        val snapshot = NetworkSnapshot(
            localId = localId, concurrent = hotspot.concurrent, hosting = hotspot.hosting, hostStarting = hotspot.hostStarting,
            joined = hotspot.joined, joining = hotspot.joining, peers = peers,
            offers = hotspot.offeredPeers().filter { id -> peers.any { it.id == id } },
            unlinkedForMs = unlinkedSince?.let { now - it } ?: 0,
        )
        mutableRole.value = NetworkRolePolicy.role(snapshot)
        for (action in NetworkRolePolicy.decide(snapshot)) {
            when (action) {
                NetworkAction.StartHosting -> if (now - lastHostAttempt >= HOST_RETRY_MS) { lastHostAttempt = now; hotspot.startHosting() }
                NetworkAction.StopHosting -> hotspot.stopHosting()
                is NetworkAction.Join -> try { hotspot.accept(action.peerId) } catch (_: MeshFailure) { }
                is NetworkAction.Invite -> if (now - (lastInvite[action.peerId] ?: Long.MIN_VALUE / 2) >= INVITE_RETRY_MS) {
                    lastInvite[action.peerId] = now
                    try { invite(action.peerId, hotspot.invitation()) } catch (_: MeshFailure) { lastInvite.remove(action.peerId) } catch (_: java.io.IOException) { lastInvite.remove(action.peerId) }
                }
            }
        }
    }

    public companion object {
        public const val HOST_RETRY_MS: Long = 20_000
        public const val INVITE_RETRY_MS: Long = 30_000
    }
}
