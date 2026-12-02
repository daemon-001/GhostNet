package com.daemon.ghostnet.core.transport

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RadioEnablePolicyTest {
    @Test fun `a radio that is on is never requested`() {
        assertFalse(RadioEnablePolicy.due(on = true, now = 0, lastRequestAt = null, requests = 0))
    }

    @Test fun `an off radio is requested at once the first time`() {
        assertTrue(RadioEnablePolicy.due(on = false, now = 0, lastRequestAt = null, requests = 0))
    }

    @Test fun `a declined prompt is not repeated before the retry delay`() {
        assertFalse(RadioEnablePolicy.due(false, RadioEnablePolicy.RETRY_MS - 1, 0, 1))
        assertTrue(RadioEnablePolicy.due(false, RadioEnablePolicy.RETRY_MS, 0, 1))
    }

    @Test fun `after repeated declines the prompt waits for the quiet period`() {
        assertFalse(RadioEnablePolicy.due(false, RadioEnablePolicy.QUIET_MS - 1, 0, RadioEnablePolicy.BURST))
        assertTrue(RadioEnablePolicy.due(false, RadioEnablePolicy.QUIET_MS, 0, RadioEnablePolicy.BURST))
    }
}
