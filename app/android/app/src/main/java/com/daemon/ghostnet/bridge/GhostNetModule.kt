package com.daemon.ghostnet.bridge

import android.content.pm.PackageManager
import com.daemon.ghostnet.core.BridgeSelfTest
import com.daemon.ghostnet.core.GhostNetCore
import com.daemon.ghostnet.core.identity.IdentityResult
import com.daemon.ghostnet.core.identity.IdentitySnapshot
import com.daemon.ghostnet.core.log.LogField
import com.daemon.ghostnet.core.peers.DiscoverySnapshot
import com.daemon.ghostnet.core.transport.ble.BleDiscovery
import com.facebook.react.bridge.Arguments
import com.facebook.react.bridge.Promise
import com.facebook.react.bridge.ReactApplicationContext
import com.facebook.react.bridge.WritableMap
import com.facebook.react.bridge.LifecycleEventListener
import com.facebook.react.modules.core.PermissionAwareActivity
import com.facebook.react.modules.core.PermissionListener
import com.facebook.react.module.annotations.ReactModule
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Thin adapter between TypeScript and `:ghostnet-core`. It marshals arguments and results only.
 * Business logic, crypto, and radio access belong in the core module.
 */
@ReactModule(name = NativeGhostNetSpec.NAME)
class GhostNetModule(reactContext: ReactApplicationContext) : NativeGhostNetSpec(reactContext), LifecycleEventListener {

    private val engine = EngineHolder.get(reactContext)
    private var identityEvents: Job? = null
    private var discoveryEvents: Job? = null
    private var permissionPromise: Promise? = null

    override fun initialize() {
        super.initialize()
        identityEvents = engine.scope.launch {
            engine.identity.state.collect { emitOnIdentityStateChanged(it.toWritableMap()) }
        }
        reactApplicationContext.addLifecycleEventListener(this)
        discoveryEvents = engine.scope.launch {
            engine.discovery.state.collect { emitOnDiscoveryStateChanged(it.discoveryMap()) }
        }
    }

    override fun invalidate() {
        identityEvents?.cancel()
        identityEvents = null
        discoveryEvents?.cancel()
        discoveryEvents = null
        permissionPromise?.reject("ACTIVITY_UNAVAILABLE", "Permission request interrupted")
        permissionPromise = null
        reactApplicationContext.removeLifecycleEventListener(this)
        engine.scope.launch { engine.discovery.stop() }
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

    override fun getDiscoveryStatus(promise: Promise) = run(promise) {
        promise.resolve(engine.discovery.refresh().discoveryMap())
    }

    override fun startDiscovery(promise: Promise) = run(promise) {
        promise.resolve(engine.discovery.start().discoveryMap())
    }

    override fun stopDiscovery(promise: Promise) = run(promise) {
        promise.resolve(engine.discovery.stop().discoveryMap())
    }

    override fun requestDiscoveryPermissions(promise: Promise) {
        reactApplicationContext.runOnUiQueueThread {
            if (permissionPromise != null) {
                promise.reject("PERMISSION_REQUEST_PENDING", "A permission request is already open")
                return@runOnUiQueueThread
            }
            val activity = reactApplicationContext.currentActivity as? PermissionAwareActivity
            if (activity == null) {
                promise.reject("ACTIVITY_UNAVAILABLE", "No foreground activity")
                return@runOnUiQueueThread
            }
            val missing = BleDiscovery.PERMISSIONS.filter { activity.checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
            if (missing.isEmpty()) {
                getDiscoveryStatus(promise)
                return@runOnUiQueueThread
            }
            permissionPromise = promise
            try {
                activity.requestPermissions(missing.toTypedArray(), 7401, PermissionListener { code, _, _ ->
                    if (code != 7401) return@PermissionListener false
                    val pending = permissionPromise
                    permissionPromise = null
                    val rejected = BleDiscovery.PERMISSIONS.filter { activity.checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
                    if (pending != null) run(pending) {
                        val snapshot = if (rejected.isEmpty()) engine.discovery.refresh()
                        else engine.discovery.permissionDenied(rejected.any { !activity.shouldShowRequestPermissionRationale(it) })
                        pending.resolve(snapshot.discoveryMap())
                    }
                    true
                })
            } catch (_: IllegalStateException) {
                permissionPromise = null
                promise.reject("ACTIVITY_UNAVAILABLE", "Activity cannot request permissions")
            }
        }
    }

    override fun onHostResume() { engine.scope.launch { engine.discovery.refresh() } }
    override fun onHostPause() { engine.scope.launch { engine.discovery.stop() } }
    override fun onHostDestroy() { engine.scope.launch { engine.discovery.stop() } }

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
        run(promise) {
            engine.discovery.stop()
            resolveResult(engine.identity.reset(), promise)
        }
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

    private fun DiscoverySnapshot.discoveryMap(): WritableMap = Arguments.createMap().apply {
        putString("state", state.name)
        putBoolean("advertising", advertising)
        putBoolean("canAdvertise", canAdvertise)
        putInt("remainingSeconds", remainingSeconds)
        errorCode?.let { putString("errorCode", it) }
        putArray("peers", Arguments.createArray().apply {
            peers.forEach { peer ->
                pushMap(Arguments.createMap().apply {
                    putString("token", peer.token)
                    putInt("rssi", peer.rssi)
                    putDouble("lastSeenElapsedMs", peer.lastSeenElapsedMs.toDouble())
                    putString("state", peer.state)
                })
            }
        })
    }

    private companion object {
        const val RESET_CONFIRMATION = "RESET_IDENTITY"
        const val ERROR_INVALID_ARGUMENT = "INVALID_ARGUMENT"
        const val ERROR_INTERNAL = "INTERNAL_ERROR"
    }
}
