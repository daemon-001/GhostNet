package com.daemon.ghostnet.core.storage

import android.database.sqlite.SQLiteConstraintException
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.daemon.ghostnet.core.identity.DeviceProfileRecord
import com.daemon.ghostnet.core.identity.StorageException
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DeviceProfileDaoTest {
    private lateinit var db: GhostDatabase
    private lateinit var store: RoomDeviceProfileStore

    private val record = DeviceProfileRecord("dev-1", "Asha", ByteArray(65) { 7 }, 1, 1, 42L)

    @Before
    fun setUp() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        db = Room.inMemoryDatabaseBuilder(context, GhostDatabase::class.java).build()
        store = RoomDeviceProfileStore(db.deviceProfileDao())
    }

    @After
    fun tearDown() = db.close()

    @Test
    fun insertThenGet_roundTripsAllFields() = runBlocking {
        store.insert(record)
        val loaded = checkNotNull(store.get())
        assertEquals("dev-1", loaded.deviceId)
        assertEquals("Asha", loaded.displayName)
        assertArrayEquals(record.publicIdentity(), loaded.publicIdentity())
        assertEquals(1, loaded.identityVersion)
        assertEquals(1, loaded.protocolVersion)
        assertEquals(42L, loaded.createdAtEpochMs)
    }

    @Test
    fun secondInsert_isRejected_notReplaced() = runBlocking {
        store.insert(record)
        try {
            db.deviceProfileDao().insert(
                DeviceProfileEntity(1, "dev-2", "Other", ByteArray(65), 1, 1, 0L),
            )
            fail("expected constraint failure")
        } catch (e: SQLiteConstraintException) {
            // expected
        }
        assertEquals("dev-1", store.get()?.deviceId)
    }

    @Test
    fun secondInsert_throughStore_isStorageException() = runBlocking {
        store.insert(record)
        try {
            store.insert(record)
            fail("expected StorageException")
        } catch (e: StorageException) {
            assertEquals("INSERT_FAILED", e.reason)
        }
    }

    @Test
    fun updateDisplayName_changesNameOnly() = runBlocking {
        store.insert(record)
        store.updateDisplayName("Asha B")
        val loaded = checkNotNull(store.get())
        assertEquals("Asha B", loaded.displayName)
        assertArrayEquals(record.publicIdentity(), loaded.publicIdentity())
    }

    @Test
    fun updateDisplayName_withoutRow_isStorageException() = runBlocking {
        try {
            store.updateDisplayName("x")
            fail("expected StorageException")
        } catch (e: StorageException) {
            assertEquals("NO_ROW", e.reason)
        }
    }

    @Test
    fun delete_removesRow() = runBlocking {
        store.insert(record)
        store.delete()
        assertNull(store.get())
    }
}
