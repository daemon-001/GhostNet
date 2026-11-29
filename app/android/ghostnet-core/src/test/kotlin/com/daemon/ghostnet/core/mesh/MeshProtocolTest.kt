package com.daemon.ghostnet.core.mesh

import org.junit.Assert.*
import org.junit.Test

class MeshProtocolTest {
    @Test fun `frames reassemble across minimum and extended MTUs`() {
        val bytes=ByteArray(4096){(it%251).toByte()}
        for(mtu in listOf(23,64,247,517)) {val receiver=FrameAssembler{0};var result:ByteArray?=null;for(chunk in FrameAssembler.chunks(bytes,42,mtu)) result=receiver.accept(chunk)?:result;assertArrayEquals(bytes,result)}
    }
    @Test fun `chunk gaps oversized input and expired reassembly are rejected`() {
        var clock=0L;val assembler=FrameAssembler{clock};val chunks=FrameAssembler.chunks(ByteArray(100),5,23)
        assembler.accept(chunks[0]);assertNotNull(try{assembler.accept(chunks[2]);null}catch(e:MeshFailure){e.code})
        assembler.accept(chunks[0]);clock=15_001;assertNotNull(try{assembler.accept(chunks[1]);null}catch(e:MeshFailure){e.code})
        assertNotNull(try{assembler.accept(ByteArray(5000));null}catch(e:MeshFailure){e.code})
    }
    @Test fun `wire rejects short oversized trailing and invalid UTF8 data`() {
        for(bytes in listOf(byteArrayOf(),ByteArray(4097),byteArrayOf(1)))assertNotNull(try{MeshPacket.decode(bytes,0);null}catch(e:MeshFailure){e.code})
        assertNotNull(try{Wire.decode(byteArrayOf(1,2)){readByte()};null}catch(e:MeshFailure){e.code})
        assertNotNull(try{Wire.utf8(byteArrayOf(0xc3.toByte(),0x28));null}catch(e:MeshFailure){e.code})
    }
    @Test fun `signed envelope binds recipient message ID and encrypted payload context`() {
        val a=TestCrypto();val b=TestCrypto();val now=1_800_000_000_000L;val id=MeshService.newId();val context=MeshService.messageContext(id,a.identity().publicIdHex(),b.identity().publicIdHex())
        val encrypted=PublicCrypto.encrypt(b.identity(),"private".toByteArray(),context)
        val packet=MeshPacket(id,a.identity(),b.identity().publicIdHex(),now,now+60_000,PacketKind.DATA,encrypted).signed(a)
        val parsed=MeshPacket.decode(packet.encoded(),now)
        assertTrue(PublicCrypto.verify(parsed.identity,parsed.authenticatedBytes(),parsed.signature))
        assertFalse(PublicCrypto.verify(parsed.identity,parsed.copy(recipient=a.identity().publicIdHex()).authenticatedBytes(),parsed.signature))
        assertEquals("private",String(b.decrypt(encrypted,context)))
        assertNotNull(try{b.decrypt(encrypted,"wrong context".toByteArray());null}catch(e:java.security.GeneralSecurityException){e})
    }
    @Test fun `negative timestamps cannot bypass the maximum TTL through overflow`() {
        val a=TestCrypto();val packet=MeshPacket(MeshService.newId(),a.identity(),a.identity().publicIdHex(),Long.MIN_VALUE,Long.MAX_VALUE,PacketKind.DATA,byteArrayOf(1)).signed(a)
        assertEquals("EXPIRED",try{MeshPacket.decode(packet.encoded(),1_800_000_000_000);null}catch(e:MeshFailure){e.code})
    }
    @Test fun `malformed packet fuzz inputs are bounded and rejected consistently`() {
        val random=java.util.Random(71)
        repeat(500){val bytes=ByteArray(random.nextInt(5000));random.nextBytes(bytes);assertNotNull(try{MeshPacket.decode(bytes,1_800_000_000_000);null}catch(e:MeshFailure){e.code})}
    }
    @Test fun `routing refuses reverse forwarding and respects backoff limits`() {
        assertFalse(RoutingPolicy.eligible("origin","origin",false));assertFalse(RoutingPolicy.eligible("next","origin",true));assertTrue(RoutingPolicy.eligible("next","origin",false))
        assertTrue(RoutingPolicy.retryDelay("a",0) in 2000..3023);assertTrue(RoutingPolicy.retryDelay("a",100) in 64000..65023)
    }
}
