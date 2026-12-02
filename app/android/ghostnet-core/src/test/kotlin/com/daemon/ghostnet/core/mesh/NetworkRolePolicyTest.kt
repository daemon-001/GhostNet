package com.daemon.ghostnet.core.mesh

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NetworkRolePolicyTest {
    private fun state(
        localId: String = "b",
        concurrent: Boolean = false,
        hosting: Boolean = false,
        hostStarting: Boolean = false,
        joined: Boolean = false,
        joining: Boolean = false,
        peers: List<NetworkPeer> = emptyList(),
        offers: List<String> = emptyList(),
        unlinkedForMs: Long = 0,
    ) = NetworkSnapshot(localId, concurrent, hosting, hostStarting, joined, joining, peers, offers, unlinkedForMs)

    private val stranger = NetworkPeer("a", onHotspot = false)

    @Test fun `a phone with no trusted peer in reach does nothing`() {
        assertEquals(emptyList<NetworkAction>(), NetworkRolePolicy.decide(state(concurrent = true)))
        assertEquals(NetworkRole.SEARCHING, NetworkRolePolicy.role(state()))
    }

    @Test fun `a concurrent phone hosts at once when a peer has no Wi-Fi path`() {
        assertEquals(listOf(NetworkAction.StartHosting), NetworkRolePolicy.decide(state(concurrent = true, peers = listOf(stranger))))
    }

    @Test fun `a single-radio phone waits for an invitation before it hosts`() {
        val waiting = state(peers = listOf(stranger), unlinkedForMs = NetworkRolePolicy.HOST_GRACE_MS - 1)
        assertEquals(emptyList<NetworkAction>(), NetworkRolePolicy.decide(waiting))
        val alone = waiting.copy(unlinkedForMs = NetworkRolePolicy.HOST_GRACE_MS)
        assertEquals(listOf(NetworkAction.StartHosting), NetworkRolePolicy.decide(alone))
    }

    @Test fun `an invitation is accepted at once and cancels the wait`() {
        val actions = NetworkRolePolicy.decide(state(peers = listOf(stranger), offers = listOf("a")))
        assertEquals(listOf<NetworkAction>(NetworkAction.Join("a")), actions)
    }

    @Test fun `a hosting phone invites peers that lack a Wi-Fi path`() {
        val actions = NetworkRolePolicy.decide(state(hosting = true, peers = listOf(stranger, NetworkPeer("c", onHotspot = true))))
        assertEquals(listOf<NetworkAction>(NetworkAction.Invite("a")), actions)
        assertEquals(NetworkRole.ROOT, NetworkRolePolicy.role(state(hosting = true)))
    }

    @Test fun `a concurrent phone joins a parent and keeps hosting to extend the network`() {
        val hub = state(concurrent = true, hosting = true, offers = listOf("a"), peers = listOf(stranger))
        assertEquals(listOf<NetworkAction>(NetworkAction.Join("a")), NetworkRolePolicy.decide(hub))
        assertEquals(NetworkRole.HUB, NetworkRolePolicy.role(hub.copy(joined = true)))
    }

    @Test fun `a joined hub hosts for newcomers while a joined single-radio phone never hosts`() {
        val newcomer = listOf(NetworkPeer("parent", onHotspot = true), NetworkPeer("new", onHotspot = false))
        assertEquals(listOf(NetworkAction.StartHosting), NetworkRolePolicy.decide(state(concurrent = true, joined = true, peers = newcomer)))
        assertEquals(emptyList<NetworkAction>(), NetworkRolePolicy.decide(state(concurrent = false, joined = true, peers = newcomer, unlinkedForMs = 60_000)))
        assertEquals(NetworkRole.LEAF, NetworkRolePolicy.role(state(joined = true)))
    }

    @Test fun `a single-radio host with no clients yields to a lower ID but never to a higher one`() {
        val peers = listOf(stranger)
        assertEquals(
            listOf(NetworkAction.StopHosting, NetworkAction.Join("a")),
            NetworkRolePolicy.decide(state(localId = "b", hosting = true, peers = peers, offers = listOf("a"))),
        )
        assertTrue(NetworkAction.Join("c") !in NetworkRolePolicy.decide(state(localId = "b", hosting = true, peers = listOf(NetworkPeer("c", false)), offers = listOf("c"))))
    }

    @Test fun `a single-radio host with clients keeps them instead of joining`() {
        val actions = NetworkRolePolicy.decide(state(hosting = true, peers = listOf(stranger, NetworkPeer("c", true)), offers = listOf("a")))
        assertEquals(listOf<NetworkAction>(NetworkAction.Invite("a")), actions)
    }

    @Test fun `a host with nobody in reach stops to save battery`() {
        assertEquals(listOf(NetworkAction.StopHosting), NetworkRolePolicy.decide(state(hosting = true)))
    }

    @Test fun `nothing is started while a hotspot or join is already in progress`() {
        assertEquals(emptyList<NetworkAction>(), NetworkRolePolicy.decide(state(concurrent = true, hostStarting = true, peers = listOf(stranger))))
        assertEquals(emptyList<NetworkAction>(), NetworkRolePolicy.decide(state(concurrent = true, joining = true, peers = listOf(stranger))))
    }
}

