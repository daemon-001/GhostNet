package com.daemon.ghostnet.bridge

import android.content.pm.PackageManager
import android.app.Activity
import android.content.Intent
import androidx.core.content.ContextCompat
import com.facebook.react.bridge.ActivityEventListener
import com.daemon.ghostnet.core.mesh.MeshSnapshot
import com.daemon.ghostnet.core.mesh.MeshFailure
import com.daemon.ghostnet.core.transport.WifiSnapshot
import com.daemon.ghostnet.core.transport.AdapterSnapshot
import com.daemon.ghostnet.core.transport.Radio
import com.daemon.ghostnet.core.transport.RadioEnabler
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
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.map

/**
 * Thin adapter between TypeScript and `:ghostnet-core`. It marshals arguments and results only.
 * Business logic, crypto, and radio access belong in the core module.
 */
@ReactModule(name = NativeGhostNetSpec.NAME)
class GhostNetModule(reactContext: ReactApplicationContext) : NativeGhostNetSpec(reactContext), LifecycleEventListener, ActivityEventListener {

    private val engine = EngineHolder.get(reactContext)
    private var identityEvents: Job? = null
    private var discoveryEvents: Job? = null
    private var permissionPromise: Promise? = null
    private var meshEvents: Job? = null
    private var wifiEvents: Job? = null
    private var connectionEvents: Job? = null
    private var classicStart: Promise? = null
    /** Shows Android's own enable prompt. Apps cannot switch Wi-Fi or Bluetooth on silently on current Android. */
    private val radioEnabler = RadioEnabler { radio ->
        val activity = reactApplicationContext.currentActivity
        val allowed = radio != Radio.BLUETOOTH || reactApplicationContext.checkSelfPermission(android.Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
        if (activity == null || !engine.foreground || !allowed) return@RadioEnabler false
        reactApplicationContext.runOnUiQueueThread {
            val intent = if (radio == Radio.BLUETOOTH) Intent(android.bluetooth.BluetoothAdapter.ACTION_REQUEST_ENABLE) else Intent(android.provider.Settings.Panel.ACTION_WIFI)
            try { activity.startActivity(intent) }
            catch (_: android.content.ActivityNotFoundException) { engine.log.warn("radios.prompt_unavailable") }
            catch (_: SecurityException) { engine.log.warn("radios.prompt_denied") }
        }
        true
    }

    override fun initialize() {
        super.initialize()
        identityEvents = engine.scope.launch {
            engine.identity.state.collect { emitOnIdentityStateChanged(it.toWritableMap()) }
        }
        reactApplicationContext.addLifecycleEventListener(this)
        reactApplicationContext.addActivityEventListener(this)
        engine.radios.enabler = radioEnabler
        meshEvents = engine.scope.launch { engine.mesh.state.collect { emitOnMeshStateChanged(it.meshMap()) } }
        wifiEvents = engine.scope.launch { engine.wifi.state.collect { emitOnWifiStateChanged(it.wifiMap()) } }
        connectionEvents = engine.scope.launch {
            merge(engine.lan.state.map { Unit },engine.hotspot.state.map { Unit },engine.network.role.map { Unit },engine.radios.status.map { Unit },engine.classic.state.map { Unit },engine.aware.state.map { Unit },engine.enabledModes.map { Unit },engine.discovery.state.map { Unit },engine.wifi.state.map { Unit })
                .collect {
                    try { emitOnConnectionsStateChanged(connectionsMap()) }
                    catch(e: CancellationException) { throw e }
                    catch (_: Exception) { engine.log.warn("connections.snapshot_failed") }
                }
        }
        discoveryEvents = engine.scope.launch {
            engine.discovery.state.collect { emitOnDiscoveryStateChanged(it.discoveryMap()) }
        }
    }

    override fun invalidate() {
        identityEvents?.cancel()
        identityEvents = null
        discoveryEvents?.cancel()
        discoveryEvents = null
        meshEvents?.cancel(); meshEvents = null
        wifiEvents?.cancel(); wifiEvents = null
        connectionEvents?.cancel();connectionEvents = null
        classicStart?.reject("ACTIVITY_UNAVAILABLE","Connection request interrupted");classicStart = null
        engine.radios.enabler = null
        reactApplicationContext.removeActivityEventListener(this)
        permissionPromise?.reject("ACTIVITY_UNAVAILABLE", "Permission request interrupted")
        permissionPromise = null
        reactApplicationContext.removeLifecycleEventListener(this)
        if (!engine.backgroundActive) engine.scope.launch { engine.stopNetwork() }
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
        if (engine.mesh.backgroundEnabled) kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main.immediate) {
            ContextCompat.startForegroundService(reactApplicationContext, Intent(reactApplicationContext, GhostNetService::class.java))
        }
        val status = engine.startNetwork()
        promise.resolve(status.discoveryMap())
    }

