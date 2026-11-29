package com.daemon.ghostnet.core.mesh

import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class MeshServiceTest {
    @Test fun `a clock tick during construction cannot extend a packet beyond the maximum TTL`() = runTest {
        val net=SimNetwork(this,testScheduler);val a=net.node("A");val b=net.node("B")
        a.mesh=MeshService(a.dao,a.identity,a.crypto,this,{net.now++})
        net.connect(a,b);net.pair(a,b);a.mesh.sendText(b.id,"clock boundary");net.pump()
        assertEquals("DELIVERED",a.mesh.state.value.messages.single().state)
    }
    @Test fun `an identity change on a live link closes it without inheriting trust`() = runTest {
        val net=SimNetwork(this,testScheduler);val a=net.node("A");val b=net.node("B");val impostor=net.node("B")
        net.connect(a,b);net.pair(a,b)
        val changed=MeshPacket(MeshService.newId(),impostor.crypto.identity(),"",net.now,net.now+60_000,PacketKind.HELLO,PeerHello("B",ByteArray(32){1}).encoded()).signed(impostor.crypto)
        a.mesh.receive(net.links[a.id to b.id]!!,changed.encoded())
        assertEquals("IDENTITY_CHANGED",a.mesh.state.value.rejectionCode)
        assertFalse(a.mesh.state.value.peers.single().connected)
        assertNull(a.dao.peer(impostor.id))
    }
    @Test fun `diagnostics contain measured counters without identities or private content`() = runTest {
        val net=SimNetwork(this,testScheduler);val a=net.node("Private Alice");val b=net.node("Private Bob")
        val empty=a.mesh.diagnostics()
        assertTrue(empty.lastExchangeAt.isEmpty());assertTrue(empty.rejectionCounts.isEmpty());assertEquals(0,empty.pendingOwnMessages)
        net.connect(a,b);net.pair(a,b)
        a.mesh.sendText(b.id,"sensitive body fixture");val packet=a.dao.queueRows.values.single().packet;net.pump()
        val bad=packet.copyOf();bad[bad.lastIndex]=(bad.last().toInt() xor 1).toByte()
        b.mesh.receive(net.links[b.id to a.id]!!,bad)
        b.mesh.receive(net.links[b.id to a.id]!!,packet)
        val report=b.mesh.diagnostics()
        assertEquals(1,report.rejectionCounts["INVALID_SIGNATURE"])
        assertEquals(1,report.duplicates)
        assertEquals(net.now,report.lastExchangeAt["Fake (test only)"])
        assertFalse(report.toString().contains(a.id));assertFalse(report.toString().contains("Private Alice"));assertFalse(report.toString().contains("sensitive body fixture"))
    }
    @Test fun `HELLO exchanges the actual chosen Unicode name and later name changes`() = runTest {
        val net=SimNetwork(this,testScheduler); val a=net.node("Nitesh");val b=net.node("Asha 🌙")
        net.connect(a,b)
        assertEquals("Asha 🌙",a.mesh.state.value.peers.single().name)
        assertTrue(a.mesh.state.value.peers.single().connected)
        assertEquals("UNVERIFIED",a.mesh.state.value.peers.single().trust)
        b.identity.setDisplayName("Mira");b.mesh.announceName();net.pump()
        assertEquals("Mira",a.mesh.state.value.peers.single().name)
    }
    @Test fun `trust requires matching live codes and confirmation on both phones`() = runTest {
        val net=SimNetwork(this,testScheduler);val a=net.node("A");val b=net.node("B");net.connect(a,b)
        val error=try {a.mesh.confirm(b.id,"incorrect",true);null}catch(e:MeshFailure){e.code}
        assertEquals("COMPARISON_CHANGED",error)
        a.mesh.confirm(b.id,a.mesh.state.value.peers.single().comparisonCode,true);net.pump()
        assertEquals("UNVERIFIED",a.mesh.state.value.peers.single().trust)
        net.pair(a,b)
        assertEquals("TRUSTED",a.mesh.state.value.peers.single().trust)
        assertEquals("TRUSTED",b.mesh.state.value.peers.single().trust)
    }
    @Test fun `messages cannot be queued to an unverified peer`() = runTest {
        val net=SimNetwork(this,testScheduler);val a=net.node("A");val b=net.node("B");net.connect(a,b)
        assertEquals("PEER_NOT_TRUSTED",try{a.mesh.sendText(b.id,"private");null}catch(e:MeshFailure){e.code})
        assertTrue(a.dao.messageRows.isEmpty())
    }
    @Test fun `recipient alone decrypts and authenticated receipt alone marks delivered`() = runTest {
        val net=SimNetwork(this,testScheduler);val a=net.node("A");val b=net.node("B");net.connect(a,b);net.pair(a,b)
        a.mesh.sendText(b.id,"our private message 12345")
        assertEquals("QUEUED",a.mesh.state.value.messages.single().state)
        net.pump()
        assertEquals("our private message 12345",b.mesh.state.value.messages.single().body)
        assertEquals("DELIVERED",a.mesh.state.value.messages.single().state)
        assertFalse(String(a.dao.messageRows.values.single().body).contains("our private message"))
    }
    @Test fun `three nodes deliver through a relay that cannot decrypt the body`() = runTest {
        val net=SimNetwork(this,testScheduler);val a=net.node("A");val b=net.node("B");val c=net.node("C")
        net.connect(a,c);net.pair(a,c);net.disconnect(a,c)
        net.connect(a,b);net.pair(a,b);net.connect(b,c)
        a.mesh.sendText(c.id,"a secret carried through B");net.pump()
        assertEquals("DELIVERED",a.mesh.state.value.messages.single().state)
        assertEquals("a secret carried through B",c.mesh.state.value.messages.single().body)
        assertTrue(b.mesh.state.value.messages.isEmpty())
        assertTrue(b.dao.queueRows.values.none { String(it.packet).contains("a secret carried through B") })
    }
    @Test fun `offline queues recover after service restart and route healing`() = runTest {
        val net=SimNetwork(this,testScheduler);val a=net.node("A");val b=net.node("B");net.connect(a,b);net.pair(a,b);net.disconnect(a,b)
        a.mesh.sendText(b.id,"waiting for a route");net.pump();assertEquals("QUEUED",a.mesh.state.value.messages.single().state)
        net.restart(a);a.mesh.refresh();assertEquals("waiting for a route",a.mesh.state.value.messages.single().body)
        net.connect(a,b);net.pump();assertEquals("DELIVERED",a.mesh.state.value.messages.single().state)
    }
    @Test fun `a duplicate packet creates one visible message and resends its receipt`() = runTest {
        val net=SimNetwork(this,testScheduler);val a=net.node("A");val b=net.node("B");net.connect(a,b);net.pair(a,b)
        a.mesh.sendText(b.id,"one copy");val bytes=a.dao.queueRows.values.single().packet;net.pump()
        b.mesh.receive(net.links[b.id to a.id]!!,bytes);net.pump()
        assertEquals(1,b.mesh.state.value.messages.size)
        assertEquals("DELIVERED",a.mesh.state.value.messages.single().state)
    }
    @Test fun `tampered signatures never enter history`() = runTest {
        val net=SimNetwork(this,testScheduler);val a=net.node("A");val b=net.node("B");net.connect(a,b);net.pair(a,b)
        a.mesh.sendText(b.id,"untampered");val bytes=a.dao.queueRows.values.single().packet.copyOf();bytes[bytes.lastIndex]=(bytes.last().toInt() xor 1).toByte()
        b.mesh.receive(net.links[b.id to a.id]!!,bytes)
        assertTrue(b.mesh.state.value.messages.isEmpty());assertEquals("INVALID_SIGNATURE",b.mesh.state.value.rejectionCode)
    }
    @Test fun `expired queued messages are never described as delivered`() = runTest {
        val net=SimNetwork(this,testScheduler);val a=net.node("A");val b=net.node("B");net.connect(a,b);net.pair(a,b);net.disconnect(a,b)
        a.mesh.sendText(b.id,"expires offline");net.now+=86_400_001;a.mesh.tick()
        assertEquals("EXPIRED",a.mesh.state.value.messages.single().state);assertTrue(a.dao.queueRows.isEmpty())
    }
    @Test fun `pairing QR matches only the live peer and is single use`() = runTest {
        val net=SimNetwork(this,testScheduler);val a=net.node("A");val b=net.node("B");net.connect(a,b)
        val qr=b.mesh.pairingPayload(a.id)
        assertEquals(a.mesh.state.value.peers.single().comparisonCode,a.mesh.verifyPairingPayload(b.id,qr))
        assertEquals("PAIRING_QR_ALREADY_USED",try{a.mesh.verifyPairingPayload(b.id,qr);null}catch(e:MeshFailure){e.code})
        net.disconnect(a,b);net.connect(a,b)
        assertNotNull(try{a.mesh.verifyPairingPayload(b.id,qr);null}catch(e:MeshFailure){e.code})
    }
    @Test fun `public broadcasts are rate limited persistently and mute prevents display`() = runTest {
        val net=SimNetwork(this,testScheduler);val a=net.node("A");val b=net.node("B");net.connect(a,b)
        b.mesh.configure(true,true,false);a.mesh.broadcast("Public nearby report");net.pump()
        assertTrue(b.mesh.state.value.messages.isEmpty())
        assertEquals("BROADCAST_RATE_LIMITED",try{a.mesh.broadcast("again");null}catch(e:MeshFailure){e.code})
        net.restart(a);a.mesh.refresh()
        assertTrue(a.mesh.state.value.broadcastWaitSeconds>0)
    }
    @Test fun `trust can be removed offline and pending messages stop transmitting`() = runTest {
        val net=SimNetwork(this,testScheduler);val a=net.node("A");val b=net.node("B");net.connect(a,b);net.pair(a,b);net.disconnect(a,b)
        a.mesh.sendText(b.id,"withdraw this pending message");a.mesh.confirm(b.id,"",false)
        assertEquals("BLOCKED",a.mesh.state.value.peers.single().trust)
        assertEquals("FAILED",a.mesh.state.value.messages.single().state);assertTrue(a.dao.queueRows.isEmpty())
    }
    @Test fun `an authenticated but unpaired sender cannot inject private messages`() = runTest {
        val net=SimNetwork(this,testScheduler);val a=net.node("A");val b=net.node("B");net.connect(a,b)
        val id=MeshService.newId();val encrypted=PublicCrypto.encrypt(b.crypto.identity(),"unsolicited".toByteArray(),MeshService.messageContext(id,a.id,b.id))
        val packet=MeshPacket(id,a.crypto.identity(),b.id,net.now,net.now+60_000,PacketKind.DATA,encrypted).signed(a.crypto)
        b.mesh.receive(net.links[b.id to a.id]!!,packet.encoded())
        assertTrue(b.dao.messageRows.isEmpty());assertEquals("PEER_NOT_TRUSTED",b.mesh.state.value.rejectionCode)
    }
    @Test fun `a receipt signed by the wrong trusted peer cannot mark delivered`() = runTest {
        val net=SimNetwork(this,testScheduler);val a=net.node("A");val b=net.node("B");val c=net.node("C")
        net.connect(a,c);net.pair(a,c);net.disconnect(a,c);net.connect(a,b);net.pair(a,b)
        a.mesh.sendText(c.id,"only C can acknowledge this")
        val id=a.mesh.state.value.messages.single().id
        val forged=MeshPacket(MeshService.newId(),b.crypto.identity(),a.id,net.now,net.now+60_000,PacketKind.RECEIPT,id.toByteArray()).signed(b.crypto)
        a.mesh.receive(net.links[a.id to b.id]!!,forged.encoded())
        assertNotEquals("DELIVERED",a.mesh.state.value.messages.single().state);assertEquals("FORGED_RECEIPT",a.mesh.state.value.rejectionCode)
    }
    @Test fun `disabled relays do not store or forward other peoples messages`() = runTest {
        val net=SimNetwork(this,testScheduler);val a=net.node("A");val b=net.node("B");val c=net.node("C")
        net.connect(a,c);net.pair(a,c);net.disconnect(a,c);net.connect(a,b);net.pair(a,b);net.connect(b,c);b.mesh.configure(false,false,false)
        a.mesh.sendText(c.id,"relay disabled");net.pump()
        assertTrue(c.dao.messageRows.isEmpty());assertTrue(b.dao.queueRows.isEmpty());assertNotEquals("DELIVERED",a.mesh.state.value.messages.single().state)
    }
    @Test fun `one conversation cannot exceed one hundred pending messages`() = runTest {
        val net=SimNetwork(this,testScheduler);val a=net.node("A");val b=net.node("B");net.connect(a,b);net.pair(a,b);net.disconnect(a,b)
        repeat(100){a.mesh.sendText(b.id,"pending $it")}
        assertEquals("CONVERSATION_FULL",try{a.mesh.sendText(b.id,"over the limit");null}catch(e:MeshFailure){e.code})
        assertEquals(100,a.dao.queueRows.size)
    }
    @Test fun `history pagination preserves messages that share a timestamp`() = runTest {
        val net=SimNetwork(this,testScheduler);val a=net.node("A");val b=net.node("B")
        repeat(250){i->val id=i.toString(16).padStart(32,'0');a.dao.addMessage(MeshMessageRecord("${a.id}:$id",id,b.id,a.id,b.id,a.crypto.sealLocal("history $i".toByteArray(),id.toByteArray()),net.now,net.now+60_000,true,"DELIVERED"))}
        val first=a.mesh.history(b.id,"");val second=a.mesh.history(b.id,first.nextCursor);val third=a.mesh.history(b.id,second.nextCursor)
        assertEquals(100,first.messages.size);assertEquals(100,second.messages.size);assertEquals(50,third.messages.size);assertEquals("",third.nextCursor)
        assertEquals(250,(first.messages+second.messages+third.messages).map{it.id}.toSet().size)
    }
}
