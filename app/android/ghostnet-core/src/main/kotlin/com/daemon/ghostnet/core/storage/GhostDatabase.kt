package com.daemon.ghostnet.core.storage

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase

/**
 * Single source of truth for engine state. Schema v1 holds the device profile only.
 * Every later version needs a hand-written migration and a migration test (spec: message-persistence).
 */
@Database(entities = [DeviceProfileEntity::class], version = 1, exportSchema = true)
public abstract class GhostDatabase : RoomDatabase() {
    public abstract fun deviceProfileDao(): DeviceProfileDao

    public companion object {
        public const val FILE_NAME: String = "ghostnet.db"
    }
}

@Entity(tableName = "device_profile")
public class DeviceProfileEntity(
    /** Always [SINGLE_ROW_ID]: there is exactly one local profile. */
    @PrimaryKey public val id: Int,
    public val deviceId: String,
    public val displayName: String,
    public val publicIdentity: ByteArray,
    public val identityVersion: Int,
    public val protocolVersion: Int,
    public val createdAtEpochMs: Long,
) {
    public companion object {
        public const val SINGLE_ROW_ID: Int = 1
    }
}

@Dao
public interface DeviceProfileDao {
    @Query("SELECT * FROM device_profile WHERE id = 1")
    public suspend fun get(): DeviceProfileEntity?

    /** ABORT makes a second insert fail instead of silently replacing the identity. */
    @Insert(onConflict = OnConflictStrategy.ABORT)
    public suspend fun insert(entity: DeviceProfileEntity)

    @Query("UPDATE device_profile SET displayName = :displayName WHERE id = 1")
    public suspend fun updateDisplayName(displayName: String): Int

    @Query("DELETE FROM device_profile")
    public suspend fun deleteAll(): Int
}
