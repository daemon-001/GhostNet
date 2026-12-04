package com.daemon.ghostnet.core

import android.content.Context
import androidx.room.Room
import com.daemon.ghostnet.core.identity.IdentityRepository
import com.daemon.ghostnet.core.identity.TinkIdentityKeyProvider
import com.daemon.ghostnet.core.log.AndroidLogSink
import com.daemon.ghostnet.core.log.GhostLog
import com.daemon.ghostnet.core.storage.GhostDatabase
import com.daemon.ghostnet.core.storage.RoomDeviceProfileStore
import com.daemon.ghostnet.core.peers.DiscoveryTransport
import com.daemon.ghostnet.core.transport.ble.BleDiscovery
import com.daemon.ghostnet.core.transport.ble.BleMeshTransport
import com.daemon.ghostnet.core.mesh.MeshService
import com.daemon.ghostnet.core.mesh.StoredMeshCrypto
import com.daemon.ghostnet.core.mesh.MeshFailure
import com.daemon.ghostnet.core.transport.WifiDirectTransport
import com.daemon.ghostnet.core.transport.LanTransport
import com.daemon.ghostnet.core.transport.HotspotTransport
import com.daemon.ghostnet.core.transport.ClassicBluetoothTransport
import com.daemon.ghostnet.core.transport.AwareTransport
import com.daemon.ghostnet.core.transport.Radio
import com.daemon.ghostnet.core.transport.RadioGuard
import com.daemon.ghostnet.core.mesh.NetworkOrchestrator
import com.daemon.ghostnet.core.mesh.ConnectionMode
import com.daemon.ghostnet.core.mesh.MeshLink
import com.daemon.ghostnet.core.identity.IdentityState
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import android.os.SystemClock
import java.util.UUID

/**
 * Process-wide engine facade. Holds identity, foreground discovery, and the database.
 * Create exactly one per process (see the bridge's EngineHolder).
 */
