package com.daemon.ghostnet.core.peers

import org.junit.Assert.*
import org.junit.Test

class PeerTableTest {
    @Test fun `DSC-8 sightings only come from observations and are deduplicated`() {
        var now = 0L
        val table = PeerTable({ now })
        assertTrue(table.snapshot(true).isEmpty())
        table.observe("aabbccddeeff0011", -60)
        now = 1000
        table.observe("aabbccddeeff0011", -70)
        assertEquals(1, table.snapshot(true).size)
        assertEquals(-70, table.snapshot(true).single().rssi)
    }

    @Test fun `DSC-9 stale and stopped sightings are known rather than discovered`() {
        var now = 0L
        val table = PeerTable({ now })
        table.observe("aabbccddeeff0011", -60)
        assertEquals("DISCOVERED", table.snapshot(true).single().state)
        assertEquals("KNOWN", table.snapshot(false).single().state)
        now = 30_000
        assertEquals("KNOWN", table.snapshot(true).single().state)
        now = 120_000
        assertTrue(table.snapshot(true).isEmpty())
    }

    @Test fun `untrusted sightings cannot exceed capacity or accept invalid tokens`() {
        val table = PeerTable({ 0L }, capacity = 1)
        table.observe("not-a-token", -50)
        table.observe("aabbccddeeff0011", -200)
        assertTrue(table.snapshot(true).isEmpty())
        table.observe("aabbccddeeff0011", -50)
        table.observe("1122334455667788", -50)
        assertEquals(1, table.snapshot(true).size)
    }

    @Test fun `DSC-6 payload rejects malformed versions and lengths`() {
        assertNull(DiscoveryAdvertisement.decode(null))
        for (size in listOf(0, 1, 8, 10, 1024)) assertNull(DiscoveryAdvertisement.decode(ByteArray(size)))
        assertNull(DiscoveryAdvertisement.decode(ByteArray(9) { 2 }))
        val bytes = byteArrayOf(0, 1, 2, 3, -1, -2, 127, -128)
        assertEquals("00010203fffe7f80", DiscoveryAdvertisement.decode(DiscoveryAdvertisement.encode(bytes)))
        assertEquals(9, DiscoveryAdvertisement.encode(bytes).size)
    }
}
