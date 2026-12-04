package com.daemon.ghostnet.core.mesh

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ActivityAlertsTest {
    private val peerId = "ab".repeat(32)
    private val strangerId = "9f3c" + "00".repeat(30)

    private fun peer(id: String = peerId, remote: Boolean = false, local: Boolean = false, trust: String = "UNVERIFIED") =
        MeshPeerView(id, "Mira", "", trust, true, "BLE", "", local, remote, emptyList(), "AUTO", "AUTO", "", "OFFLINE", false, true)

    private fun message(id: String, sender: String = peerId, outgoing: Boolean = false, emergency: Boolean = false, body: String = "secret text") =
        MeshMessageView(id, if (emergency) "emergency" else sender, sender, body, 1L, outgoing, if (outgoing) "SENT_TO_PEER" else "RECEIVED", emergency, "BLE")

    private fun snapshot(peers: List<MeshPeerView> = emptyList(), messages: List<MeshMessageView> = emptyList(), muted: Boolean = false, loaded: Boolean = true) =
        MeshSnapshot(peers = peers, messages = messages, emergencyMuted = muted, loaded = loaded)

    @Test fun `the first loaded snapshot is a baseline and never alerts`() {
        val current = snapshot(listOf(peer(remote = true)), listOf(message("1")))
        assertTrue(ActivityAlerts.plan(null, current).isEmpty())
        assertTrue(ActivityAlerts.plan(snapshot(loaded = false), current).isEmpty())
    }

    @Test fun `a new incoming request alerts once`() {
        val before = snapshot(listOf(peer()))
        val after = snapshot(listOf(peer(remote = true)))
        val alerts = ActivityAlerts.plan(before, after)
        assertEquals(listOf(AlertKind.REQUEST), alerts.map { it.kind })
        assertEquals("Mira wants to connect", alerts.single().title)
        assertTrue(ActivityAlerts.plan(after, after).isEmpty())
    }

    @Test fun `blocked or already accepted requests do not alert`() {
        assertTrue(ActivityAlerts.plan(snapshot(), snapshot(listOf(peer(remote = true, trust = "BLOCKED")))).isEmpty())
        assertTrue(ActivityAlerts.plan(snapshot(), snapshot(listOf(peer(remote = true, local = true)))).isEmpty())
    }

    @Test fun `a new private message alerts without its text`() {
        val alerts = ActivityAlerts.plan(snapshot(listOf(peer())), snapshot(listOf(peer()), listOf(message("1"))))
        val alert = alerts.single()
        assertEquals(AlertKind.MESSAGE, alert.kind)
        assertFalse(alert.title.contains("secret"))
        assertFalse(alert.text.contains("secret"))
    }

    @Test fun `own and already known messages do not alert`() {
        val known = message("1")
        val before = snapshot(messages = listOf(known))
        assertTrue(ActivityAlerts.plan(before, snapshot(messages = listOf(message("2", outgoing = true), known))).isEmpty())
    }

    @Test fun `a broadcast alerts with the sender name and four character tag`() {
        val alerts = ActivityAlerts.plan(snapshot(listOf(peer())), snapshot(listOf(peer()), listOf(message("1", emergency = true, body = "Meet at gate"))))
        assertEquals("Nearby broadcast · Mira #ABAB", alerts.single().title)
        assertEquals("Meet at gate", alerts.single().text)
    }

    @Test fun `an unknown broadcast sender is never given a made-up name`() {
        val alerts = ActivityAlerts.plan(snapshot(), snapshot(messages = listOf(message("1", sender = strangerId, emergency = true))))
        assertEquals("Nearby broadcast · Unknown ghost #9F3C", alerts.single().title)
    }

    @Test fun `muted broadcasts do not alert`() {
        assertTrue(ActivityAlerts.plan(snapshot(muted = true), snapshot(messages = listOf(message("1", emergency = true)), muted = true)).isEmpty())
    }

    @Test fun `each alert names the screen where it is read`() {
        val request = ActivityAlerts.plan(snapshot(listOf(peer())), snapshot(listOf(peer(remote = true)))).single()
        val private = ActivityAlerts.plan(snapshot(listOf(peer())), snapshot(listOf(peer()), listOf(message("1")))).single()
        val public = ActivityAlerts.plan(snapshot(), snapshot(messages = listOf(message("2", emergency = true)))).single()
        assertEquals("messages", request.target)
        assertEquals("peer:$peerId", private.target)
        assertEquals("broadcast", public.target)
    }

    @Test fun `the limiter drops alerts over the cap and recovers after the window`() {
        var now = 0L
        val limiter = AlertLimiter(2, 1_000) { now }
        assertTrue(limiter.allow())
        assertTrue(limiter.allow())
        assertFalse(limiter.allow())
        now = 1_000
        assertTrue(limiter.allow())
    }
}
