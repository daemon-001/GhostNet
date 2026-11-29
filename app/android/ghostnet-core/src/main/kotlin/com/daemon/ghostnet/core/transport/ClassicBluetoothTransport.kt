package com.daemon.ghostnet.core.transport

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothServerSocket
import android.bluetooth.BluetoothSocket
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelUuid
import android.os.SystemClock
import com.daemon.ghostnet.core.mesh.ConnectionMode
import com.daemon.ghostnet.core.mesh.MeshFailure
import com.daemon.ghostnet.core.mesh.MeshLink
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.IOException
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/** RFCOMM is opt-in and GhostNet-SDP filtered. OS names/MACs never become app identities. */
@SuppressLint("MissingPermission")
@Suppress("DEPRECATION")
public class ClassicBluetoothTransport(
    private val context: Context, private val scope: CoroutineScope,
    private val onOpen: (MeshLink) -> Unit, private val onFrame: (MeshLink,ByteArray) -> Unit,
    private val onClose: (String) -> Unit,
) {
    private val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter
    private val handler = Handler(Looper.getMainLooper())
    private val mutableState = MutableStateFlow(AdapterSnapshot("BLUETOOTH_CLASSIC"))
    public val state: StateFlow<AdapterSnapshot> = mutableState.asStateFlow()
    private val candidates = ConcurrentHashMap<String,BluetoothDevice>()
    private val connections = ConcurrentHashMap<String,StreamMeshLink>()
    private val linkDevices = ConcurrentHashMap<String,String>()
    private val nextDial = ConcurrentHashMap<String,Long>()
    @Volatile private var lastSearch = 0L
    private val dialing = ConcurrentHashMap.newKeySet<String>()
    @Volatile private var server: BluetoothServerSocket? = null
    @Volatile private var running = false
    @Volatile private var generation = 0L
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if(!running || intent == null) return
            if(intent.action == BluetoothAdapter.ACTION_STATE_CHANGED && intent.getIntExtra(BluetoothAdapter.EXTRA_STATE,0) != BluetoothAdapter.STATE_ON) { stop(); mutableState.value = AdapterSnapshot("BLUETOOTH_CLASSIC","DISABLED"); return }
            val device = if(Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE,BluetoothDevice::class.java) else intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE) ?: return
            if(device == null) return
            try {
                if(intent.action == BluetoothDevice.ACTION_FOUND) {
                    if(candidates.size < 32) device.fetchUuidsWithSdp()
                } else if(intent.action == BluetoothDevice.ACTION_UUID || intent.action == BluetoothDevice.ACTION_BOND_STATE_CHANGED) {
                    val values = if(intent.action == BluetoothDevice.ACTION_UUID) intent.getParcelableArrayExtra(BluetoothDevice.EXTRA_UUID)?.mapNotNull { it as? ParcelUuid } else device.uuids?.toList()
                    if(values?.any { it.uuid == SERVICE } == true) addCandidate(device)
                }
            } catch (_: SecurityException) { stop(); mutableState.value = AdapterSnapshot("BLUETOOTH_CLASSIC","PERMISSION_REQUIRED") }
        }
    }
    init {
        val filter = IntentFilter().apply { addAction(BluetoothDevice.ACTION_FOUND);addAction(BluetoothDevice.ACTION_UUID);addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED);addAction(BluetoothAdapter.ACTION_STATE_CHANGED) }
        if(Build.VERSION.SDK_INT >= 33) context.registerReceiver(receiver,filter,Context.RECEIVER_EXPORTED) else context.registerReceiver(receiver,filter)
    }
    public fun refresh(): AdapterSnapshot {
        val status = when {
            adapter == null -> "UNSUPPORTED"
            context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED || context.checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN) != PackageManager.PERMISSION_GRANTED -> "PERMISSION_REQUIRED"
            !adapter.isEnabled -> "DISABLED"
            else -> null
        }
        if(status != null) { if(running) stop(); mutableState.value = AdapterSnapshot("BLUETOOTH_CLASSIC",status) }
        else if(mutableState.value.state in listOf("UNSUPPORTED","PERMISSION_REQUIRED","DISABLED")) mutableState.value = AdapterSnapshot("BLUETOOTH_CLASSIC")
        return mutableState.value
    }
    public fun maintain() {
        val status = refresh().state
        if(status in listOf("UNSUPPORTED","PERMISSION_REQUIRED","DISABLED")) return
        val now = SystemClock.elapsedRealtime()
        if(!running || (status == "ERROR" && now-lastSearch >= 20_000)) { if(running) stop();start();return }
        candidates.entries.filter { it.value.bondState == BluetoothDevice.BOND_BONDED }.forEach { connect(it.key) }
        if(connections.isEmpty() && now-lastSearch >= 60_000) start()
    }
    public fun start() { handler.post {
        if(refresh().state in listOf("UNSUPPORTED","PERMISSION_REQUIRED","DISABLED")) return@post
        lastSearch = SystemClock.elapsedRealtime()
        val attempt = if(running) generation else ++generation
        if(!running) {
            running = true
            scope.launch(Dispatchers.IO) {
                try {
                    val host = adapter?.listenUsingRfcommWithServiceRecord("GhostNet",SERVICE) ?: throw IOException("UNAVAILABLE")
                    if(!running || generation != attempt) { host.close(); return@launch }
                    server = host
                    while(running && generation == attempt) {
                        val socket = host.accept()
                        if(connections.size >= 3) { socket.close(); continue }
                        attach(socket,attempt)
                    }
                } catch (_: IOException) { if(running && generation == attempt) mutableState.value = AdapterSnapshot("BLUETOOTH_CLASSIC","ERROR",errorCode = "CLASSIC_LISTEN_FAILED") }
                catch (_: SecurityException) { if(running && generation == attempt) mutableState.value = AdapterSnapshot("BLUETOOTH_CLASSIC","PERMISSION_REQUIRED") }
            }
        }
        try {
            adapter?.bondedDevices?.filter { it.uuids?.any { uuid -> uuid.uuid == SERVICE } == true }?.take(16)?.forEach(::addCandidate)
            if(adapter?.isDiscovering != true) adapter?.startDiscovery()
            mutableState.value = mutableState.value.copy(state = "DISCOVERING",errorCode = "")
            scope.launch { delay(60_000); if(running && generation == attempt) {
                try { adapter?.cancelDiscovery() } catch (_: SecurityException) { }
                mutableState.value = mutableState.value.copy(state = if(connections.isEmpty()) "READY" else "CONNECTED")
            } }
        } catch (_: SecurityException) { mutableState.value = AdapterSnapshot("BLUETOOTH_CLASSIC","PERMISSION_REQUIRED") }
    } }
    private fun addCandidate(device: BluetoothDevice) {
        if(candidates.values.any { it.address == device.address } || candidates.size >= 32) return
        val token = UUID.randomUUID().toString().replace("-", "").take(16)
        candidates[token] = device
        mutableState.value = mutableState.value.copy(candidates = candidates.keys.sorted())
        if(device.bondState == BluetoothDevice.BOND_BONDED) connect(token)
    }
    public fun connect(token: String) {
        val device = candidates[token] ?: throw MeshFailure("BLUETOOTH_PEER_LOST")
        if(!running || connections.size >= 3 || device.address in linkDevices.values || SystemClock.elapsedRealtime() < (nextDial[device.address] ?: 0) || !dialing.add(device.address)) return
        nextDial[device.address] = SystemClock.elapsedRealtime()+15_000
        val attempt = generation
        scope.launch(Dispatchers.IO) {
            var socket: BluetoothSocket? = null
            val watchdog = scope.launch { delay(30_000); try { socket?.close() } catch (_: IOException) { } }
            try {
                adapter?.cancelDiscovery()
                socket = device.createRfcommSocketToServiceRecord(SERVICE)
                socket.connect()
                attach(socket,attempt)
            } catch (_: IOException) { try { socket?.close() } catch (_: IOException) { }; if(running && generation == attempt) mutableState.value = mutableState.value.copy(state = "ERROR",errorCode = "CLASSIC_CONNECT_FAILED") }
            catch (_: SecurityException) { mutableState.value = AdapterSnapshot("BLUETOOTH_CLASSIC","PERMISSION_REQUIRED") }
            finally { watchdog.cancel(); dialing.remove(device.address) }
        }
    }
    private fun attach(socket: BluetoothSocket, attempt: Long) {
        if(!running || generation != attempt || connections.size >= 3) { socket.close(); return }
        val link = StreamMeshLink(ConnectionMode.BLUETOOTH_CLASSIC,socket.inputStream,socket.outputStream,{ socket.close() },scope,onFrame,{ id ->
            connections.remove(id);linkDevices.remove(id);onClose(id)
            if(running) mutableState.value = mutableState.value.copy(state = if(connections.isEmpty()) "READY" else "CONNECTED")
        })
        connections[link.id] = link
        linkDevices[link.id] = socket.remoteDevice.address
        mutableState.value = mutableState.value.copy(state = "CONNECTED",errorCode = "")
        onOpen(link);link.start()
    }
    public fun stop() {
        running = false;generation++
        try { adapter?.cancelDiscovery() } catch (_: SecurityException) { }
        try { server?.close() } catch (_: IOException) { };server = null
        connections.values.toList().forEach { it.close() };connections.clear();linkDevices.clear();dialing.clear();nextDial.clear();candidates.clear()
        mutableState.value = AdapterSnapshot("BLUETOOTH_CLASSIC")
    }
    private companion object { val SERVICE: UUID = UUID.fromString("8d94f0ea-3a62-4f91-b6e5-47686f73744e") }
}
