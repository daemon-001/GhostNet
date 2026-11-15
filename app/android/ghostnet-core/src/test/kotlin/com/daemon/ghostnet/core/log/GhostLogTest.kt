package com.daemon.ghostnet.core.log

import org.junit.Assert.assertEquals
import org.junit.Test

class GhostLogTest {
    private val lines = mutableListOf<String>()
    private val log = GhostLog { _, tag, message -> lines += "$tag|$message" }

    @Test
    fun writesEventAndTypedFields() {
        log.info("identity.created", LogField.Code("version", "1"), LogField.Count("n", 3), LogField.Flag("ok", true))
        assertEquals(listOf("GhostNet|identity.created version=1 n=3 ok=true"), lines)
    }

    @Test
    fun redactsCodeValuesOutsideAllowedCharacterSet() {
        log.warn("x", LogField.Code("reason", "my secret text with spaces"))
        log.warn("x", LogField.Code("reason", "a+b/c=="))
        assertEquals(listOf("GhostNet|x reason=<redacted>", "GhostNet|x reason=<redacted>"), lines)
    }

    @Test
    fun redactsLongCodeValues() {
        log.warn("x", LogField.Code("reason", "A".repeat(65)))
        assertEquals("GhostNet|x reason=<redacted>", lines.single())
    }

    @Test
    fun redactsInvalidEventNamesAndKeys() {
        log.info("User said hello", LogField.Code("bad key", "OK"))
        assertEquals("GhostNet|<redacted> <redacted>=OK", lines.single())
    }
}
