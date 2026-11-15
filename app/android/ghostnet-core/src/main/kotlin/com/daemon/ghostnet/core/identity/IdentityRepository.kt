package com.daemon.ghostnet.core.identity

import com.daemon.ghostnet.core.GhostNetCore
import com.daemon.ghostnet.core.log.GhostLog
import com.daemon.ghostnet.core.log.LogField
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.Base64

/**
 * Device identity state machine (spec: .kiro/specs/device-identity).
 *
 * Commit point: the DeviceProfile row. Key material without a row is an interrupted creation and
 * is deleted on load. A row whose keys cannot be loaded is KEY_UNAVAILABLE and is never replaced
 * automatically.
 */
public class IdentityRepository(
    private val keys: IdentityKeyProvider,
    private val store: DeviceProfileStore,
    private val clock: () -> Long,
    private val newDeviceId: () -> String,
    private val ioDispatcher: CoroutineDispatcher,
    private val log: GhostLog,
) {
    private val mutex = Mutex()
    private val mutableState = MutableStateFlow(IdentitySnapshot.LOADING)

    public val state: StateFlow<IdentitySnapshot> = mutableState.asStateFlow()

    /** Loads persisted identity. Idempotent; safe to call repeatedly. */
    public suspend fun load(): IdentitySnapshot = mutex.withLock { withContext(ioDispatcher) { loadLocked() } }

    /** Loads only if nothing has been loaded yet. */
    public suspend fun ensureLoaded(): IdentitySnapshot {
        val current = mutableState.value
        return if (current.state == IdentityState.LOADING || current.state == IdentityState.ERROR) load() else current
    }

    public suspend fun create(displayName: String): IdentityResult = mutex.withLock {
        withContext(ioDispatcher) {
            val name = DisplayName.normalize(displayName)
                ?: return@withContext IdentityResult.Failure(IdentityError.INVALID_DISPLAY_NAME)
            val existing = try {
                store.get()
            } catch (e: StorageException) {
                return@withContext fail(IdentityError.STORAGE_FAILURE, e.reason)
            }
            if (existing != null) return@withContext IdentityResult.Failure(IdentityError.IDENTITY_EXISTS)

            val material = try {
                keys.generate()
            } catch (e: KeystoreFailureException) {
                keys.delete()
                return@withContext fail(IdentityError.KEYSTORE_FAILURE, e.reason)
            }
            val identity = PublicIdentity.of(material.signingPublicKey(), material.agreementPublicKey())
            val record = DeviceProfileRecord(
                deviceId = newDeviceId(),
                displayName = name,
                publicIdentity = identity.encoded(),
                identityVersion = identity.version,
                protocolVersion = GhostNetCore.PROTOCOL_VERSION,
                createdAtEpochMs = clock(),
            )
            try {
                store.insert(record)
            } catch (e: StorageException) {
                // No row was committed, so the new keys are orphans. Remove them now.
                keys.delete()
                return@withContext fail(IdentityError.STORAGE_FAILURE, e.reason)
            }
            log.info("identity.created", LogField.Code("version", identity.version.toString()))
            IdentityResult.Success(publish(IdentitySnapshot.ready(record, identity)))
        }
    }

    public suspend fun setDisplayName(displayName: String): IdentityResult = mutex.withLock {
        withContext(ioDispatcher) {
            val current = mutableState.value
            if (current.state != IdentityState.READY) {
                return@withContext IdentityResult.Failure(IdentityError.NO_IDENTITY)
            }
            val name = DisplayName.normalize(displayName)
                ?: return@withContext IdentityResult.Failure(IdentityError.INVALID_DISPLAY_NAME)
            try {
                store.updateDisplayName(name)
            } catch (e: StorageException) {
                return@withContext fail(IdentityError.STORAGE_FAILURE, e.reason)
            }
            IdentityResult.Success(publish(current.copy(displayName = name)))
        }
    }

    /** Deletes the identity. Paired peers (later milestones) must pair again afterwards. */
    public suspend fun reset(): IdentityResult = mutex.withLock {
        withContext(ioDispatcher) {
            try {
                // Row first: once it is gone the identity no longer exists, even if key deletion fails.
                store.delete()
            } catch (e: StorageException) {
                return@withContext fail(IdentityError.STORAGE_FAILURE, e.reason)
            }
            keys.delete()
            log.info("identity.reset")
            IdentityResult.Success(publish(IdentitySnapshot.UNINITIALIZED))
        }
    }

    private suspend fun loadLocked(): IdentitySnapshot {
        val record = try {
            store.get()
        } catch (e: StorageException) {
            log.warn("identity.load_failed", LogField.Code("reason", e.reason))
            return publish(IdentitySnapshot.error(IdentityError.STORAGE_FAILURE))
        }
        if (record == null) {
            if (keys.hasMaterial()) {
                keys.delete()
                log.info("identity.orphan_keys_removed")
            }
            return publish(IdentitySnapshot.UNINITIALIZED)
        }
        val stored = PublicIdentity.decode(record.publicIdentity())
        if (stored == null) {
            log.warn("identity.key_unavailable", LogField.Code("reason", "STORED_IDENTITY_INVALID"))
            return publish(IdentitySnapshot.keyUnavailable(record))
        }
        val material = try {
            keys.load()
        } catch (e: KeyUnavailableException) {
            log.warn("identity.key_unavailable", LogField.Code("reason", e.reason))
            return publish(IdentitySnapshot.keyUnavailable(record))
        }
        val loaded = PublicIdentity.of(material.signingPublicKey(), material.agreementPublicKey())
        if (loaded != stored) {
            log.warn("identity.key_unavailable", LogField.Code("reason", "PUBLIC_KEY_MISMATCH"))
            return publish(IdentitySnapshot.keyUnavailable(record))
        }
        return publish(IdentitySnapshot.ready(record, stored))
    }

    private fun publish(snapshot: IdentitySnapshot): IdentitySnapshot {
        mutableState.value = snapshot
        return snapshot
    }

    private fun fail(error: IdentityError, reason: String): IdentityResult.Failure {
        log.warn("identity.operation_failed", LogField.Code("error", error.name), LogField.Code("reason", reason))
        return IdentityResult.Failure(error)
    }
}

