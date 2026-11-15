package com.daemon.ghostnet.core.identity

import com.daemon.ghostnet.core.log.GhostLog
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class IdentityRepositoryTest {
    private val keys = FakeKeyProvider()
    private val store = FakeProfileStore()
    private val sink = RecordingSink()
    private var ids = 0

    private fun TestScope.repository() = IdentityRepository(
        keys = keys,
        store = store,
        clock = { 1_700_000_000_000L },
        newDeviceId = { "device-${++ids}" },
        ioDispatcher = StandardTestDispatcher(testScheduler),
        log = GhostLog(sink),
    )

    private fun IdentityResult.snapshot(): IdentitySnapshot = (this as IdentityResult.Success).snapshot

    @Test
    fun initialStateIsLoading() = runTest {
        assertEquals(IdentityState.LOADING, repository().state.value.state)
    }

    // IDN-1
    @Test
    fun freshInstall_isUninitialized_andGeneratesNoKeys() = runTest {
        val snapshot = repository().load()
        assertEquals(IdentityState.UNINITIALIZED, snapshot.state)
        assertEquals(0, keys.generations)
    }

    // IDN-2, IDN-10
    @Test
    fun create_producesReadyIdentityWithPublicFieldsOnly() = runTest {
        val repo = repository()
        repo.load()
        val snapshot = repo.create("  Asha ").snapshot()
        assertEquals(IdentityState.READY, snapshot.state)
        assertEquals("Asha", snapshot.displayName)
        assertEquals("device-1", snapshot.deviceId)
        assertEquals(1, snapshot.identityVersion)
        assertEquals(1_700_000_000_000L, snapshot.createdAtEpochMs)
        assertEquals(65, Base64.getDecoder().decode(snapshot.publicIdentityBase64).size)
        assertEquals(64, snapshot.publicIdHex?.length)
        assertNotNull(snapshot.fingerprint)
        assertEquals(snapshot, repo.state.value)
    }

    // IDN-4
    @Test
    fun restart_loadsSameIdentity_withoutRegenerating() = runTest {
        val created = repository().run { load(); create("Asha").snapshot() }
        val reloaded = repository().load()
        assertEquals(IdentityState.READY, reloaded.state)
        assertEquals(created.publicIdHex, reloaded.publicIdHex)
        assertEquals(created.deviceId, reloaded.deviceId)
        assertEquals(1, keys.generations)
    }

    // IDN-5
    @Test
    fun missingKeys_withExistingRow_isKeyUnavailable_andNotReplaced() = runTest {
        val created = repository().run { load(); create("Asha").snapshot() }
        keys.unavailableReason = "WRAPPING_KEY_MISSING"
        val reloaded = repository().load()
        assertEquals(IdentityState.KEY_UNAVAILABLE, reloaded.state)
        assertEquals(created.fingerprint, reloaded.fingerprint) // shows which identity was lost
        assertNull(reloaded.publicIdentityBase64)
        assertEquals(1, keys.generations)
        assertNotNull(store.record)
    }

    // IDN-5
    @Test
    fun keysThatDoNotMatchStoredIdentity_areKeyUnavailable() = runTest {
        repository().run { load(); create("Asha") }
        keys.stored = ByteArray(32) { 9 } to ByteArray(32) { 9 }
        assertEquals(IdentityState.KEY_UNAVAILABLE, repository().load().state)
    }

    // IDN-5: KEY_UNAVAILABLE blocks create; only an explicit reset allows a new identity.
    @Test
    fun keyUnavailable_createFailsWithIdentityExists() = runTest {
        repository().run { load(); create("Asha") }
        keys.unavailableReason = "UNWRAP_FAILED"
        val repo = repository()
        repo.load()
        assertEquals(IdentityResult.Failure(IdentityError.IDENTITY_EXISTS), repo.create("Other"))
        assertEquals(1, keys.generations)
    }

    // IDN-6
    @Test
    fun reset_removesRowAndKeys_thenAllowsNewIdentity() = runTest {
        val repo = repository()
        repo.load()
        val first = repo.create("Asha").snapshot()
        assertEquals(IdentityState.UNINITIALIZED, repo.reset().snapshot().state)
        assertNull(store.record)
        assertFalse(keys.hasMaterial())
        val second = repo.create("Asha").snapshot()
        assertTrue(first.publicIdHex != second.publicIdHex)
    }

    // IDN-7
    @Test
    fun secondCreate_failsWithIdentityExists_andChangesNothing() = runTest {
        val repo = repository()
        repo.load()
        val first = repo.create("Asha").snapshot()
        assertEquals(IdentityResult.Failure(IdentityError.IDENTITY_EXISTS), repo.create("Other"))
        assertEquals(first, repo.state.value)
        assertEquals(1, keys.generations)
    }

    // IDN-8
    @Test
    fun invalidDisplayName_isRejected_beforeAnyKeyGeneration() = runTest {
        val repo = repository()
        repo.load()
        assertEquals(IdentityResult.Failure(IdentityError.INVALID_DISPLAY_NAME), repo.create("   "))
        assertEquals(0, keys.generations)
    }

    // IDN-9
    @Test
    fun setDisplayName_keepsKeysAndIds() = runTest {
        val repo = repository()
        repo.load()
        val before = repo.create("Asha").snapshot()
        val after = repo.setDisplayName("Asha B").snapshot()
        assertEquals("Asha B", after.displayName)
        assertEquals(before.publicIdHex, after.publicIdHex)
        assertEquals(before.deviceId, after.deviceId)
        assertEquals("Asha B", repository().load().displayName)
    }

    @Test
    fun setDisplayName_withoutIdentity_failsWithNoIdentity() = runTest {
        val repo = repository()
        repo.load()
        assertEquals(IdentityResult.Failure(IdentityError.NO_IDENTITY), repo.setDisplayName("Asha"))
    }

    // IDN-13: keys written but process died before the row committed.
    @Test
    fun orphanedKeysWithoutRow_areDeletedOnLoad() = runTest {
        keys.generate()
        val snapshot = repository().load()
        assertEquals(IdentityState.UNINITIALIZED, snapshot.state)
        assertFalse(keys.hasMaterial())
    }

    // IDN-13: row insert fails, so new keys must not linger.
    @Test
    fun failedRowInsert_rollsBackKeys() = runTest {
        store.failInsert = true
        val repo = repository()
        repo.load()
        assertEquals(IdentityResult.Failure(IdentityError.STORAGE_FAILURE), repo.create("Asha"))
        assertFalse(keys.hasMaterial())
        assertEquals(IdentityState.UNINITIALIZED, repo.state.value.state)
    }

    @Test
    fun keystoreFailure_isReported_andLeavesNothingBehind() = runTest {
        keys.failGenerate = true
        val repo = repository()
        repo.load()
        assertEquals(IdentityResult.Failure(IdentityError.KEYSTORE_FAILURE), repo.create("Asha"))
        assertNull(store.record)
    }

    @Test
    fun storageReadFailure_isErrorState_andRetryable() = runTest {
        store.failRead = true
        val repo = repository()
        assertEquals(IdentityState.ERROR, repo.load().state)
        store.failRead = false
        assertEquals(IdentityState.UNINITIALIZED, repo.ensureLoaded().state)
    }

    // IDN-11: secret material never appears in snapshots or logs.
    @Test
    fun secretMaterial_neverAppearsInSnapshotOrLogs() = runTest {
        val repo = repository()
        repo.load()
        val snapshot = repo.create("Asha").snapshot()
        repo.load()
        val secret = checkNotNull(keys.secret)
        val forms = listOf(
            secret.joinToString("") { "%02x".format(it) },
            Base64.getEncoder().encodeToString(secret),
        )
        val outputs = sink.lines + snapshot.toString()
        for (output in outputs) for (form in forms) assertFalse(output.contains(form))
        assertTrue(sink.lines.any { it.contains("identity.created") })
    }
}