    override fun stopDiscovery(promise: Promise) = run(promise) {
        promise.resolve(engine.stopBluetooth().discoveryMap())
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

    override fun onHostResume() { engine.scope.launch { engine.identity.load(); engine.discovery.refresh() } }
    override fun onHostPause() { /* Application lifecycle handles backgrounding and connection dialogs. */ }
    override fun onHostDestroy() { if (!engine.backgroundActive) engine.scope.launch { engine.stopNetwork() } }

    override fun getMeshState(promise: Promise) = run(promise) { promise.resolve(engine.mesh.refresh().meshMap()) }
    override fun getMessages(peerId: String, cursor: String, promise: Promise) = run(promise) {
        val page = engine.mesh.history(peerId,cursor)
        promise.resolve(Arguments.createMap().apply {
            putString("nextCursor",page.nextCursor)
            putArray("messages",Arguments.createArray().apply { page.messages.forEach { pushMap(it.messageMap()) } })
        })
    }
    override fun sendMessage(peerId: String, text: String, promise: Promise) = run(promise) { promise.resolve(engine.mesh.sendText(peerId, text).meshMap()) }
    override fun resendMessage(messageId: String, promise: Promise) = run(promise) { promise.resolve(engine.mesh.resend(messageId).meshMap()) }
    override fun confirmPeer(peerId: String, comparisonCode: String, accept: Boolean, promise: Promise) = run(promise) { promise.resolve(engine.mesh.confirm(peerId, comparisonCode, accept).meshMap()) }
    override fun connectContact(peerId: String, accept: Boolean, promise: Promise) = run(promise) { promise.resolve(engine.mesh.connectContact(peerId,accept).meshMap()) }
    override fun setConnectionMode(peerId: String, mode: String, promise: Promise) = run(promise) { promise.resolve(engine.mesh.setConnectionMode(peerId,mode).meshMap()) }
    override fun getConnectionsState(promise: Promise) = run(promise) { promise.resolve(connectionsMap()) }
    override fun startConnection(mode: String, promise: Promise) {
        if(mode != "BLUETOOTH_CLASSIC") { run(promise) {
            if(engine.mesh.backgroundEnabled) kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main.immediate) { ContextCompat.startForegroundService(reactApplicationContext,Intent(reactApplicationContext,GhostNetService::class.java)) }
            engine.startConnection(mode);promise.resolve(connectionsMap())
        };return }
        reactApplicationContext.runOnUiQueueThread {
            val activity = reactApplicationContext.currentActivity
            if(activity == null || classicStart != null) { promise.reject("ACTIVITY_UNAVAILABLE","Connection dialog unavailable");return@runOnUiQueueThread }
            classicStart = promise
            try { activity.startActivityForResult(Intent(android.bluetooth.BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE).putExtra(android.bluetooth.BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION,60),7405) }
            catch (_: Exception) { classicStart = null;promise.reject("BLUETOOTH_UNAVAILABLE","Bluetooth dialog unavailable") }
        }
    }
    override fun stopConnection(mode: String, promise: Promise) = run(promise) { engine.stopConnection(mode);promise.resolve(connectionsMap()) }
    override fun connectClassicPeer(token: String, promise: Promise) = run(promise) { engine.classic.connect(token);promise.resolve(connectionsMap()) }
    override fun inviteToHotspot(peerId: String, promise: Promise) = run(promise) { engine.mesh.inviteToNetwork(peerId,engine.hotspot.invitation());promise.resolve(connectionsMap()) }
    override fun acceptHotspotInvite(peerId: String, promise: Promise) = run(promise) { engine.hotspot.accept(peerId);promise.resolve(connectionsMap()) }
    override fun joinHotspot(ssid: String, password: String, promise: Promise) = run(promise) {
        engine.hotspot.join(org.json.JSONObject().put("ssid",ssid).put("password",password).put("port",0).put("addresses",org.json.JSONArray()).toString())
        promise.resolve(connectionsMap())
    }
    override fun sendEmergency(text: String, promise: Promise) = run(promise) { promise.resolve(engine.mesh.broadcast(text).meshMap()) }
    override fun configureMesh(relay: Boolean, mute: Boolean, background: Boolean, promise: Promise) = run(promise) {
        val bluetoothGranted = BleDiscovery.PERMISSIONS.all { reactApplicationContext.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }
        val wifiGranted = android.os.Build.VERSION.SDK_INT >= 33 && reactApplicationContext.checkSelfPermission(android.Manifest.permission.NEARBY_WIFI_DEVICES) == PackageManager.PERMISSION_GRANTED
        val localNetworkActive = engine.lan.state.value.state in listOf("DISCOVERING","READY","CONNECTED")
        if (background && !bluetoothGranted && !wifiGranted && !localNetworkActive) throw MeshFailure("PERMISSION_REQUIRED")
        val wasBackgroundEnabled = engine.mesh.backgroundEnabled
        val snapshot = engine.mesh.configure(relay, mute, background)
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main.immediate) {
            if (background) ContextCompat.startForegroundService(reactApplicationContext, Intent(reactApplicationContext, GhostNetService::class.java))
            else if (wasBackgroundEnabled) reactApplicationContext.startService(Intent(reactApplicationContext, GhostNetService::class.java).setAction(GhostNetService.STOP_KEEP))
        }
        promise.resolve(snapshot.meshMap())
    }
    override fun onActivityResult(activity: Activity, requestCode: Int, resultCode: Int, data: Intent?) {
        if(requestCode == 7405) {
            val pending = classicStart ?: return
            classicStart = null
            run(pending) {
                if(resultCode != Activity.RESULT_CANCELED) {
                    if(engine.mesh.backgroundEnabled) kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main.immediate) { ContextCompat.startForegroundService(reactApplicationContext,Intent(reactApplicationContext,GhostNetService::class.java)) }
                    engine.startConnection("BLUETOOTH_CLASSIC")
                }
                pending.resolve(connectionsMap())
            }
            return
        }
    }
    override fun onNewIntent(intent: Intent) = Unit
    override fun getWifiState(promise: Promise) = run(promise) { promise.resolve(engine.wifi.refresh().wifiMap()) }
    override fun startWifiDiscovery(promise: Promise) = run(promise) {
        if (!engine.foreground && !engine.backgroundActive) throw MeshFailure("APP_BACKGROUNDED")
        if (engine.mesh.backgroundEnabled) kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main.immediate) { ContextCompat.startForegroundService(reactApplicationContext, Intent(reactApplicationContext, GhostNetService::class.java)) }
        val status = engine.wifi.discover()
        promise.resolve(status.wifiMap())
    }
    override fun connectWifiPeer(token: String, promise: Promise) = run(promise) { promise.resolve(engine.wifi.connect(token).wifiMap()) }
    override fun setViewing(target: String) { engine.viewing = if (target.length <= 80) target else "" }
    override fun stopWifi(promise: Promise) = run(promise) { promise.resolve(engine.wifi.stop().wifiMap()) }
    override fun requestWifiPermissions(promise: Promise) {
        reactApplicationContext.runOnUiQueueThread {
            if (android.os.Build.VERSION.SDK_INT < 33) { getWifiState(promise); return@runOnUiQueueThread }
            if (permissionPromise != null) { promise.reject("PERMISSION_REQUEST_PENDING", "A permission request is already open"); return@runOnUiQueueThread }
            val activity = reactApplicationContext.currentActivity as? PermissionAwareActivity
            if (activity == null) { promise.reject("ACTIVITY_UNAVAILABLE", "No foreground activity"); return@runOnUiQueueThread }
            val permission = android.Manifest.permission.NEARBY_WIFI_DEVICES
            if (activity.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED) { getWifiState(promise); return@runOnUiQueueThread }
            permissionPromise = promise
            try { activity.requestPermissions(arrayOf(permission), 7403, PermissionListener { code, _, _ ->
                if (code != 7403) return@PermissionListener false
                val pending = permissionPromise; permissionPromise = null
                if (pending != null) run(pending) {
                    val status = if (activity.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED) engine.wifi.refresh() else engine.wifi.denied(!activity.shouldShowRequestPermissionRationale(permission))
                    pending.resolve(status.wifiMap())
                }
                true
            }) } catch (_: IllegalStateException) {
                permissionPromise = null
                promise.reject("ACTIVITY_UNAVAILABLE", "Activity cannot request permissions")
            }
        }
    }
    override fun getDiagnostics(promise: Promise) = run(promise) {
        val mesh = engine.mesh.refresh(); val radio = engine.discovery.refresh()
        val counters = engine.mesh.diagnostics()
        val permissions = org.json.JSONObject()
        val permissionNames = BleDiscovery.PERMISSIONS.toList() +
            if (android.os.Build.VERSION.SDK_INT >= 33) listOf(android.Manifest.permission.NEARBY_WIFI_DEVICES) else emptyList()
        permissionNames.forEach { permissions.put(it.substringAfterLast('.'), reactApplicationContext.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED) }
        val lastExchange = org.json.JSONObject()
        val adapterStates = org.json.JSONObject()
        listOf(engine.lan.state.value,engine.hotspot.state.value,engine.classic.state.value,engine.aware.state.value).forEach { adapter ->
            adapterStates.put(adapter.mode,org.json.JSONObject().put("state",adapter.state).put("errorCode",adapter.errorCode))
        }
        com.daemon.ghostnet.core.mesh.ConnectionMode.localModes.forEach { transport -> lastExchange.put(transport.label, counters.lastExchangeAt[transport.label] ?: org.json.JSONObject.NULL) }
        val packageInfo = reactApplicationContext.packageManager.getPackageInfo(reactApplicationContext.packageName, 0)
        val report = org.json.JSONObject().put("coreVersion", GhostNetCore.CORE_VERSION).put("protocolVersion", GhostNetCore.PROTOCOL_VERSION)
            .put("appVersion", packageInfo.versionName).put("identityState", engine.identity.state.value.state.name).put("permissions", permissions)
            .put("androidApi", android.os.Build.VERSION.SDK_INT).put("bluetoothState", radio.state.name).put("advertising", radio.advertising)
            .put("canAdvertise", radio.canAdvertise).put("discoveredPeers", radio.peers.size).put("pendingOwnMessages", counters.pendingOwnMessages)
            .put("rejectionCounts", org.json.JSONObject(counters.rejectionCounts)).put("duplicates", counters.duplicates).put("lastSuccessfulExchangeAtEpochMs", lastExchange)
            .put("connectedPeers", mesh.peers.count { it.connected }).put("queuedPackets", mesh.queued).put("relayedThisSession", mesh.relayed)
            .put("receivedThisSession", mesh.received).put("rejectedThisSession", mesh.rejected).put("lastRejectionCode", mesh.rejectionCode)
            .put("relayEnabled", mesh.relayEnabled).put("emergencyMuted", mesh.emergencyMuted).put("backgroundEnabled", mesh.backgroundEnabled).put("errorCode", mesh.errorCode)
            .put("wifiState", engine.wifi.state.value.state).put("wifiErrorCode", engine.wifi.state.value.errorCode).put("connectionAdapters",adapterStates)
        promise.resolve(report.toString(2))
    }

    override fun createIdentity(displayName: String, promise: Promise) = run(promise) {
        resolveResult(engine.identity.create(displayName), promise)
    }

    override fun setDisplayName(displayName: String, promise: Promise) = run(promise) {
        val result = engine.identity.setDisplayName(displayName)
        resolveResult(result, promise)
        if (result is IdentityResult.Success) engine.mesh.announceName()
    }

    override fun resetIdentity(confirm: String, promise: Promise) {
        if (confirm != RESET_CONFIRMATION) {
            promise.reject(ERROR_INVALID_ARGUMENT, "Reset confirmation missing")
            return
        }
        run(promise) {
            engine.stopConnection("AUTO")
            engine.mesh.reset()
            reactApplicationContext.stopService(Intent(reactApplicationContext, GhostNetService::class.java))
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
            } catch (e: MeshFailure) {
                promise.reject(e.code, "GhostNet operation could not complete")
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
                    peer.displayName?.let { putString("displayName", it) }
                    peer.publicId?.let { putString("publicId", it) }
                })
            }
        })
    }

    private fun MeshSnapshot.meshMap(): WritableMap = Arguments.createMap().apply {
        putBoolean("loaded",loaded)
        putBoolean("relayEnabled", relayEnabled); putBoolean("emergencyMuted", emergencyMuted); putBoolean("backgroundEnabled", backgroundEnabled)
        putInt("queued", queued); putInt("relayed", relayed); putInt("received", received); putInt("rejected", rejected)
        putInt("broadcastWaitSeconds", broadcastWaitSeconds); putString("rejectionCode", rejectionCode); putString("errorCode", errorCode)
        putArray("peers", Arguments.createArray().apply { peers.forEach { peer -> pushMap(Arguments.createMap().apply {
            putString("id", peer.id); putString("name", peer.name); putString("fingerprint", peer.fingerprint); putString("trust", peer.trust)
            putBoolean("connected", peer.connected); putString("transport", peer.transport); putString("comparisonCode", peer.comparisonCode)
            putBoolean("confirmedLocal", peer.confirmedLocal); putBoolean("confirmedRemote", peer.confirmedRemote)
            putString("preference",peer.preference);putString("remotePreference",peer.remotePreference);putString("selectedMode",peer.selectedMode);putString("connectionState",peer.connectionState)
            putBoolean("identityVerified",peer.identityVerified);putBoolean("modeNegotiated",peer.modeNegotiated)
            putArray("connections",Arguments.createArray().apply { peer.connections.forEach { connection -> pushMap(Arguments.createMap().apply { putString("mode",connection.mode);putString("label",connection.label);putBoolean("online",connection.online);putBoolean("possible",connection.possible) }) } })
        }) } })
        putArray("messages", Arguments.createArray().apply { messages.forEach { pushMap(it.messageMap()) } })
    }
    private fun com.daemon.ghostnet.core.mesh.MeshMessageView.messageMap(): WritableMap = Arguments.createMap().apply {
        putString("id",id); putString("peerId",peerId); putString("sender",sender); putString("body",body)
        putDouble("createdAt",createdAt.toDouble()); putBoolean("outgoing",outgoing); putString("state",state); putBoolean("emergency",emergency)
        putString("connectionMode",connectionMode)
    }
    private fun WifiSnapshot.wifiMap(): WritableMap = Arguments.createMap().apply {
        putString("state", state); putString("errorCode", errorCode); putInt("remainingSeconds", remainingSeconds)
        putArray("peers", Arguments.createArray().apply { peers.forEach { pushString(it) } })
    }
    private suspend fun connectionsMap(): WritableMap {
        val radio = engine.discovery.refresh();val wifi = engine.wifi.refresh()
        val adapters = listOf(
            AdapterSnapshot("BLE",radio.state.name,errorCode = radio.errorCode ?: ""),
            AdapterSnapshot("WIFI_DIRECT",wifi.state,errorCode = wifi.errorCode,candidates = wifi.peers),
            engine.lan.refresh(),engine.hotspot.refresh(),engine.classic.refresh(),engine.aware.refresh(),
        )
        return Arguments.createMap().apply {
            putString("role",engine.network.role.value.name);putBoolean("bluetoothOn",engine.radios.status.value.bluetoothOn);putBoolean("wifiOn",engine.radios.status.value.wifiOn)
            putArray("enabledModes",Arguments.createArray().apply { engine.enabledModes.value.forEach { pushString(it.name) } })
            putArray("hotspotOffers",Arguments.createArray().apply { engine.hotspot.offeredPeers().forEach { pushString(it) } })
            putArray("adapters",Arguments.createArray().apply { adapters.forEach { adapter -> pushMap(Arguments.createMap().apply {
                putString("mode",adapter.mode);putBoolean("enabled",engine.enabledModes.value.any { it.name == adapter.mode });putString("state",adapter.state);putString("errorCode",adapter.errorCode);putString("detail",adapter.detail)
                putString("inviteCode",adapter.inviteCode);putString("networkName",adapter.networkName);putString("networkPassword","") // The hotspot password never crosses the bridge.
                putArray("candidates",Arguments.createArray().apply { adapter.candidates.forEach { pushString(it) } })
            }) } })
        }
    }

    private companion object {
        const val RESET_CONFIRMATION = "RESET_IDENTITY"
        const val ERROR_INVALID_ARGUMENT = "INVALID_ARGUMENT"
        const val ERROR_INTERNAL = "INTERNAL_ERROR"
    }
}
