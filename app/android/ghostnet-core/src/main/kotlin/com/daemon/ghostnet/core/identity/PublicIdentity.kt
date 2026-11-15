package com.daemon.ghostnet.core.identity

import java.security.MessageDigest

/**
 * Canonical public identity, `identity_version = 1`:
 * `version (1 byte) | ed25519 public key (32) | x25519 public key (32)` = 65 bytes.
 *
 * Public ID = SHA-256 of the 65 encoded bytes. Fingerprint = first 16 bytes of the Public ID as
 * 8 groups of 4 upper-case hex characters. Contains public material only.
 */
public class PublicIdentity private constructor(private val bytes: ByteArray) {

    public val version: Int get() = bytes[0].toInt() and 0xFF

    public fun encoded(): ByteArray = bytes.copyOf()

    public fun signingPublicKey(): ByteArray = bytes.copyOfRange(1, 1 + KEY_LENGTH)

    public fun agreementPublicKey(): ByteArray = bytes.copyOfRange(1 + KEY_LENGTH, ENCODED_LENGTH)

    public fun publicId(): ByteArray = MessageDigest.getInstance("SHA-256").digest(bytes)

    public fun publicIdHex(): String = publicId().toHex()

    public fun fingerprint(): String =
        publicId().copyOf(FINGERPRINT_BYTES).toHex().uppercase().chunked(4).joinToString(" ")

    override fun equals(other: Any?): Boolean = other is PublicIdentity && bytes.contentEquals(other.bytes)

    override fun hashCode(): Int = bytes.contentHashCode()

    override fun toString(): String = "PublicIdentity(v$version, ${fingerprint()})"

    public companion object {
        public const val VERSION_1: Int = 1
        public const val KEY_LENGTH: Int = 32
        public const val ENCODED_LENGTH: Int = 1 + KEY_LENGTH + KEY_LENGTH
        private const val FINGERPRINT_BYTES = 16

        public fun of(signingPublicKey: ByteArray, agreementPublicKey: ByteArray): PublicIdentity {
            require(signingPublicKey.size == KEY_LENGTH) { "signing key must be $KEY_LENGTH bytes" }
            require(agreementPublicKey.size == KEY_LENGTH) { "agreement key must be $KEY_LENGTH bytes" }
            return PublicIdentity(byteArrayOf(VERSION_1.toByte()) + signingPublicKey + agreementPublicKey)
        }

        /** Strict decode. Returns null for any length or version mismatch. */
        public fun decode(encoded: ByteArray): PublicIdentity? {
            if (encoded.size != ENCODED_LENGTH) return null
            if ((encoded[0].toInt() and 0xFF) != VERSION_1) return null
            return PublicIdentity(encoded.copyOf())
        }

        private fun ByteArray.toHex(): String {
            val out = StringBuilder(size * 2)
            for (b in this) {
                val v = b.toInt() and 0xFF
                out.append(HEX[v ushr 4]).append(HEX[v and 0x0F])
            }
            return out.toString()
        }

        private const val HEX = "0123456789abcdef"
    }
}
