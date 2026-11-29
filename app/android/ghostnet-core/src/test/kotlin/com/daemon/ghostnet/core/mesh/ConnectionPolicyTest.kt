package com.daemon.ghostnet.core.mesh

import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class ConnectionPolicyTest {
    @Test fun `cached receipts stay idle across route changes and reactivate only for duplicate data`() = runTest {
        val net=SimNetwork(this,testScheduler);val a=net.node("A");val b=net.node("B")
        net.connect(a,b);net.pair(a,b)
        a.mesh.sendText(b.id,"one receipt")
        val original=a.dao.queueRows.values.single().packet.copyOf()
        net.pump()
        val receipt=b.dao.queueRows.values.single { it.receiptFor.isNotEmpty() }
        assertEquals(receipt.expiresAt,receipt.nextRetryAt)
        assertEquals(0,b.mesh.state.value.queued)
        net.connect(a,b,ConnectionMode.LOCAL_WIFI);net.pump()
        assertEquals(receipt.expiresAt,b.dao.queueRows.values.single { it.receiptFor.isNotEmpty() }.nextRetryAt)
        b.mesh.receive(net.modeLinks[Triple(b.id,a.id,ConnectionMode.BLE)]!!,original);net.pump()
        assertEquals("DELIVERED",a.mesh.state.value.messages.single().state)
        assertEquals(receipt.expiresAt,b.dao.queueRows.values.single { it.receiptFor.isNotEmpty() }.nextRetryAt)
    }
    @Test fun `a stalled WiFi handshake cannot lock out a healthy Bluetooth conversation`() = runTest {
        val net=SimNetwork(this,testScheduler);val a=net.node("A");val b=net.node("B")
        a.mesh=MeshService(a.dao,a.identity,a.crypto,backgroundScope,{net.now})
        val gate=kotlinx.coroutines.CompletableDeferred<Unit>()
        val slow=object:MeshLink {
            override val id="stalled-wifi"
            override val mode=ConnectionMode.LOCAL_WIFI
            override val transport="Stalled test link"
            override suspend fun send(frame:ByteArray) { gate.await() }
            override fun close() { gate.complete(Unit) }
        }
        try {
            kotlinx.coroutines.withTimeout(1_000) { a.mesh.opened(slow) }
            net.connect(a,b);net.pair(a,b)
            a.mesh.sendText(b.id,"Bluetooth remains responsive");net.pump()
            assertEquals("DELIVERED",a.mesh.state.value.messages.single().state)
            assertEquals("BLE",a.mesh.state.value.messages.single().connectionMode)
        } finally { a.mesh.closed(slow.id);gate.complete(Unit);net.pump() }
    }
    @Test fun `signed shared enabled modes never pretend to be live peer paths`() = runTest {
        val net=SimNetwork(this,testScheduler);val a=net.node("A");val b=net.node("B")
        a.mesh.configureEnabledModes(setOf(ConnectionMode.BLE,ConnectionMode.LOCAL_WIFI))
        b.mesh.configureEnabledModes(setOf(ConnectionMode.BLE,ConnectionMode.LOCAL_WIFI,ConnectionMode.HOTSPOT))
        net.connect(a,b)
        val shared=a.mesh.state.value.peers.single().connections
        assertTrue(shared.first { it.mode == "BLE" }.online)
        assertTrue(shared.first { it.mode == "LOCAL_WIFI" }.possible)
        assertFalse(shared.first { it.mode == "LOCAL_WIFI" }.online)
        assertFalse(shared.first { it.mode == "HOTSPOT" }.possible)
        b.mesh.configureEnabledModes(setOf(ConnectionMode.BLE));net.pump()
        assertFalse(a.mesh.state.value.peers.single().connections.first { it.mode == "LOCAL_WIFI" }.possible)
    }
    @Test fun `enabled choices survive service recreation and Internet is never selected`() = runTest {
        val net=SimNetwork(this,testScheduler);val a=net.node("A")
        a.mesh.configureEnabledModes(setOf(ConnectionMode.BLE,ConnectionMode.LOCAL_WIFI))
        net.restart(a)
        assertEquals(setOf(ConnectionMode.BLE,ConnectionMode.LOCAL_WIFI),a.mesh.enabledConnectionModes())
        assertNull(ConnectionPolicy.select(setOf(ConnectionMode.INTERNET),ConnectionMode.AUTO,ConnectionMode.AUTO))
        assertFalse(ConnectionMode.INTERNET in ConnectionMode.localModes)
    }
    @Test fun `returning WiFi upgrades Auto and wakes a queued manual message without backoff delay`() = runTest {
        val net=SimNetwork(this,testScheduler);val a=net.node("A");val b=net.node("B")
        net.connect(a,b);net.pair(a,b);net.connect(a,b,ConnectionMode.LOCAL_WIFI)
        a.mesh.setConnectionMode(b.id,"LOCAL_WIFI");net.pump()
        net.disconnect(a,b,ConnectionMode.LOCAL_WIFI)
        a.mesh.sendText(b.id,"wait for return");net.pump()
        net.connect(a,b,ConnectionMode.LOCAL_WIFI);net.pump()
        assertEquals("DELIVERED",a.mesh.state.value.messages.single().state)
        a.mesh.setConnectionMode(b.id,"AUTO");net.pump()
        assertEquals("LOCAL_WIFI",a.mesh.state.value.peers.single().selectedMode)
    }
    @Test fun `a path to a third phone never becomes an online mode for this conversation`() = runTest {
        val net=SimNetwork(this,testScheduler);val a=net.node("A");val b=net.node("B");val c=net.node("C")
        net.connect(a,b);net.pair(a,b)
        net.connect(a,c,ConnectionMode.LOCAL_WIFI);net.connect(b,c,ConnectionMode.WIFI_DIRECT)
        val peer=a.mesh.state.value.peers.first { it.id == b.id }
        assertEquals("BLE",peer.selectedMode)
        assertFalse(peer.connections.first { it.mode == "LOCAL_WIFI" }.online)
        assertFalse(peer.connections.first { it.mode == "WIFI_DIRECT" }.online)
    }
    @Test fun `a half open path expires while signed live session probes keep a real peer online`() = runTest {
        val net=SimNetwork(this,testScheduler);val a=net.node("A");val b=net.node("B");net.connect(a,b)
        repeat(4) { net.now+=16_000;a.mesh.checkConnections();b.mesh.checkConnections();net.pump() }
        assertTrue(a.mesh.state.value.peers.single().connected)
        net.now+=46_000;a.mesh.checkConnections()
        assertFalse(a.mesh.state.value.peers.single().connected)
        assertTrue(a.mesh.state.value.peers.single().connections.none { it.online })
    }
    @Test fun `selector uses common live paths and respects either fixed preference`() {
        val both = setOf(ConnectionMode.BLE,ConnectionMode.LOCAL_WIFI,ConnectionMode.WIFI_DIRECT)
        assertEquals(ConnectionMode.LOCAL_WIFI,ConnectionPolicy.select(both,ConnectionMode.AUTO,ConnectionMode.AUTO))
        assertEquals(ConnectionMode.BLE,ConnectionPolicy.select(both,ConnectionMode.AUTO,ConnectionMode.BLE))
        assertNull(ConnectionPolicy.select(both,ConnectionMode.LOCAL_WIFI,ConnectionMode.BLE))
        assertNull(ConnectionPolicy.select(setOf(ConnectionMode.WIFI_DIRECT),ConnectionMode.BLE,ConnectionMode.AUTO))
    }
    @Test fun `different simultaneous paths survive and Auto selects WiFi then falls back`() = runTest {
        val net=SimNetwork(this,testScheduler);val a=net.node("A");val b=net.node("B")
        net.connect(a,b);net.pair(a,b);net.connect(a,b,ConnectionMode.LOCAL_WIFI)
        assertEquals(2,a.mesh.state.value.peers.single().connections.count { it.online })
        assertEquals("LOCAL_WIFI",a.mesh.state.value.peers.single().selectedMode)
        a.mesh.sendText(b.id,"fast path");net.pump()
        assertEquals("LOCAL_WIFI",a.mesh.state.value.messages.single().connectionMode)
        assertEquals("DELIVERED",a.mesh.state.value.messages.single().state)
        net.disconnect(a,b,ConnectionMode.LOCAL_WIFI)
        assertEquals("BLE",a.mesh.state.value.peers.single().selectedMode)
        a.mesh.sendText(b.id,"fallback");net.pump()
        assertEquals("BLE",a.mesh.state.value.messages.first { it.body == "fallback" }.connectionMode)
    }
    @Test fun `manual BLE is used on both sides even with WiFi and Direct available`() = runTest {
        val net=SimNetwork(this,testScheduler);val a=net.node("A");val b=net.node("B")
        net.connect(a,b);net.pair(a,b);net.connect(a,b,ConnectionMode.LOCAL_WIFI);net.connect(a,b,ConnectionMode.WIFI_DIRECT)
        a.mesh.setConnectionMode(b.id,"BLE");net.pump()
        assertEquals("BLE",b.mesh.state.value.peers.single().selectedMode)
        a.mesh.sendText(b.id,"only bluetooth");b.mesh.sendText(a.id,"reply by bluetooth");net.pump()
        assertTrue(a.mesh.state.value.messages.all { it.connectionMode == "BLE" })
        assertTrue(a.mesh.state.value.messages.filter { it.outgoing }.all { it.state == "DELIVERED" })
        net.disconnect(a,b,ConnectionMode.BLE)
        a.mesh.sendText(b.id,"wait for bluetooth");net.pump()
        assertEquals("QUEUED",a.mesh.state.value.messages.first { it.body == "wait for bluetooth" }.state)
        assertEquals("WAITING_FOR_MODE",a.mesh.state.value.peers.single().connectionState)
    }
    @Test fun `conflicting fixed choices wait until a user selects Auto`() = runTest {
        val net=SimNetwork(this,testScheduler);val a=net.node("A");val b=net.node("B")
        net.connect(a,b);net.pair(a,b);net.connect(a,b,ConnectionMode.LOCAL_WIFI)
        a.mesh.setConnectionMode(b.id,"BLE");net.pump();b.mesh.setConnectionMode(a.id,"LOCAL_WIFI");net.pump()
        assertEquals("PREFERENCE_CONFLICT",a.mesh.state.value.peers.single().connectionState)
        a.mesh.sendText(b.id,"waiting for agreement");net.pump()
        assertEquals("QUEUED",a.mesh.state.value.messages.single().state)
        a.mesh.setConnectionMode(b.id,"AUTO");net.pump();net.now+=5_000;a.mesh.tick();net.pump()
        assertEquals("DELIVERED",a.mesh.state.value.messages.single().state)
        assertEquals("LOCAL_WIFI",a.mesh.state.value.messages.single().connectionMode)
    }
    @Test fun `simple mutual consent makes a contact without claiming fingerprint verification`() = runTest {
        val net=SimNetwork(this,testScheduler);val a=net.node("A");val b=net.node("B");net.connect(a,b)
        a.mesh.connectContact(b.id,true);net.pump()
        assertEquals("UNVERIFIED",a.mesh.state.value.peers.single().trust)
        assertTrue(b.mesh.state.value.peers.single().confirmedRemote)
        b.mesh.connectContact(a.id,true);net.pump()
        assertEquals("TRUSTED",a.mesh.state.value.peers.single().trust)
        assertFalse(a.mesh.state.value.peers.single().identityVerified)
        net.pair(a,b)
        assertTrue(a.mesh.state.value.peers.single().identityVerified)
    }
}
