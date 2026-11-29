package com.daemon.ghostnet.core.identity

import android.util.AtomicFile
import com.google.crypto.tink.Aead
import com.google.crypto.tink.PublicKeySign
import com.google.crypto.tink.HybridDecrypt
import com.google.crypto.tink.KeysetHandle
import com.google.crypto.tink.RegistryConfiguration
import com.google.crypto.tink.TinkProtoKeysetFormat
import com.google.crypto.tink.hybrid.HpkeParameters
import com.google.crypto.tink.hybrid.HpkePublicKey
import com.google.crypto.tink.hybrid.HybridConfig
import com.google.crypto.tink.integration.android.AndroidKeystore
import com.google.crypto.tink.signature.Ed25519Parameters
import com.google.crypto.tink.signature.Ed25519PublicKey
import com.google.crypto.tink.signature.SignatureConfig
import java.io.File
import java.io.IOException
import java.security.GeneralSecurityException

/**
 * Identity keys with Google Tink (TDR-0001 section 6):
 * - Ed25519 signing key set (raw signatures, NO_PREFIX).
 * - HPKE key set: DHKEM(X25519, HKDF-SHA256), HKDF-SHA256, AES-256-GCM.
 *
 * Both key sets are serialized with Tink's encrypted keyset format, wrapped by an AES-256-GCM key
 * that lives in Android Keystore, and written to no-backup storage. Private material never leaves
 * this class.
 */
public class TinkIdentityKeyProvider(baseDir: File) : IdentityKeyProvider {
    private val dir = File(baseDir, "ghostnet/identity")
    private val signingFile = AtomicFile(File(dir, "signing.keyset"))
    private val agreementFile = AtomicFile(File(dir, "agreement.keyset"))

    init {
        SignatureConfig.register()
        HybridConfig.register()
    }

    override fun generate(): PublicKeyMaterial {
        delete()
        try {
            if (!dir.exists() && !dir.mkdirs()) throw KeystoreFailureException("DIR_CREATE_FAILED")
            AndroidKeystore.generateNewAes256GcmKey(WRAPPING_KEY_ALIAS)
            val wrap = AndroidKeystore.getAead(WRAPPING_KEY_ALIAS)
            val signing = KeysetHandle.generateNew(Ed25519Parameters.create(Ed25519Parameters.Variant.NO_PREFIX), CONFIG)
            val agreement = KeysetHandle.generateNew(HPKE_PARAMETERS, CONFIG)
            write(signingFile, TinkProtoKeysetFormat.serializeEncryptedKeyset(signing, wrap, SIGNING_AD, CONFIG))
            write(agreementFile, TinkProtoKeysetFormat.serializeEncryptedKeyset(agreement, wrap, AGREEMENT_AD, CONFIG))
            return publicMaterial(signing, agreement)
        } catch (e: GeneralSecurityException) {
            throw KeystoreFailureException("GENERATE_FAILED")
        } catch (e: IOException) {
            throw KeystoreFailureException("WRITE_FAILED")
        }
    }

    override fun load(): PublicKeyMaterial {
        if (!signingFile.baseFile.exists() || !agreementFile.baseFile.exists()) {
            throw KeyUnavailableException("KEYSET_MISSING")
        }
        val wrap: Aead = try {
            if (!AndroidKeystore.hasKey(WRAPPING_KEY_ALIAS)) throw KeyUnavailableException("WRAPPING_KEY_MISSING")
            AndroidKeystore.getAead(WRAPPING_KEY_ALIAS)
        } catch (e: GeneralSecurityException) {
            throw KeyUnavailableException("WRAPPING_KEY_UNUSABLE")
        }
        return try {
            val signing = TinkProtoKeysetFormat.parseEncryptedKeyset(signingFile.readFully(), wrap, SIGNING_AD, CONFIG)
            val agreement = TinkProtoKeysetFormat.parseEncryptedKeyset(agreementFile.readFully(), wrap, AGREEMENT_AD, CONFIG)
            publicMaterial(signing, agreement)
        } catch (e: GeneralSecurityException) {
            throw KeyUnavailableException("UNWRAP_FAILED")
        } catch (e: IOException) {
            throw KeyUnavailableException("READ_FAILED")
        } catch (e: ClassCastException) {
            throw KeyUnavailableException("UNEXPECTED_KEY_TYPE")
        }
    }