public enum class IdentityState { LOADING, UNINITIALIZED, READY, KEY_UNAVAILABLE, ERROR }

public enum class IdentityError {
    IDENTITY_EXISTS,
    NO_IDENTITY,
    INVALID_DISPLAY_NAME,
    KEYSTORE_FAILURE,
    STORAGE_FAILURE,
}

public sealed interface IdentityResult {
    public data class Success(val snapshot: IdentitySnapshot) : IdentityResult

    public data class Failure(val error: IdentityError) : IdentityResult
}

/** Everything about the identity that may leave the engine. Public data only (IDN-10). */
public data class IdentitySnapshot(
    val state: IdentityState,
    val deviceId: String? = null,
    val displayName: String? = null,
    val publicIdentityBase64: String? = null,
    val publicIdHex: String? = null,
    val fingerprint: String? = null,
    val identityVersion: Int? = null,
    val createdAtEpochMs: Long? = null,
    val error: IdentityError? = null,
) {
    public companion object {
        public val LOADING: IdentitySnapshot = IdentitySnapshot(IdentityState.LOADING)
        public val UNINITIALIZED: IdentitySnapshot = IdentitySnapshot(IdentityState.UNINITIALIZED)

        internal fun ready(record: DeviceProfileRecord, identity: PublicIdentity): IdentitySnapshot =
            IdentitySnapshot(
                state = IdentityState.READY,
                deviceId = record.deviceId,
                displayName = record.displayName,
                publicIdentityBase64 = Base64.getEncoder().encodeToString(identity.encoded()),
                publicIdHex = identity.publicIdHex(),
                fingerprint = identity.fingerprint(),
                identityVersion = identity.version,
                createdAtEpochMs = record.createdAtEpochMs,
            )

        /** The stored public identity is shown so the user can see which identity was lost. */
        internal fun keyUnavailable(record: DeviceProfileRecord): IdentitySnapshot {
            val stored = PublicIdentity.decode(record.publicIdentity())
            return IdentitySnapshot(
                state = IdentityState.KEY_UNAVAILABLE,
                deviceId = record.deviceId,
                displayName = record.displayName,
                fingerprint = stored?.fingerprint(),
                createdAtEpochMs = record.createdAtEpochMs,
            )
        }

        internal fun error(error: IdentityError): IdentitySnapshot =
            IdentitySnapshot(IdentityState.ERROR, error = error)
    }
}
