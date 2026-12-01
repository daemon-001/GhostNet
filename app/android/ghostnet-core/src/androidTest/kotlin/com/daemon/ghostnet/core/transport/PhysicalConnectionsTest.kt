package com.daemon.ghostnet.core.transport

import android.content.Intent
import android.bluetooth.BluetoothAdapter
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.daemon.ghostnet.core.GhostNetEngine
import com.daemon.ghostnet.core.identity.IdentityState
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.net.HttpURLConnection
import java.net.URL

/** Opt-in two-phone harness. No owner app storage, key or private conversation is accessed. */
@RunWith(AndroidJUnit4::class)
class PhysicalConnectionsTest {
    @Test fun coordinatedPhysicalTransports() = runBlocking {
        val args = InstrumentationRegistry.getArguments()
        val endpoint = args.getString("ghostnetPhysicalControl")
        assumeTrue("Opt-in physical coordinator required", endpoint != null)
        require(endpoint == "http://127.0.0.1:17990")
        val role = args.getString("ghostnetPhysicalRole") ?: error("Missing physical role")
        require(role in listOf("moto","pixel"))
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        assertEquals("com.daemon.ghostnet.core.test",context.packageName)
        val engine = GhostNetEngine.create(context)
        engine.foreground = true
        val loaded = engine.identity.ensureLoaded()
        if(loaded.state == IdentityState.UNINITIALIZED) engine.identity.create("QA $role")
        assertEquals(IdentityState.READY,engine.identity.ensureLoaded().state)
        engine.identity.setDisplayName("QA $role")
        engine.start()
        var sequence = 0
        var lastError = ""
        val deadline = android.os.SystemClock.elapsedRealtime()+30*60_000
        try {
            while(android.os.SystemClock.elapsedRealtime() < deadline) {
                val snapshot = engine.mesh.refresh()
                val status = JSONObject().put("role",role).put("sequence",sequence).put("error",lastError)
                    .put("enabled",JSONArray(engine.enabledModes.value.map { it.name }))
                    .put("peers",JSONArray(snapshot.peers.map { peer -> JSONObject()
                        .put("id",peer.id).put("name",peer.name).put("trust",peer.trust).put("connected",peer.connected)
                        .put("selected",peer.selectedMode).put("state",peer.connectionState)
                        .put("paths",JSONArray(peer.connections.map { JSONObject().put("mode",it.mode).put("online",it.online).put("possible",it.possible) })) }))
                    .put("messages",JSONArray(snapshot.messages.filter { it.body.startsWith("[GhostNet QA]") }.map { message -> JSONObject()
                        .put("id",message.id).put("text",message.body).put("outgoing",message.outgoing).put("state",message.state).put("mode",message.connectionMode) }))
                    .put("adapters",JSONArray(listOf(engine.lan.state.value,engine.hotspot.state.value,engine.classic.refresh(),engine.aware.refresh()).map { adapter -> JSONObject()
                        .put("mode",adapter.mode).put("state",adapter.state).put("error",adapter.errorCode).put("candidates",JSONArray(adapter.candidates)) }))
                    .put("direct",engine.wifi.state.value.let { direct -> JSONObject().put("state",direct.state).put("error",direct.errorCode).put("candidates",JSONArray(direct.peers)) })
                    .put("ble",engine.discovery.state.value.state.name).put("advertising",engine.discovery.state.value.advertising).put("sightings",engine.discovery.state.value.peers.size)
                    .put("rejection",snapshot.rejectionCode).put("rejections",JSONObject(engine.mesh.diagnostics().rejectionCounts))
                val response = request("$endpoint/poll",status)
                if(response.optInt("sequence") > sequence) {
                    sequence = response.getInt("sequence")
                    lastError = ""
                    try {
                        val peer = snapshot.peers.firstOrNull { it.name.startsWith("QA ") }
                        when(response.getString("type")) {
                            "enable" -> engine.startConnection(response.getString("mode"))
                            "disable" -> engine.stopConnection(response.getString("mode"))
                            "accept" -> engine.mesh.connectContact(requireNotNull(peer).id,true)
                            "select" -> engine.mesh.setConnectionMode(requireNotNull(peer).id,response.getString("mode"))
                            "send" -> {
                                val text = response.getString("text")
                                require(text.startsWith("[GhostNet QA]"))
                                engine.mesh.sendText(requireNotNull(peer).id,text)
                            }
                            "classic" -> engine.classic.connect(engine.classic.state.value.candidates.first())
                            "direct" -> engine.wifi.connect(engine.wifi.state.value.peers.first())
                            "discoverable" -> context.startActivity(Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE).putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION,120).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                            "hotspotInvite" -> engine.mesh.inviteToNetwork(requireNotNull(peer).id,engine.hotspot.invitation())
                            "hotspotAccept" -> engine.hotspot.accept(requireNotNull(peer).id)
                            "dropBle" -> engine.ble.stop()
                            "dropLan" -> engine.lan.stop()
                            "stop" -> break
                            else -> error("Unknown physical command")
                        }
                    } catch(e: Exception) { lastError = if(e is com.daemon.ghostnet.core.mesh.MeshFailure) e.code else e.javaClass.simpleName }
                }
                delay(1_000)
            }
        } finally { engine.foreground = false;engine.stopConnection("AUTO");engine.scope.cancel() }
    }
    private fun request(endpoint: String, value: JSONObject): JSONObject {
        val connection = URL(endpoint).openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "POST";connection.connectTimeout = 3_000;connection.readTimeout = 3_000
            connection.doOutput = true;connection.setRequestProperty("Content-Type","application/json")
            connection.outputStream.use { it.write(value.toString().toByteArray()) }
            return JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
        } finally { connection.disconnect() }
    }
}
