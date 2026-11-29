package com.daemon.ghostnet.core.transport

import org.junit.Assert.assertEquals
import org.junit.Test
import java.net.InetAddress

class LanTransportTest {
    @Test fun `local addresses prefer IPv4, exclude public IPs, and share scope-independent IPv6 keys`() {
        val publicIp = InetAddress.getByName("93.184.216.34")
        val ipv6Scoped = InetAddress.getByName("fe80::1234%23")
        val ipv6Unscoped = InetAddress.getByName("fe80::1234")
        val ipv4 = InetAddress.getByName("192.168.1.42")

        assertEquals(LanTransport.addressKey(ipv6Scoped), LanTransport.addressKey(ipv6Unscoped))
        val ordered = LanTransport.prioritizeLocalAddresses(listOf(publicIp, ipv6Scoped, ipv6Unscoped, ipv4))
        assertEquals(listOf(ipv4, ipv6Scoped), ordered)
        val filtered = LanTransport.filterPeerAddresses(listOf(publicIp, ipv6Scoped, ipv4), setOf(LanTransport.addressKey(ipv4)))
        assertEquals(listOf(ipv6Scoped), filtered)
    }
}
