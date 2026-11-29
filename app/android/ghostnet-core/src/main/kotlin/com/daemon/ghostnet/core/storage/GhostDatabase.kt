package com.daemon.ghostnet.core.storage

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.daemon.ghostnet.core.mesh.*

/**
 * Single source of truth for engine state. Schema v1 holds the device profile only.
 * Every later version needs a hand-written migration and a migration test (spec: message-persistence).
 */
@Database(entities = [DeviceProfileEntity::class, MeshPeerRecord::class, MeshMessageRecord::class, MeshQueueRecord::class, MeshSeenRecord::class, MeshSettingsRecord::class], version = 4, exportSchema = true)
public abstract class GhostDatabase : RoomDatabase() {
    public abstract fun deviceProfileDao(): DeviceProfileDao
    public abstract fun meshDao(): MeshDao

    public companion object {
        public const val FILE_NAME: String = "ghostnet.db"
        public val MIGRATION_3_4: Migration = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE mesh_settings ADD COLUMN enabledModes TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE mesh_settings ADD COLUMN enabledModesRevision INTEGER NOT NULL DEFAULT 0")
                db.execSQL("UPDATE mesh_settings SET relayUrl = ''")
                db.execSQL("UPDATE mesh_peer SET connectionMode = 'AUTO', connectionRevision = connectionRevision + 1 WHERE connectionMode = 'INTERNET'")
                db.execSQL("UPDATE mesh_peer SET remoteMode = 'AUTO' WHERE remoteMode = 'INTERNET'")
            }
        }
        public val MIGRATION_2_3: Migration = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE mesh_peer ADD COLUMN connectionMode TEXT NOT NULL DEFAULT 'AUTO'")
                db.execSQL("ALTER TABLE mesh_peer ADD COLUMN remoteMode TEXT NOT NULL DEFAULT 'AUTO'")
                db.execSQL("ALTER TABLE mesh_peer ADD COLUMN connectionRevision INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE mesh_peer ADD COLUMN remoteRevision INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE mesh_peer ADD COLUMN verifiedLocal INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE mesh_peer ADD COLUMN verifiedRemote INTEGER NOT NULL DEFAULT 0")
                db.execSQL("UPDATE mesh_peer SET verifiedLocal = 1, verifiedRemote = 1 WHERE trust = 'TRUSTED'")
                db.execSQL("ALTER TABLE mesh_message ADD COLUMN connectionMode TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE mesh_settings ADD COLUMN relayUrl TEXT NOT NULL DEFAULT ''")
            }
        }
        public val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS mesh_peer (id TEXT NOT NULL PRIMARY KEY, identity BLOB NOT NULL, displayName TEXT NOT NULL, trust TEXT NOT NULL, confirmedLocal INTEGER NOT NULL, confirmedRemote INTEGER NOT NULL)")
                db.execSQL("CREATE TABLE IF NOT EXISTS mesh_message (`key` TEXT NOT NULL PRIMARY KEY, id TEXT NOT NULL, conversation TEXT NOT NULL, sender TEXT NOT NULL, recipient TEXT NOT NULL, body BLOB NOT NULL, createdAt INTEGER NOT NULL, expiresAt INTEGER NOT NULL, outgoing INTEGER NOT NULL, state TEXT NOT NULL, emergency INTEGER NOT NULL)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_mesh_message_conversation ON mesh_message(conversation)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_mesh_message_createdAt ON mesh_message(createdAt)")
                db.execSQL("CREATE TABLE IF NOT EXISTS mesh_queue (`key` TEXT NOT NULL PRIMARY KEY, id TEXT NOT NULL, sender TEXT NOT NULL, recipient TEXT NOT NULL, packet BLOB NOT NULL, expiresAt INTEGER NOT NULL, originLinkPeer TEXT NOT NULL, attempts INTEGER NOT NULL, nextRetryAt INTEGER NOT NULL, own INTEGER NOT NULL, receiptFor TEXT NOT NULL)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_mesh_queue_expiresAt ON mesh_queue(expiresAt)")
                db.execSQL("CREATE TABLE IF NOT EXISTS mesh_seen (`key` TEXT NOT NULL PRIMARY KEY, expiresAt INTEGER NOT NULL)")
                db.execSQL("CREATE TABLE IF NOT EXISTS mesh_settings (id INTEGER NOT NULL PRIMARY KEY, relayEnabled INTEGER NOT NULL, emergencyMuted INTEGER NOT NULL, backgroundEnabled INTEGER NOT NULL, lastBroadcastAt INTEGER NOT NULL, broadcastWindow INTEGER NOT NULL, broadcastCount INTEGER NOT NULL)")
            }
        }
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