class NetworkOrchestratorTest {
    private class FakeHotspot(
        override var concurrent: Boolean = false,
        override var hosting: Boolean = false,
        override var hostStarting: Boolean = false,
        override var joined: Boolean = false,
        override var joining: Boolean = false,
        var offers: List<String> = emptyList(),
    ) : HotspotControl {
        val calls = mutableListOf<String>()
        override fun offeredPeers() = offers
        override fun startHosting() { calls += "start" }
        override fun stopHosting() { calls += "stop" }
        override fun accept(peerId: String) { calls += "accept:$peerId" }
        override fun invitation() = "payload"
    }

    private fun peer(id: String, trust: String = "TRUSTED", connected: Boolean = true, hotspot: Boolean = false) = MeshPeerView(
        id, id, "", trust, connected, "BLE", "", false, false,
        listOf(PeerConnectionView(ConnectionMode.HOTSPOT.name, "Hotspot", hotspot)),
        "AUTO", "AUTO", "", "CONNECTED", false, true,
    )

    @Test fun `only trusted connected contacts are invited, and each only once per interval`() = runTest {
        var now = 1_000L
        val invited = mutableListOf<String>()
        val hotspot = FakeHotspot(hosting = true)
        val orchestrator = NetworkOrchestrator(hotspot, { id, _ -> invited += id }, { now })
        val peers = listOf(peer("a"), peer("pending", trust = "PENDING"), peer("gone", connected = false))
        orchestrator.reconcile("z", peers)
        now += 1_000
        orchestrator.reconcile("z", peers)
        assertEquals(listOf("a"), invited)
        now += NetworkOrchestrator.INVITE_RETRY_MS
        orchestrator.reconcile("z", peers)
        assertEquals(listOf("a", "a"), invited)
    }

    @Test fun `an offer from someone who is not a connected trusted contact is ignored`() = runTest {
        val hotspot = FakeHotspot(offers = listOf("stranger"))
        NetworkOrchestrator(hotspot, { _, _ -> }, { 0 }).reconcile("z", listOf(peer("a")))
        assertTrue(hotspot.calls.none { it.startsWith("accept") })
    }

    @Test fun `a failed hotspot start is not retried every tick`() = runTest {
        var now = 0L
        val hotspot = FakeHotspot(concurrent = true)
        val orchestrator = NetworkOrchestrator(hotspot, { _, _ -> }, { now })
        orchestrator.reconcile("z", listOf(peer("a")))
        now += 3_000
        orchestrator.reconcile("z", listOf(peer("a")))
        assertEquals(listOf("start"), hotspot.calls)
        now += NetworkOrchestrator.HOST_RETRY_MS
        orchestrator.reconcile("z", listOf(peer("a")))
        assertEquals(listOf("start", "start"), hotspot.calls)
    }

    @Test fun `role follows the hotspot state`() = runTest {
        val hotspot = FakeHotspot(concurrent = true, hosting = true, joined = true)
        val orchestrator = NetworkOrchestrator(hotspot, { _, _ -> }, { 0 })
        orchestrator.reconcile("z", listOf(peer("a", hotspot = true)))
        assertEquals(NetworkRole.HUB, orchestrator.role.value)
    }
}
