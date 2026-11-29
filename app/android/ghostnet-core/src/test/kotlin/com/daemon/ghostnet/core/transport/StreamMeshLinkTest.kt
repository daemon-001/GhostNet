package com.daemon.ghostnet.core.transport

import com.daemon.ghostnet.core.mesh.ConnectionMode
import com.daemon.ghostnet.core.mesh.MeshLink
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test
import java.io.DataOutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket

class StreamMeshLinkTest {
    @Test fun `simultaneous full size frames finish only after whole frame ACK without deadlock`() = runBlocking {
        val scope=CoroutineScope(SupervisorJob()+Dispatchers.IO)
        val listener=ServerSocket(0,1,InetAddress.getLoopbackAddress())
        val leftSocket=Socket(InetAddress.getLoopbackAddress(),listener.localPort)
        val rightSocket=listener.accept()
        val receivedLeft=Channel<ByteArray>(2);val receivedRight=Channel<ByteArray>(2)
        val left=StreamMeshLink(ConnectionMode.LOCAL_WIFI,leftSocket.getInputStream(),leftSocket.getOutputStream(),{leftSocket.close()},scope,{_,frame->receivedLeft.trySend(frame)},{})
        val right=StreamMeshLink(ConnectionMode.LOCAL_WIFI,rightSocket.getInputStream(),rightSocket.getOutputStream(),{rightSocket.close()},scope,{_,frame->receivedRight.trySend(frame)},{})
        try {
            left.start();right.start()
            val a=ByteArray(4096){it.toByte()};val b=ByteArray(4096){(it*3).toByte()}
            withTimeout(5_000) { awaitAll(async {left.send(a)},async {right.send(b)}) }
            assertArrayEquals(a,withTimeout(2_000){receivedRight.receive()})
            assertArrayEquals(b,withTimeout(2_000){receivedLeft.receive()})
        } finally { left.close();right.close();listener.close();scope.cancel() }
    }
    @Test fun `oversized and truncated streams are closed without delivering a partial frame`() = runBlocking {
        for(oversized in listOf(true,false)) {
            val scope=CoroutineScope(SupervisorJob()+Dispatchers.IO)
            val listener=ServerSocket(0,1,InetAddress.getLoopbackAddress())
            val sender=Socket(InetAddress.getLoopbackAddress(),listener.localPort);val receiver=listener.accept()
            val closed=Channel<Unit>(1);val frames=Channel<ByteArray>(1)
            val link=StreamMeshLink(ConnectionMode.BLUETOOTH_CLASSIC,receiver.getInputStream(),receiver.getOutputStream(),{receiver.close()},scope,{_,frame->frames.trySend(frame)},{closed.trySend(Unit)})
            try {
                link.start()
                val output=DataOutputStream(sender.getOutputStream())
                output.writeInt(if(oversized)4097 else 100);output.writeInt(1)
                if(!oversized) output.write(byteArrayOf(1,2,3))
                output.flush();sender.shutdownOutput()
                withTimeout(3_000){closed.receive()}
                assertTrue(frames.tryReceive().isFailure)
            } finally { link.close();sender.close();listener.close();scope.cancel() }
        }
    }
}
