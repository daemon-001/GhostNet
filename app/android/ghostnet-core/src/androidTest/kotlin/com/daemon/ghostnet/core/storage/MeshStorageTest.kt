package com.daemon.ghostnet.core.storage

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.daemon.ghostnet.core.mesh.MeshMessageRecord
import com.daemon.ghostnet.core.mesh.MeshQueueRecord
import com.daemon.ghostnet.core.mesh.MeshSeenRecord
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class MeshStorageTest {
    @Test fun versionThreeUpgradeRetiresInternetWithoutLosingContactIdentity() = runBlocking {
        val name="mesh-v3-${UUID.randomUUID()}.db"
        val helper=FrameworkSQLiteOpenHelperFactory().create(SupportSQLiteOpenHelper.Configuration.builder(context).name(name).callback(object:SupportSQLiteOpenHelper.Callback(3){
            override fun onCreate(db:SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE device_profile (id INTEGER NOT NULL PRIMARY KEY, deviceId TEXT NOT NULL, displayName TEXT NOT NULL, publicIdentity BLOB NOT NULL, identityVersion INTEGER NOT NULL, protocolVersion INTEGER NOT NULL, createdAtEpochMs INTEGER NOT NULL)")
                GhostDatabase.MIGRATION_1_2.migrate(db);GhostDatabase.MIGRATION_2_3.migrate(db)
                db.execSQL("INSERT INTO mesh_peer (id,identity,displayName,trust,confirmedLocal,confirmedRemote,connectionMode,remoteMode,connectionRevision,verifiedLocal,verifiedRemote) VALUES ('friend',?,'Same person','TRUSTED',1,1,'INTERNET','INTERNET',7,1,1)",arrayOf<Any>(ByteArray(65){9}))
                db.execSQL("INSERT INTO mesh_settings VALUES (1,1,0,0,0,0,0,'wss://retired.invalid/mesh')")
            }
            override fun onUpgrade(db:SupportSQLiteDatabase,oldVersion:Int,newVersion:Int) = Unit
        }).build())
        helper.writableDatabase;helper.close()
        val db=Room.databaseBuilder(context,GhostDatabase::class.java,name).addMigrations(GhostDatabase.MIGRATION_3_4).build()
        try {
            val peer=requireNotNull(db.meshDao().peer("friend"))
            assertArrayEquals(ByteArray(65){9},peer.identity)
            assertEquals("TRUSTED",peer.trust);assertTrue(peer.verifiedLocal && peer.verifiedRemote)
            assertEquals("AUTO",peer.connectionMode);assertEquals("AUTO",peer.remoteMode);assertEquals(8L,peer.connectionRevision)
            assertEquals("",db.meshDao().settings()?.relayUrl);assertEquals("",db.meshDao().settings()?.enabledModes)
        } finally { db.close();context.deleteDatabase(name) }
    }
    @Test fun versionTwoUpgradeKeepsVerifiedContactsMessagesAndPendingPackets() = runBlocking {
        val name="mesh-v2-${UUID.randomUUID()}.db"
        val helper=FrameworkSQLiteOpenHelperFactory().create(SupportSQLiteOpenHelper.Configuration.builder(context).name(name).callback(object:SupportSQLiteOpenHelper.Callback(2){
            override fun onCreate(db:SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE device_profile (id INTEGER NOT NULL PRIMARY KEY, deviceId TEXT NOT NULL, displayName TEXT NOT NULL, publicIdentity BLOB NOT NULL, identityVersion INTEGER NOT NULL, protocolVersion INTEGER NOT NULL, createdAtEpochMs INTEGER NOT NULL)")
                GhostDatabase.MIGRATION_1_2.migrate(db)
                db.execSQL("INSERT INTO mesh_peer VALUES ('peer',?, 'Existing friend','TRUSTED',1,1)",arrayOf<Any>(ByteArray(65){7}))
                db.execSQL("INSERT INTO mesh_message VALUES ('own:message','message','peer','own','peer',?,10,1000,1,'QUEUED',0)",arrayOf<Any>(byteArrayOf(7,8,9)))
                db.execSQL("INSERT INTO mesh_queue VALUES ('own:message','message','own','peer',?,1000,'',3,500,1,'')",arrayOf<Any>(byteArrayOf(4,5,6)))
            }
            override fun onUpgrade(db:SupportSQLiteDatabase,oldVersion:Int,newVersion:Int) = Unit
        }).build())
        helper.writableDatabase;helper.close()
        val db=Room.databaseBuilder(context,GhostDatabase::class.java,name).addMigrations(GhostDatabase.MIGRATION_2_3,GhostDatabase.MIGRATION_3_4).build()
        try {
            val peer=db.meshDao().peer("peer")
            assertEquals("TRUSTED",peer?.trust);assertTrue(peer?.verifiedLocal == true);assertTrue(peer?.verifiedRemote == true)
            assertEquals("AUTO",peer?.connectionMode)
            assertArrayEquals(byteArrayOf(7,8,9),db.meshDao().messages().single().body)
            assertEquals("QUEUED",db.meshDao().messages().single().state)
            assertArrayEquals(byteArrayOf(4,5,6),db.meshDao().queue().single().packet)
            assertEquals(3,db.meshDao().queue().single().attempts);assertEquals(500L,db.meshDao().queue().single().nextRetryAt)
        } finally { db.close();context.deleteDatabase(name) }
    }
    private val context: Context get() = InstrumentationRegistry.getInstrumentation().targetContext
    @Test fun migrationPreservesTheExistingProfile() = runBlocking {
        val name = "mesh-migration-${UUID.randomUUID()}.db"
        val bytes = ByteArray(65) { it.toByte() }
        context.openOrCreateDatabase(name, Context.MODE_PRIVATE, null).use { db ->
            db.execSQL("CREATE TABLE device_profile (id INTEGER NOT NULL PRIMARY KEY, deviceId TEXT NOT NULL, displayName TEXT NOT NULL, publicIdentity BLOB NOT NULL, identityVersion INTEGER NOT NULL, protocolVersion INTEGER NOT NULL, createdAtEpochMs INTEGER NOT NULL)")
            db.execSQL("INSERT INTO device_profile VALUES (1, 'fixture-device', 'Mira', ?, 1, 1, 1800000000000)", arrayOf<Any>(bytes))
            db.version = 1
        }
        val db = Room.databaseBuilder(context,GhostDatabase::class.java,name).addMigrations(GhostDatabase.MIGRATION_1_2,GhostDatabase.MIGRATION_2_3,GhostDatabase.MIGRATION_3_4).build()
        try {
                val original = db.deviceProfileDao().get()
                assertNotNull(original); assertEquals("Mira",original?.displayName); assertArrayEquals(bytes,original?.publicIdentity)
                assertTrue(db.meshDao().messages().isEmpty()); assertTrue(db.meshDao().queue().isEmpty())
        } finally { db.close(); context.deleteDatabase(name) }
    }
    @Test fun receiveIsIdempotentAndDeliveredCannotBeDowngraded() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context,GhostDatabase::class.java).build()
        try {
            val dao=db.meshDao()
            val message=MeshMessageRecord("sender:message","message","peer","sender","recipient",byteArrayOf(1,2,3),10,100,false,"RECEIVED")
            val queued=MeshQueueRecord("sender:message","message","sender","recipient",byteArrayOf(4,5),100)
            assertTrue(dao.receive(MeshSeenRecord(message.key,100),message,queued))
            assertFalse(dao.receive(MeshSeenRecord(message.key,100),message,queued))
            assertEquals(1,dao.messages().size);assertEquals(1,dao.queue().size)
            val outgoing=message.copy(key="own:outgoing",id="outgoing",outgoing=true,state="QUEUED")
            dao.addMessage(outgoing);dao.messageState("outgoing","RECEIVED");assertEquals("QUEUED",dao.outgoing("outgoing")?.state)
            dao.messageState("outgoing","DELIVERED");dao.messageState("outgoing","QUEUED");dao.messageState("outgoing","FAILED")
            assertEquals("DELIVERED",dao.outgoing("outgoing")?.state)
            dao.maintain(101);assertTrue(dao.queue().isEmpty());assertEquals(0,dao.seenCount())
        } finally { db.close() }
    }
    @Test fun paginationHasNoGapsForEqualTimestamps() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context,GhostDatabase::class.java).build()
        try {
            val dao=db.meshDao()
            repeat(205){i-> val id=i.toString().padStart(4,'0');dao.addMessage(MeshMessageRecord("sender:$id",id,"peer","sender","recipient",byteArrayOf(1),10,100,false,"RECEIVED")) }
            val first=dao.history("peer",Long.MAX_VALUE,"~");val second=dao.history("peer",first.last().createdAt,first.last().key);val third=dao.history("peer",second.last().createdAt,second.last().key)
            assertEquals(205,(first+second+third).map{it.key}.toSet().size);assertEquals(5,third.size)
        } finally { db.close() }
    }
}
