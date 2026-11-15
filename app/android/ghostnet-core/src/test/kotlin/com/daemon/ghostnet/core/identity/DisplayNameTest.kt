package com.daemon.ghostnet.core.identity

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** IDN-8: trimmed, 1..32 code points, no control/format/separator characters. */
class DisplayNameTest {
    @Test
    fun trimsSurroundingWhitespace() {
        assertEquals("Asha", DisplayName.normalize("  Asha \t"))
    }

    @Test
    fun rejectsEmptyAndBlank() {
        assertNull(DisplayName.normalize(""))
        assertNull(DisplayName.normalize("    "))
    }

    @Test
    fun acceptsExactly32CodePoints_rejects33() {
        assertEquals("a".repeat(32), DisplayName.normalize("a".repeat(32)))
        assertNull(DisplayName.normalize("a".repeat(33)))
    }

    @Test
    fun countsCodePointsNotUtf16Units() {
        val emoji = "\uD83D\uDE00" // one code point, two UTF-16 units
        assertEquals(emoji.repeat(32), DisplayName.normalize(emoji.repeat(32)))
        assertNull(DisplayName.normalize(emoji.repeat(33)))
    }

    @Test
    fun acceptsNonLatinScripts() {
        assertEquals("निधि", DisplayName.normalize("निधि"))
    }

    @Test
    fun rejectsControlCharacters() {
        assertNull(DisplayName.normalize("Ash\u0000a"))
        assertNull(DisplayName.normalize("Ash\na"))
        assertNull(DisplayName.normalize("Ash\u001Ba"))
    }

    @Test
    fun rejectsFormatAndSeparatorCharacters() {
        assertNull(DisplayName.normalize("Ash\u202Ea")) // right-to-left override
        assertNull(DisplayName.normalize("Ash\u200Ba")) // zero-width space
        assertNull(DisplayName.normalize("Ash\u2028a")) // line separator
    }

    @Test
    fun rejectsLoneSurrogate() {
        assertNull(DisplayName.normalize("Ash\uD800a"))
    }
}