    override fun hasMaterial(): Boolean =
        signingFile.baseFile.exists() || agreementFile.baseFile.exists() || wrappingKeyExists()

    /** Key operations stay here; handles and private bytes are never exported. */
    public fun sign(data: ByteArray): ByteArray = handle(signingFile, SIGNING_AD).getPrimitive(CONFIG, PublicKeySign::class.java).sign(data)
    public fun decrypt(data: ByteArray, context: ByteArray): ByteArray = handle(agreementFile, AGREEMENT_AD).getPrimitive(CONFIG, HybridDecrypt::class.java).decrypt(data, context)
    public fun sealLocal(data: ByteArray, context: ByteArray): ByteArray = AndroidKeystore.getAead(WRAPPING_KEY_ALIAS).encrypt(data, LOCAL_AD + context)
    public fun openLocal(data: ByteArray, context: ByteArray): ByteArray = AndroidKeystore.getAead(WRAPPING_KEY_ALIAS).decrypt(data, LOCAL_AD + context)
    private fun handle(file: AtomicFile, ad: ByteArray): KeysetHandle =
        TinkProtoKeysetFormat.parseEncryptedKeyset(file.readFully(), AndroidKeystore.getAead(WRAPPING_KEY_ALIAS), ad, CONFIG)

    override fun delete() {
        signingFile.delete()
        agreementFile.delete()
        try {
            if (AndroidKeystore.hasKey(WRAPPING_KEY_ALIAS)) AndroidKeystore.deleteKey(WRAPPING_KEY_ALIAS)
        } catch (e: GeneralSecurityException) {
            // Leaving an unusable wrapping key behind is harmless: generate() replaces it.
        }
    }

    private fun wrappingKeyExists(): Boolean =
        try {
            AndroidKeystore.hasKey(WRAPPING_KEY_ALIAS)
        } catch (e: GeneralSecurityException) {
            false
        }

    private fun publicMaterial(signing: KeysetHandle, agreement: KeysetHandle): PublicKeyMaterial {
        val signingPublic = signing.publicKeysetHandle.primary.key as Ed25519PublicKey
        val agreementPublic = agreement.publicKeysetHandle.primary.key as HpkePublicKey
        return PublicKeyMaterial(
            signingPublicKey = signingPublic.publicKeyBytes.toByteArray(),
            agreementPublicKey = agreementPublic.publicKeyBytes.toByteArray(),
        )
    }

    private fun write(file: AtomicFile, bytes: ByteArray) {
        val out = file.startWrite()
        try {
            out.write(bytes)
            file.finishWrite(out)
        } catch (e: IOException) {
            file.failWrite(out)
            throw e
        }
    }

    public companion object {
        public const val WRAPPING_KEY_ALIAS: String = "ghostnet_identity_wrap_v1"
        private val CONFIG = RegistryConfiguration.get()
        private val SIGNING_AD = "ghostnet.identity.signing.v1".toByteArray()
        private val AGREEMENT_AD = "ghostnet.identity.agreement.v1".toByteArray()
        private val LOCAL_AD = "ghostnet.local.message.v1".toByteArray()

        public val HPKE_PARAMETERS: HpkeParameters = HpkeParameters.builder()
            .setVariant(HpkeParameters.Variant.NO_PREFIX)
            .setKemId(HpkeParameters.KemId.DHKEM_X25519_HKDF_SHA256)
            .setKdfId(HpkeParameters.KdfId.HKDF_SHA256)
            .setAeadId(HpkeParameters.AeadId.AES_256_GCM)
            .build()
    }
}
