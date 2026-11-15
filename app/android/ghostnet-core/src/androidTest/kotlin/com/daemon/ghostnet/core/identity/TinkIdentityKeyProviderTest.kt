package com.daemon.ghostnet.core.identity

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.crypto.tink.integration.android.AndroidKeystore
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Real Android Keystore + Tink. This is the Milestone 1 crypto spike (TDR-0001 section 6, risk R-20). */
@RunWith(AndroidJUnit4::class)
class TinkIdentityKeyProviderTest {
    private lateinit var baseDir: File

    @Before
    fun setUp() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        baseDir = File(context.cacheDir, "tink-test-${System.nanoTime()}")
        TinkIdentityKeyProvider(baseDir).delete()
    }

    @After
    fun tearDown() {
        TinkIdentityKeyProvider(baseDir).delete()
        baseDir.deleteRecursively()
    }

    @Test
    fun generate_returns32ByteEd25519AndX25519PublicKeys() {
        val material = TinkIdentityKeyProvider(baseDir).generate()
        assertEquals(32, material.signingPublicKey().size)
        assertEquals(32, material.agreementPublicKey().size)
        assertFalse(material.signingPublicKey().contentEquals(material.agreementPublicKey()))
    }

    @Test
    fun newProviderInstance_loadsSamePublicKeys() {
        val generated = TinkIdentityKeyProvider(baseDir).generate()
        val loaded = TinkIdentityKeyProvider(baseDir).load()
        assertArrayEquals(generated.signingPublicKey(), loaded.signingPublicKey())
        assertArrayEquals(generated.agreementPublicKey(), loaded.agreementPublicKey())
    }

    @Test
    fun load_withoutKeysets_isKeyUnavailable_andCreatesNothing() {
        val provider = TinkIdentityKeyProvider(baseDir)
        expectUnavailable("KEYSET_MISSING") { provider.load() }
        assertFalse(provider.hasMaterial())
    }

    @Test
    fun load_afterWrappingKeyDeleted_isKeyUnavailable() {
        TinkIdentityKeyProvider(baseDir).generate()
        AndroidKeystore.deleteKey(TinkIdentityKeyProvider.WRAPPING_KEY_ALIAS)
        expectUnavailable("WRAPPING_KEY_MISSING") { TinkIdentityKeyProvider(baseDir).load() }
    }

    @Test
    fun load_afterWrappingKeyReplaced_isKeyUnavailable() {
        TinkIdentityKeyProvider(baseDir).generate()
        AndroidKeystore.deleteKey(TinkIdentityKeyProvider.WRAPPING_KEY_ALIAS)
        AndroidKeystore.generateNewAes256GcmKey(TinkIdentityKeyProvider.WRAPPING_KEY_ALIAS)
        expectUnavailable("UNWRAP_FAILED") { TinkIdentityKeyProvider(baseDir).load() }
    }

    @Test
    fun load_withKeysetFileDeleted_isKeyUnavailable() {
        TinkIdentityKeyProvider(baseDir).generate()
        assertTrue(File(baseDir, "ghostnet/identity/signing.keyset").delete())
        expectUnavailable("KEYSET_MISSING") { TinkIdentityKeyProvider(baseDir).load() }
    }

    @Test
    fun load_withCorruptedKeyset_isKeyUnavailable() {
        TinkIdentityKeyProvider(baseDir).generate()
        val file = File(baseDir, "ghostnet/identity/agreement.keyset")
        val bytes = file.readBytes()
        bytes[bytes.size - 1] = (bytes[bytes.size - 1].toInt() xor 0x01).toByte()
        file.writeBytes(bytes)
        expectUnavailable("UNWRAP_FAILED") { TinkIdentityKeyProvider(baseDir).load() }
    }

    /**
     * The private key set embeds the public key. If the file were plaintext, the public key bytes
     * would appear in it. Their absence shows the stored key set is encrypted.
     */
    @Test
    fun storedKeysets_doNotContainKeyBytesInPlaintext() {
        val material = TinkIdentityKeyProvider(baseDir).generate()
        val signingFile = File(baseDir, "ghostnet/identity/signing.keyset").readBytes()
        val agreementFile = File(baseDir, "ghostnet/identity/agreement.keyset").readBytes()
        assertFalse(contains(signingFile, material.signingPublicKey()))
        assertFalse(contains(agreementFile, material.agreementPublicKey()))
    }

    @Test
    fun delete_removesAllMaterial() {
        val provider = TinkIdentityKeyProvider(baseDir)
        provider.generate()
        assertTrue(provider.hasMaterial())
        provider.delete()
        assertFalse(provider.hasMaterial())
        assertFalse(AndroidKeystore.hasKey(TinkIdentityKeyProvider.WRAPPING_KEY_ALIAS))
    }

    @Test
    fun generate_replacesPreviousMaterial() {
        val provider = TinkIdentityKeyProvider(baseDir)
        val first = provider.generate()
        val second = provider.generate()
        assertFalse(first.signingPublicKey().contentEquals(second.signingPublicKey()))
        assertArrayEquals(second.signingPublicKey(), TinkIdentityKeyProvider(baseDir).load().signingPublicKey())
    }

    private fun expectUnavailable(reason: String, block: () -> Unit) {
        try {
            block()
            fail("expected KeyUnavailableException($reason)")
        } catch (e: KeyUnavailableException) {
            assertEquals(reason, e.reason)
        }
    }

    private fun contains(haystack: ByteArray, needle: ByteArray): Boolean {
        outer@ for (i in 0..haystack.size - needle.size) {
            for (j in needle.indices) if (haystack[i + j] != needle[j]) continue@outer
            return true
        }
        return false
    }
}
