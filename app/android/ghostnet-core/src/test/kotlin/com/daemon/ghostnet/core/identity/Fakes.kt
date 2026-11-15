package com.daemon.ghostnet.core.identity

import com.daemon.ghostnet.core.log.LogSink

/**
 * In-memory key provider. `secret` stands in for private key material so tests can prove it never
 * appears in snapshots or logs. Public keys are deterministic per generation counter.
 */
internal class FakeKeyProvider : IdentityKeyProvider {
    var stored: Pair<ByteArray, ByteArray>? = null
    var secret: ByteArray? = null
    var generations = 0
    var failGenerate = false
    var unavailableReason: String? = null

    override fun generate(): PublicKeyMaterial {
        if (failGenerate) throw KeystoreFailureException("TEST_FAILURE")
        generations++
        val signing = ByteArray(32) { (it + generations).toByte() }
        val agreement = ByteArray(32) { (100 + it + generations).toByte() }
        secret = ByteArray(32) { (200 + it + generations).toByte() }
        stored = signing to agreement
        return PublicKeyMaterial(signing, agreement)
    }

    override fun load(): PublicKeyMaterial {
        unavailableReason?.let { throw KeyUnavailableException(it) }
        val (signing, agreement) = stored ?: throw KeyUnavailableException("KEYSET_MISSING")
        return PublicKeyMaterial(signing, agreement)
    }

    override fun hasMaterial(): Boolean = stored != null

    override fun delete() {
        stored = null
        secret = null
    }
}

internal class FakeProfileStore : DeviceProfileStore {
    var record: DeviceProfileRecord? = null
    var failInsert = false
    var failRead = false

    override suspend fun get(): DeviceProfileRecord? {
        if (failRead) throw StorageException("TEST_READ_FAILURE")
        return record
    }

    override suspend fun insert(record: DeviceProfileRecord) {
        if (failInsert) throw StorageException("TEST_INSERT_FAILURE")
        check(this.record == null) { "row exists" }
        this.record = record
    }

    override suspend fun updateDisplayName(displayName: String) {
        val current = record ?: throw StorageException("NO_ROW")
        record = current.withDisplayName(displayName)
    }

    override suspend fun delete() {
        record = null
    }
}

internal class RecordingSink : LogSink {
    val lines = mutableListOf<String>()

    override fun write(priority: Int, tag: String, message: String) {
        lines += "$tag: $message"
    }
}
