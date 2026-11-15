package com.daemon.ghostnet.core.identity

import android.content.Context
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.daemon.ghostnet.core.log.GhostLog
import com.daemon.ghostnet.core.storage.GhostDatabase
import com.daemon.ghostnet.core.storage.RoomDeviceProfileStore
import com.google.crypto.tink.integration.android.AndroidKeystore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

/**
 * End-to-end identity persistence with a file-backed Room database and real Keystore/Tink.
 * "Restart" = closing the database and building new provider/store/repository instances, which is
 * what process death followed by relaunch does to in-memory state.
 */
@RunWith(AndroidJUnit4::class)
class IdentityPersistenceTest {
    private lateinit var context: Context
    private lateinit var baseDir: File
    private val dbName = "identity-test-${System.nanoTime()}.db"
    private val open = mutableListOf<GhostDatabase>()

    @Before
    fun setUp() {
        context = InstrumentationRegistry.getInstrumentation().targetContext
        baseDir = File(context.cacheDir, "identity-test-${System.nanoTime()}")
        TinkIdentityKeyProvider(baseDir).delete()
    }

    @After
    fun tearDown() {
        open.forEach { it.close() }
        context.deleteDatabase(dbName)
        TinkIdentityKeyProvider(baseDir).delete()
        baseDir.deleteRecursively()
    }

    private fun newRepository(): IdentityRepository {
        val db = Room.databaseBuilder(context, GhostDatabase::class.java, dbName).build().also { open += it }
        return IdentityRepository(
            keys = TinkIdentityKeyProvider(baseDir),
            store = RoomDeviceProfileStore(db.deviceProfileDao()),
            clock = System::currentTimeMillis,
            newDeviceId = { UUID.randomUUID().toString() },
            ioDispatcher = Dispatchers.IO,
            log = GhostLog { _, _, _ -> },
        )
    }

    private fun restart(): IdentityRepository {
        open.forEach { it.close() }
        open.clear()
        return newRepository()
    }

    // Acceptance 2: restart does not create a new identity.
    @Test
    fun identitySurvivesRestart() = runBlocking {
        val first = newRepository()
        first.load()
        val created = (first.create("Asha") as IdentityResult.Success).snapshot

        val reloaded = restart().load()
        assertEquals(IdentityState.READY, reloaded.state)
        assertEquals(created.publicIdHex, reloaded.publicIdHex)
        assertEquals(created.deviceId, reloaded.deviceId)
        assertEquals(created.fingerprint, reloaded.fingerprint)
        assertEquals("Asha", reloaded.displayName)
    }

    // Acceptance 3: lost Keystore key gives KEY_UNAVAILABLE and no silent replacement.
    @Test
    fun lostWrappingKey_isKeyUnavailable_afterRestart_andRowIsKept() = runBlocking {
        val first = newRepository()
        first.load()
        val created = (first.create("Asha") as IdentityResult.Success).snapshot
        AndroidKeystore.deleteKey(TinkIdentityKeyProvider.WRAPPING_KEY_ALIAS)

        val repo = restart()
        val snapshot = repo.load()
        assertEquals(IdentityState.KEY_UNAVAILABLE, snapshot.state)
        assertEquals(created.fingerprint, snapshot.fingerprint)
        assertEquals(IdentityResult.Failure(IdentityError.IDENTITY_EXISTS), repo.create("Other"))
        assertNotNull(open.last().deviceProfileDao().get())
    }

    @Test
    fun resetAfterKeyUnavailable_allowsNewIdentity() = runBlocking {
        val first = newRepository()
        first.load()
        first.create("Asha")
        AndroidKeystore.deleteKey(TinkIdentityKeyProvider.WRAPPING_KEY_ALIAS)
        val repo = restart()
        repo.load()
        repo.reset()
        assertEquals(IdentityState.READY, (repo.create("Asha") as IdentityResult.Success).snapshot.state)
        assertEquals(IdentityState.READY, restart().load().state)
    }

    // Acceptance 7: keys written but row never committed (process killed in between).
    @Test
    fun interruptedCreation_leavesNoPartialIdentity() = runBlocking {
        TinkIdentityKeyProvider(baseDir).generate() // keys exist, no row
        val snapshot = newRepository().load()
        assertEquals(IdentityState.UNINITIALIZED, snapshot.state)
        assertEquals(false, TinkIdentityKeyProvider(baseDir).hasMaterial())
    }
}