public class GhostNetEngine private constructor(
    public val identity: IdentityRepository,
    /** Redacting logger for engine and bridge code. */
    public val log: GhostLog,
    /** Engine-owned scope: work started here survives JS reloads and bridge re-creation. */
    public val scope: CoroutineScope,
    public val discovery: DiscoveryTransport,
    public val mesh: MeshService,
    public val ble: BleMeshTransport,
    public val wifi: WifiDirectTransport,
    public val lan: LanTransport,
    public val hotspot: HotspotTransport,
    public val classic: ClassicBluetoothTransport,
    public val aware: AwareTransport,
    /** Watches Wi-Fi and Bluetooth and asks Android to turn them back on while the network is wanted. */
    public val radios: RadioGuard,
    /** Picks Root, Hub or Leaf and drives the hotspot without any manual action. */
    public val network: NetworkOrchestrator,
) {
    @Volatile public var foreground: Boolean = false
    @Volatile public var backgroundActive: Boolean = false
    /** What the visible screen shows (`messages`, `peer:<id>`, `broadcast`), so alerts for it can be skipped. Empty when nothing relevant is open. */
    @Volatile public var viewing: String = ""
    private val controls = Mutex()
    private val mutableEnabled = MutableStateFlow<Set<ConnectionMode>>(emptySet())
    public val enabledModes: StateFlow<Set<ConnectionMode>> = mutableEnabled.asStateFlow()
    private var choicesLoaded = false
    private val retryAt = mutableMapOf<ConnectionMode,Long>()
    private suspend fun restoreChoices() {
        if(!choicesLoaded) { mutableEnabled.value = mesh.enabledConnectionModes();choicesLoaded = true }
    }
    private suspend fun setChoices(modes: Set<ConnectionMode>) {
        mutableEnabled.value = modes.filter { it in ConnectionMode.localModes }.toSet()
        mesh.configureEnabledModes(mutableEnabled.value)
    }
    public fun start() {
        scope.launch {
            identity.ensureLoaded()
            while(isActive) {
                if((foreground || backgroundActive) && identity.state.value.state == IdentityState.READY) {
                    try {
                        reconcileConnections()
                        mesh.checkConnections()
                        scope.launch { try { mesh.tick() } catch(e: CancellationException) { throw e } catch (_: Exception) { mesh.reportFailure("STORAGE_FAILURE") } }
                    } catch(e: CancellationException) { throw e } catch (_: Exception) { mesh.reportFailure("CONNECTION_RECOVERY_FAILED") }
                }
                delay(3_000)
            }
        }
    }
    /** Reconcile desired modes without clearing choices when radios or networks temporarily disappear. */
    public suspend fun reconcileConnections() { controls.withLock {
        if(!foreground && !backgroundActive) return@withLock
        restoreChoices()
        if(foreground) radios.ensure(wantedRadios(mutableEnabled.value)) else radios.read()
        for(mode in mutableEnabled.value) {
            try {
                when(mode) {
                    ConnectionMode.LOCAL_WIFI -> lan.maintain()
                    ConnectionMode.BLE -> {
                        if(discovery.refresh().state == com.daemon.ghostnet.core.peers.DiscoveryState.DISCOVERING) { ble.start(); ble.maintain() }
                        else startAdapter(mode)
                    }
                    ConnectionMode.BLUETOOTH_CLASSIC -> classic.maintain()
                    ConnectionMode.WIFI_AWARE -> if(aware.refresh().state in listOf("IDLE","ERROR")) retry(mode) { aware.stop();aware.start() }
                    ConnectionMode.WIFI_DIRECT -> wifi.maintain()
                    ConnectionMode.HOTSPOT -> identity.state.value.publicIdHex?.let { local ->
                        if(radios.status.value.wifiOn) network.reconcile(local,mesh.state.value.peers) }
                    else -> Unit
                }
            } catch(e: CancellationException) { throw e } catch (_: Exception) { log.warn("connections.recovery_failed") }
        }
    } }
    private fun wantedRadios(modes: Set<ConnectionMode>): Set<Radio> = buildSet {
        if(modes.any { it == ConnectionMode.BLE || it == ConnectionMode.BLUETOOTH_CLASSIC }) add(Radio.BLUETOOTH)
        if(modes.any { it != ConnectionMode.BLE && it != ConnectionMode.BLUETOOTH_CLASSIC }) add(Radio.WIFI)
    }
    private fun retry(mode: ConnectionMode, action: () -> Unit) {
        val now = SystemClock.elapsedRealtime()
        if(now >= (retryAt[mode] ?: 0)) { retryAt[mode] = now + 20_000;action() }
    }
    private suspend fun startAdapter(mode: ConnectionMode) {
        when(mode) {
            ConnectionMode.BLE -> {
                val status = discovery.refresh()
                if(status.state in listOf(com.daemon.ghostnet.core.peers.DiscoveryState.IDLE,com.daemon.ghostnet.core.peers.DiscoveryState.ERROR)) { ble.start();discovery.start() }
            }
            ConnectionMode.LOCAL_WIFI -> lan.start()
            ConnectionMode.HOTSPOT -> Unit // Hosting and joining are owned by NetworkOrchestrator.
            ConnectionMode.BLUETOOTH_CLASSIC -> classic.start()
            ConnectionMode.WIFI_AWARE -> aware.start()
            ConnectionMode.WIFI_DIRECT -> wifi.discover()
            else -> throw MeshFailure("INVALID_CONNECTION_MODE")
        }
    }
    public suspend fun startNetwork(): com.daemon.ghostnet.core.peers.DiscoverySnapshot { controls.withLock {
        if(identity.ensureLoaded().state != IdentityState.READY) throw MeshFailure("NO_IDENTITY")
        if(!foreground && !backgroundActive) throw MeshFailure("APP_BACKGROUNDED")
        restoreChoices();setChoices(mutableEnabled.value + AUTOMATIC_MODES)
        startAdapter(ConnectionMode.LOCAL_WIFI);startAdapter(ConnectionMode.BLE)
    };return discovery.state.value }
    private suspend fun stopAdapters() {
        ble.stop();wifi.stop();hotspot.stop();lan.stop();classic.stop();aware.stop();mesh.stop();retryAt.clear()
    }
    public suspend fun stopNetwork(): com.daemon.ghostnet.core.peers.DiscoverySnapshot { controls.withLock { stopAdapters() };return discovery.stop() }
    public suspend fun stopBluetooth(): com.daemon.ghostnet.core.peers.DiscoverySnapshot { stopConnection("BLE");return discovery.state.value }
    public suspend fun startConnection(value: String) { controls.withLock {
        if(identity.ensureLoaded().state != IdentityState.READY) throw MeshFailure("NO_IDENTITY")
        if(!foreground && !backgroundActive) throw MeshFailure("APP_BACKGROUNDED")
        val mode = ConnectionMode.parse(value)
        if(mode == ConnectionMode.INTERNET) throw MeshFailure("INVALID_CONNECTION_MODE")
        restoreChoices()
        if(mode == ConnectionMode.AUTO) {
            setChoices(mutableEnabled.value + AUTOMATIC_MODES)
            startAdapter(ConnectionMode.LOCAL_WIFI);startAdapter(ConnectionMode.BLE)
        } else { setChoices(mutableEnabled.value + mode);startAdapter(mode) }
    } }
    public suspend fun stopConnection(value: String) { controls.withLock {
        val mode = ConnectionMode.parse(value);restoreChoices()
        setChoices(if(mode == ConnectionMode.AUTO) emptySet() else if(mode == ConnectionMode.LOCAL_WIFI) mutableEnabled.value - setOf(ConnectionMode.LOCAL_WIFI,ConnectionMode.HOTSPOT) else mutableEnabled.value - mode)
        when(mode) {
            ConnectionMode.BLE -> { ble.stop();discovery.stop() }
            ConnectionMode.LOCAL_WIFI -> { hotspot.stop();lan.stop() }
            ConnectionMode.HOTSPOT -> hotspot.stop()
            ConnectionMode.BLUETOOTH_CLASSIC -> classic.stop()
            ConnectionMode.WIFI_AWARE -> aware.stop()
            ConnectionMode.WIFI_DIRECT -> wifi.stop()
            ConnectionMode.AUTO -> stopAdapters()
            else -> Unit
        }
    } }

    public companion object {
        /** Modes the app enables by itself. Wi-Fi Direct, Aware and Classic stay opt-in because they compete for the Wi-Fi radio or need a visible prompt. */
        public val AUTOMATIC_MODES: Set<ConnectionMode> = setOf(ConnectionMode.BLE,ConnectionMode.LOCAL_WIFI,ConnectionMode.HOTSPOT)
        public fun create(context: Context): GhostNetEngine {
            val app = context.applicationContext
            val log = GhostLog(AndroidLogSink())
            val database = Room.databaseBuilder(app, GhostDatabase::class.java, GhostDatabase.FILE_NAME).addMigrations(GhostDatabase.MIGRATION_1_2, GhostDatabase.MIGRATION_2_3, GhostDatabase.MIGRATION_3_4).build()
            val keys = TinkIdentityKeyProvider(app.noBackupFilesDir)
            val repository = IdentityRepository(
                keys = keys,
                store = RoomDeviceProfileStore(database.deviceProfileDao()),
                clock = System::currentTimeMillis,
                newDeviceId = { UUID.randomUUID().toString() },
                ioDispatcher = Dispatchers.IO,
                log = log,
            )
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            val events = Channel<suspend () -> Unit>(64)
            lateinit var mesh: MeshService
            val opened: (MeshLink) -> Unit = { link -> if(!events.trySend { mesh.opened(link) }.isSuccess) link.close() }
            val frame: (MeshLink,ByteArray) -> Unit = { link,bytes -> if(!events.trySend { mesh.receive(link,bytes) }.isSuccess) link.close() }
            val closed: (String) -> Unit = { id -> scope.launch { events.send { mesh.closed(id) } } }
            val discovery = BleDiscovery(app)
            val ble = BleMeshTransport(app, scope,
                onOpen = { link -> if (!events.trySend { mesh.opened(link) }.isSuccess) link.close() },
                onFrame = { link, bytes -> if (!events.trySend { mesh.receive(link, bytes) }.isSuccess) link.close() },
                onClose = { id -> scope.launch { events.send { mesh.closed(id) } } },
            )
            val wifi = WifiDirectTransport(app, scope,
                onOpen = { link -> if (!events.trySend { mesh.opened(link) }.isSuccess) link.close() },
                onFrame = { link, bytes -> if (!events.trySend { mesh.receive(link, bytes) }.isSuccess) link.close() },
                onClose = { id -> scope.launch { events.send { mesh.closed(id) } } },
            )
            val lan = LanTransport(app,scope,opened,frame,closed)
            val hotspot = HotspotTransport(app,scope,lan)
            val classic = ClassicBluetoothTransport(app,scope,opened,frame,closed)
            val aware = AwareTransport(app,scope,opened,frame,closed)
            mesh = MeshService(database.meshDao(), repository, StoredMeshCrypto(keys), scope, System::currentTimeMillis,onNetworkInvite = hotspot::offer,monotonicClock = android.os.SystemClock::elapsedRealtime) { linkId, name, id ->
                ble.tokenFor(linkId)?.let { discovery.identify(it, name, id) }
            }
            discovery.onSighting = { device, token ->
                val local = discovery.localToken
                val canHost = discovery.state.value.canAdvertise && discovery.state.value.errorCode?.startsWith("ADVERTISE_FAILED") != true
                ble.observe(device,token,!canHost || local == null || local < token)
            }
            discovery.onRadioLost = { scope.launch { ble.stop() } }
            scope.launch {
                for (event in events) {
                    try { event() } catch (e: CancellationException) { throw e } catch (_: Exception) { mesh.reportFailure("ENGINE_ACTION_FAILED") }
                }
            }
            val radios = RadioGuard(app,SystemClock::elapsedRealtime)
            val network = NetworkOrchestrator(hotspot,{ peer,payload -> mesh.inviteToNetwork(peer,payload) },SystemClock::elapsedRealtime)
            return GhostNetEngine(repository, log, scope, discovery, mesh, ble, wifi,lan,hotspot,classic,aware,radios,network)
        }
    }
}
