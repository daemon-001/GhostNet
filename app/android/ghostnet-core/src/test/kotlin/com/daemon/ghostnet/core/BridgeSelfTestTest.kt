package com.daemon.ghostnet.core

import org.junit.Assert.assertEquals
import org.junit.Test

class BridgeSelfTestTest {
    @Test
    fun run_validNonce_returnsOkWithCoreVersion() {
        val outcome = BridgeSelfTest.run("abc123")
        assertEquals(BridgeSelfTest.Outcome.Ok("abc123", GhostNetCore.CORE_VERSION), outcome)
    }

    @Test
    fun run_emptyNonce_isRejected() {
        assertEquals(
            BridgeSelfTest.Outcome.Rejected(BridgeSelfTest.ERROR_INVALID_ARGUMENT),
            BridgeSelfTest.run(""),
        )
    }

    @Test
    fun run_nonceAtMaxLength_isAccepted() {
        val nonce = "a".repeat(BridgeSelfTest.MAX_NONCE_LENGTH)
        assertEquals(BridgeSelfTest.Outcome.Ok(nonce, GhostNetCore.CORE_VERSION), BridgeSelfTest.run(nonce))
    }

    @Test
    fun run_nonceOverMaxLength_isRejected() {
        val nonce = "a".repeat(BridgeSelfTest.MAX_NONCE_LENGTH + 1)
        assertEquals(
            BridgeSelfTest.Outcome.Rejected(BridgeSelfTest.ERROR_INVALID_ARGUMENT),
            BridgeSelfTest.run(nonce),
        )
    }
}
