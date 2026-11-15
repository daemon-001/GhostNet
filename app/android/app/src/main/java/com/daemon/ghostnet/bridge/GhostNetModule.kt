package com.daemon.ghostnet.bridge

import com.daemon.ghostnet.core.BridgeSelfTest
import com.daemon.ghostnet.core.GhostNetCore
import com.daemon.ghostnet.core.identity.IdentityResult
import com.daemon.ghostnet.core.identity.IdentitySnapshot
import com.daemon.ghostnet.core.log.LogField
import com.facebook.react.bridge.Arguments
import com.facebook.react.bridge.Promise
import com.facebook.react.bridge.ReactApplicationContext
import com.facebook.react.bridge.WritableMap
import com.facebook.react.module.annotations.ReactModule
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Thin adapter between TypeScript and `:ghostnet-core`. It marshals arguments and results only.
 * Business logic, crypto, and radio access belong in the core module.
 */
@ReactModule(name = NativeGhostNetSpec.NAME)
class GhostNetModule(reactContext: ReactApplicationContext) : NativeGhostNetSpec(reactContext) {

    private val engine = EngineHolder.get(reactContext)
    private var identityEvents: Job? = null

    override fun initialize() {
        super.initialize()
        identityEvents = engine.scope.launch {
            engine.identity.state.collect { emitOnIdentityStateChanged(it.toWritableMap()) }
        }
    }

    override fun invalidate() {
        identityEvents?.cancel()
        identityEvents = null
        super.invalidate()
    }

    override fun getEngineInfo(promise: Promise) {
        val info = GhostNetCore.engineInfo()
        val result = Arguments.createMap().apply {
            putString("coreVersion", info.coreVersion)
            putInt("protocolVersion", info.protocolVersion)
        }
        promise.resolve(result)
    }

    override fun bridgeSelfTest(nonce: String, promise: Promise) {
        when (val outcome = BridgeSelfTest.run(nonce)) {
            is BridgeSelfTest.Outcome.Rejected ->
                promise.reject(outcome.code, "Invalid self-test argument")
            is BridgeSelfTest.Outcome.Ok -> {
                // Emit the event before resolving so JS can observe both from one call.
                emitOnBridgeEvent(
                    Arguments.createMap().apply {
                        putString("type", "SELF_TEST")
                        putString("nonce", outcome.nonce)
                    },
                )
                promise.resolve(
                    Arguments.createMap().apply {
                        putString("nonce", outcome.nonce)
                        putString("coreVersion", outcome.coreVersion)
                    },
                )
            }
        }
    }

    override fun getIdentity(promise: Promise) = run(promise) {
        promise.resolve(engine.identity.ensureLoaded().toWritableMap())
    }

    override fun createIdentity(displayName: String, promise: Promise) = run(promise) {
        resolveResult(engine.identity.create(displayName), promise)
    }

    override fun setDisplayName(displayName: String, promise: Promise) = run(promise) {
        resolveResult(engine.identity.setDisplayName(displayName), promise)
    }

    override fun resetIdentity(confirm: String, promise: Promise) {
        if (confirm != RESET_CONFIRMATION) {
            promise.reject(ERROR_INVALID_ARGUMENT, "Reset confirmation missing")
            return
        }
        run(promise) { resolveResult(engine.identity.reset(), promise) }
    }

    private fun resolveResult(result: IdentityResult, promise: Promise) {
        when (result) {
            is IdentityResult.Success -> promise.resolve(result.snapshot.toWritableMap())
            is IdentityResult.Failure -> promise.reject(result.error.name, "Identity operation failed")
        }
    }

    /** Runs on the engine scope so a JS reload cannot cancel a half-finished identity operation. */
    private fun run(promise: Promise, block: suspend () -> Unit) {
        engine.scope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Unexpected failure: report a stable code. Only the exception type is logged.
                engine.log.warn("bridge.unexpected_error", LogField.Code("type", e.javaClass.simpleName))
                promise.reject(ERROR_INTERNAL, "Unexpected engine error")
            }
        }
    }

    private fun IdentitySnapshot.toWritableMap(): WritableMap = Arguments.createMap().apply {
        putString("state", state.name)
        deviceId?.let { putString("deviceId", it) }
        displayName?.let { putString("displayName", it) }
        publicIdentityBase64?.let { putString("publicIdentityB64", it) }
        publicIdHex?.let { putString("publicIdHex", it) }
        fingerprint?.let { putString("fingerprint", it) }
        identityVersion?.let { putInt("identityVersion", it) }
        // Epoch milliseconds are exact in a double until the year 287396.
        createdAtEpochMs?.let { putDouble("createdAtEpochMs", it.toDouble()) }
        error?.let { putString("errorCode", it.name) }
    }

    private companion object {
        const val RESET_CONFIRMATION = "RESET_IDENTITY"
        const val ERROR_INVALID_ARGUMENT = "INVALID_ARGUMENT"
        const val ERROR_INTERNAL = "INTERNAL_ERROR"
    }
}
