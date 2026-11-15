package com.daemon.ghostnet.core.storage

import android.database.SQLException
import com.daemon.ghostnet.core.identity.DeviceProfileRecord
import com.daemon.ghostnet.core.identity.DeviceProfileStore
import com.daemon.ghostnet.core.identity.StorageException

/** Room-backed [DeviceProfileStore]. Converts SQLite failures into [StorageException]. */
public class RoomDeviceProfileStore(private val dao: DeviceProfileDao) : DeviceProfileStore {

    override suspend fun get(): DeviceProfileRecord? = guarded("READ_FAILED") {
        dao.get()?.let {
            DeviceProfileRecord(
                deviceId = it.deviceId,
                displayName = it.displayName,
                publicIdentity = it.publicIdentity,
                identityVersion = it.identityVersion,
                protocolVersion = it.protocolVersion,
                createdAtEpochMs = it.createdAtEpochMs,
            )
        }
    }

    override suspend fun insert(record: DeviceProfileRecord): Unit = guarded("INSERT_FAILED") {
        dao.insert(
            DeviceProfileEntity(
                id = DeviceProfileEntity.SINGLE_ROW_ID,
                deviceId = record.deviceId,
                displayName = record.displayName,
                publicIdentity = record.publicIdentity(),
                identityVersion = record.identityVersion,
                protocolVersion = record.protocolVersion,
                createdAtEpochMs = record.createdAtEpochMs,
            ),
        )
    }

    override suspend fun updateDisplayName(displayName: String): Unit = guarded("UPDATE_FAILED") {
        if (dao.updateDisplayName(displayName) != 1) throw StorageException("NO_ROW")
    }

    override suspend fun delete(): Unit = guarded("DELETE_FAILED") {
        dao.deleteAll()
    }

    private inline fun <T> guarded(reason: String, block: () -> T): T =
        try {
            block()
        } catch (e: SQLException) {
            throw StorageException(reason, e)
        } catch (e: IllegalStateException) {
            // Room throws IllegalStateException for schema/open problems.
            throw StorageException(reason, e)
        }
}
