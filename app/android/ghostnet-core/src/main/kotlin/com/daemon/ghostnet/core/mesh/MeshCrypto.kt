package com.daemon.ghostnet.core.mesh

import com.daemon.ghostnet.core.identity.PublicIdentity
import com.daemon.ghostnet.core.identity.TinkIdentityKeyProvider
import com.google.crypto.tink.HybridEncrypt
import com.google.crypto.tink.KeysetHandle
import com.google.crypto.tink.PublicKeyVerify
import com.google.crypto.tink.RegistryConfiguration
import com.google.crypto.tink.hybrid.HpkePublicKey
import com.google.crypto.tink.signature.Ed25519PublicKey
import com.google.crypto.tink.util.Bytes
import java.security.GeneralSecurityException

public interface MeshCrypto {
    public fun identity(): PublicIdentity
    public fun sign(data: ByteArray): ByteArray
    public fun decrypt(data: ByteArray, context: ByteArray): ByteArray
    public fun sealLocal(data: ByteArray, context: ByteArray): ByteArray
    public fun openLocal(data: ByteArray, context: ByteArray): ByteArray
}

public class StoredMeshCrypto(private val keys: TinkIdentityKeyProvider) : MeshCrypto {
    override fun identity(): PublicIdentity = keys.load().let { PublicIdentity.of(it.signingPublicKey(), it.agreementPublicKey()) }
    override fun sign(data: ByteArray): ByteArray = keys.sign(data)
    override fun decrypt(data: ByteArray, context: ByteArray): ByteArray = keys.decrypt(data, context)
    override fun sealLocal(data: ByteArray, context: ByteArray): ByteArray = keys.sealLocal(data, context)
    override fun openLocal(data: ByteArray, context: ByteArray): ByteArray = keys.openLocal(data, context)
}

public object PublicCrypto {
    private val config = RegistryConfiguration.get()
    public fun verify(identity: PublicIdentity, data: ByteArray, signature: ByteArray): Boolean = try {
        val key = Ed25519PublicKey.create(Bytes.copyFrom(identity.signingPublicKey()))
        KeysetHandle.newBuilder().addEntry(KeysetHandle.importKey(key).withFixedId(1).makePrimary()).build()
            .getPrimitive(config, PublicKeyVerify::class.java).verify(signature, data)
        true
    } catch (_: GeneralSecurityException) { false }
    public fun encrypt(identity: PublicIdentity, body: ByteArray, context: ByteArray): ByteArray {
        val key = HpkePublicKey.create(TinkIdentityKeyProvider.HPKE_PARAMETERS, Bytes.copyFrom(identity.agreementPublicKey()), null)
        return KeysetHandle.newBuilder().addEntry(KeysetHandle.importKey(key).withFixedId(1).makePrimary()).build()
            .getPrimitive(config, HybridEncrypt::class.java).encrypt(body, context)
    }
}
