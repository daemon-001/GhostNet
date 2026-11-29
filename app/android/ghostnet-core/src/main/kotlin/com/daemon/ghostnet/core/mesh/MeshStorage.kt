package com.daemon.ghostnet.core.mesh

import androidx.room.Dao
import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert

@Entity(tableName = "mesh_peer")
public data class MeshPeerRecord(
    @PrimaryKey public val id: String,
    public val identity: ByteArray,
    public val displayName: String,
    public val trust: String = "UNVERIFIED",
    public val confirmedLocal: Boolean = false,
    public val confirmedRemote: Boolean = false,
    @ColumnInfo(defaultValue = "'AUTO'") public val connectionMode: String = "AUTO",
    @ColumnInfo(defaultValue = "'AUTO'") public val remoteMode: String = "AUTO",
    @ColumnInfo(defaultValue = "0") public val connectionRevision: Long = 0,
    @ColumnInfo(defaultValue = "0") public val remoteRevision: Long = 0,
    @ColumnInfo(defaultValue = "0") public val verifiedLocal: Boolean = false,
    @ColumnInfo(defaultValue = "0") public val verifiedRemote: Boolean = false,
)

@Entity(tableName = "mesh_message", indices = [Index("conversation"), Index("createdAt")])
public data class MeshMessageRecord(
    @PrimaryKey public val key: String,
    public val id: String,
    public val conversation: String,
    public val sender: String,
    public val recipient: String,
    public val body: ByteArray,
    public val createdAt: Long,
    public val expiresAt: Long,
    public val outgoing: Boolean,
    public val state: String,
    public val emergency: Boolean = false,
    @ColumnInfo(defaultValue = "''") public val connectionMode: String = "",
)

@Entity(tableName = "mesh_queue", indices = [Index("expiresAt")])
public data class MeshQueueRecord(
    @PrimaryKey public val key: String,
    public val id: String,
    public val sender: String,
    public val recipient: String,
    public val packet: ByteArray,
    public val expiresAt: Long,
    public val originLinkPeer: String = "",
    public val attempts: Int = 0,
    public val nextRetryAt: Long = 0,
    public val own: Boolean = false,
    public val receiptFor: String = "",
)

@Entity(tableName = "mesh_seen")
public data class MeshSeenRecord(@PrimaryKey public val key: String, public val expiresAt: Long)

@Entity(tableName = "mesh_settings")
public data class MeshSettingsRecord(
    @PrimaryKey public val id: Int = 1,
    public val relayEnabled: Boolean = true,
    public val emergencyMuted: Boolean = false,
    public val backgroundEnabled: Boolean = false,
    public val lastBroadcastAt: Long = 0,
    public val broadcastWindow: Long = 0,
    public val broadcastCount: Int = 0,
    @ColumnInfo(defaultValue = "''") public val relayUrl: String = "",
    @ColumnInfo(defaultValue = "''") public val enabledModes: String = "",
    @ColumnInfo(defaultValue = "0") public val enabledModesRevision: Long = 0,
)

