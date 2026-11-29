package com.daemon.ghostnet.core.identity

/**
 * Owns identity private keys. Implementations never return private material; callers only receive
 * public keys. MeshCrypto exposes signing and decryption operations without exporting key material.
 */
public interface IdentityKeyProvider {
    /** Creates fresh key material, discarding any orphaned material first. */
    @Throws(KeystoreFailureException::class)
    public fun generate(): PublicKeyMaterial

    /** Loads existing key material. Never creates new keys. */
    @Throws(KeyUnavailableException::class)
    public fun load(): PublicKeyMaterial

    /** True if any key material (wrapped key sets or the wrapping key) exists. */
    public fun hasMaterial(): Boolean

    /** Deletes all key material. Safe to call when nothing exists. */
    public fun delete()
}

public class PublicKeyMaterial(signingPublicKey: ByteArray, agreementPublicKey: ByteArray) {
    private val signing = signingPublicKey.copyOf()
    private val agreement = agreementPublicKey.copyOf()

    public fun signingPublicKey(): ByteArray = signing.copyOf()

    public fun agreementPublicKey(): ByteArray = agreement.copyOf()
}

/** Key material is missing or cannot be unwrapped. Carries a stable reason code only. */
public class KeyUnavailableException(public val reason: String) : Exception(reason)

/** Key generation or storage in the Keystore failed. Carries a stable reason code only. */
public class KeystoreFailureException(public val reason: String) : Exception(reason)
