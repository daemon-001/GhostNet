package com.daemon.ghostnet.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GhostNetCoreTest {
    @Test
    fun engineInfo_reportsCoreAndProtocolVersions() {
        val info = GhostNetCore.engineInfo()
        assertEquals(GhostNetCore.CORE_VERSION, info.coreVersion)
        assertEquals(GhostNetCore.PROTOCOL_VERSION, info.protocolVersion)
    }

    @Test
    fun protocolVersion_isPositive() {
        assertTrue(GhostNetCore.PROTOCOL_VERSION > 0)
    }
}
