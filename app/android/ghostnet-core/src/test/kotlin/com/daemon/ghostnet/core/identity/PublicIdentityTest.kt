package com.daemon.ghostnet.core.identity

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PublicIdentityTest {
    private val signing = ByteArray(32) { 0x11 }
    private val agreement = ByteArray(32) { 0x22 }

    @Test
    fun encodesCanonicalVersion1Layout() {
        val encoded = PublicIdentity.of(signing, agreement).encoded()
        assertEquals(65, encoded.size)
        assertEquals(1, encoded[0].toInt())
        assertArrayEquals(signing, encoded.copyOfRange(1, 33))
        assertArrayEquals(agreement, encoded.copyOfRange(33, 65))
    }

    /** Vector computed independently with .NET SHA256 over 0x01 || 32x0x11 || 32x0x22. */
    @Test
    fun publicIdAndFingerprintMatchIndependentVector() {
        val identity = PublicIdentity.of(signing, agreement)
        assertEquals("1d8f52d3ec81ac02cd97cb3281523be47af850c0f0295af866f04bc245f46bbf", identity.publicIdHex())
        assertEquals("1D8F 52D3 EC81 AC02 CD97 CB32 8152 3BE4", identity.fingerprint())
    }

    @Test
    fun decodeRoundTrips() {
        val identity = PublicIdentity.of(signing, agreement)
        assertEquals(identity, PublicIdentity.decode(identity.encoded()))
    }

    @Test
    fun decodeRejectsWrongLength() {
        val encoded = PublicIdentity.of(signing, agreement).encoded()
        assertNull(PublicIdentity.decode(encoded.copyOf(64)))
        assertNull(PublicIdentity.decode(encoded + 0))
        assertNull(PublicIdentity.decode(ByteArray(0)))
    }

    @Test
    fun decodeRejectsUnknownVersion() {
        val encoded = PublicIdentity.of(signing, agreement).encoded()
        encoded[0] = 2
        assertNull(PublicIdentity.decode(encoded))
        encoded[0] = 0
        assertNull(PublicIdentity.decode(encoded))
    }

    @Test
    fun differentKeysGiveDifferentPublicIds() {
        val other = PublicIdentity.of(ByteArray(32) { 0x12 }, agreement)
        assertNotEquals(PublicIdentity.of(signing, agreement).publicIdHex(), other.publicIdHex())
    }

    @Test
    fun encodedIsDefensiveCopy() {
        val identity = PublicIdentity.of(signing, agreement)
        identity.encoded()[1] = 0
        assertEquals(0x11, identity.encoded()[1].toInt())
    }

    @Test(expected = IllegalArgumentException::class)
    fun ofRejectsShortKey() {
        PublicIdentity.of(ByteArray(31), agreement)
    }
}