/** Every receive commits its seen marker, encrypted history, and queue entry atomically. */
@Dao
public abstract class MeshDao {
    @Query("SELECT * FROM mesh_peer ORDER BY displayName") public abstract suspend fun peers(): List<MeshPeerRecord>
    @Query("SELECT * FROM mesh_peer WHERE id = :id") public abstract suspend fun peer(id: String): MeshPeerRecord?
    @Upsert public abstract suspend fun savePeer(peer: MeshPeerRecord)
    @Query("SELECT * FROM mesh_message ORDER BY createdAt DESC LIMIT 1000") public abstract suspend fun messages(): List<MeshMessageRecord>
    @Query("SELECT * FROM mesh_message WHERE conversation = :peer AND (createdAt < :before OR (createdAt = :before AND `key` < :beforeKey)) ORDER BY createdAt DESC, `key` DESC LIMIT 100") public abstract suspend fun history(peer: String, before: Long, beforeKey: String): List<MeshMessageRecord>
    @Query("SELECT * FROM mesh_message WHERE id = :id AND outgoing = 1") public abstract suspend fun outgoing(id: String): MeshMessageRecord?
    @Insert(onConflict = OnConflictStrategy.IGNORE) public abstract suspend fun addMessage(message: MeshMessageRecord): Long
    @Query("UPDATE mesh_message SET state = :state WHERE id = :id AND outgoing = 1 AND state != 'DELIVERED' AND (:state = 'DELIVERED' OR (:state = 'SENT_TO_PEER' AND state = 'QUEUED') OR (:state IN ('RELAYED','FAILED','EXPIRED') AND state IN ('QUEUED','SENT_TO_PEER','RELAYED')))") public abstract suspend fun messageState(id: String, state: String)
    @Query("SELECT COUNT(*) FROM mesh_message WHERE conversation = :peer AND outgoing = 1 AND state IN ('QUEUED','SENT_TO_PEER','RELAYED')") public abstract suspend fun pending(peer: String): Int
    @Query("UPDATE mesh_message SET connectionMode = :mode WHERE id = :id AND outgoing = 1") public abstract suspend fun messageMode(id: String, mode: String)
    @Query("SELECT * FROM mesh_queue") public abstract suspend fun queue(): List<MeshQueueRecord>
    @Insert(onConflict = OnConflictStrategy.IGNORE) public abstract suspend fun enqueue(record: MeshQueueRecord): Long
    @Upsert public abstract suspend fun saveQueue(record: MeshQueueRecord)
    @Query("DELETE FROM mesh_queue WHERE id = :id AND sender = :sender") public abstract suspend fun removeQueue(id: String, sender: String)
    @Query("SELECT * FROM mesh_queue WHERE receiptFor = :key LIMIT 1") public abstract suspend fun receipt(key: String): MeshQueueRecord?
    @Query("SELECT * FROM mesh_seen WHERE `key` = :key") public abstract suspend fun seen(key: String): MeshSeenRecord?
    @Query("SELECT COUNT(*) FROM mesh_seen") public abstract suspend fun seenCount(): Int
    @Insert(onConflict = OnConflictStrategy.IGNORE) public abstract suspend fun addSeen(record: MeshSeenRecord): Long
    @Query("SELECT * FROM mesh_settings WHERE id = 1") public abstract suspend fun settings(): MeshSettingsRecord?
    @Upsert public abstract suspend fun saveSettings(record: MeshSettingsRecord)
    @Query("DELETE FROM mesh_seen WHERE expiresAt <= :now") public abstract suspend fun purgeSeen(now: Long)
    @Query("DELETE FROM mesh_queue WHERE expiresAt <= :now") public abstract suspend fun purgeQueue(now: Long)
    @Query("UPDATE mesh_message SET state = 'EXPIRED' WHERE outgoing = 1 AND expiresAt <= :now AND state IN ('QUEUED','SENT_TO_PEER','RELAYED')") public abstract suspend fun expireMessages(now: Long)
    @Query("DELETE FROM mesh_message WHERE `key` NOT IN (SELECT `key` FROM mesh_message ORDER BY createdAt DESC LIMIT 1000) AND state NOT IN ('QUEUED','SENT_TO_PEER','RELAYED')") public abstract suspend fun trimHistory()
    @Query("DELETE FROM mesh_peer") public abstract suspend fun clearPeers()
    @Query("DELETE FROM mesh_message") public abstract suspend fun clearMessages()
    @Query("DELETE FROM mesh_queue") public abstract suspend fun clearQueue()
    @Query("DELETE FROM mesh_seen") public abstract suspend fun clearSeen()
    @Query("DELETE FROM mesh_settings") public abstract suspend fun clearSettings()

    @Transaction public open suspend fun receive(seen: MeshSeenRecord, message: MeshMessageRecord?, queued: MeshQueueRecord?): Boolean {
        if (addSeen(seen) == -1L) return false
        if (message != null) addMessage(message)
        if (queued != null) enqueue(queued)
        return true
    }
    @Transaction public open suspend fun send(message: MeshMessageRecord, queued: MeshQueueRecord) { addMessage(message); enqueue(queued); addSeen(MeshSeenRecord(queued.key,queued.expiresAt)) }
    @Transaction public open suspend fun reset() { clearQueue(); clearSeen(); clearMessages(); clearPeers(); clearSettings() }
    @Transaction public open suspend fun maintain(now: Long) { expireMessages(now); purgeQueue(now); purgeSeen(now); trimHistory() }
}
