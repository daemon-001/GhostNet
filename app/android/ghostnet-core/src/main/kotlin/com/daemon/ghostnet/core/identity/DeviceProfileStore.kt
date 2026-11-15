package com.daemon.ghostnet.core.identity

/** Persistence for the single local device profile row. The row is the identity commit point. */
public interface DeviceProfileStore {
    @Throws(StorageException::class)
    public suspend fun get(): DeviceProfileRecord?

    @Throws(StorageException::class)
    public suspend fun insert(record: DeviceProfileRecord)

    @Throws(StorageException::class)
    public suspend fun updateDisplayName(displayName: String)

    @Throws(StorageException::class)
    public suspend fun delete()
}

public class DeviceProfileRecord(
    public val deviceId: String,
    public val displayName: String,
    publicIdentity: ByteArray,
    public val identityVersion: Int,
    public val protocolVersion: Int,
    public val createdAtEpochMs: Long,
) {
    private val identityBytes = publicIdentity.copyOf()

    public fun publicIdentity(): ByteArray = identityBytes.copyOf()

    public fun withDisplayName(name: String): DeviceProfileRecord =
        DeviceProfileRecord(deviceId, name, identityBytes, identityVersion, protocolVersion, createdAtEpochMs)
}

/** Storage read or write failed. Carries a stable reason code only. */
public class StorageException(public val reason: String, cause: Throwable? = null) : Exception(reason, cause)
