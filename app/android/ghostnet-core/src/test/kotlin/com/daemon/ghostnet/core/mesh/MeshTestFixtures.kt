package com.daemon.ghostnet.core.mesh

import com.daemon.ghostnet.core.identity.*
import com.daemon.ghostnet.core.log.GhostLog
import com.google.crypto.tink.*
import com.google.crypto.tink.aead.AeadConfig
import com.google.crypto.tink.aead.AeadKeyTemplates
import com.google.crypto.tink.hybrid.HybridConfig
import com.google.crypto.tink.signature.Ed25519Parameters
import com.google.crypto.tink.signature.SignatureConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.test.TestCoroutineScheduler

internal class TestCrypto : MeshCrypto, IdentityKeyProvider {
    init { SignatureConfig.register(); HybridConfig.register(); AeadConfig.register() }
    private val config = RegistryConfiguration.get()
    private val signing = KeysetHandle.generateNew(Ed25519Parameters.create(Ed25519Parameters.Variant.NO_PREFIX), config)
    private val agreement = KeysetHandle.generateNew(TinkIdentityKeyProvider.HPKE_PARAMETERS, config)
    private val local = KeysetHandle.generateNew(AeadKeyTemplates.AES256_GCM).getPrimitive(config, Aead::class.java)
    override fun identity(): PublicIdentity {
        val sign = (signing.publicKeysetHandle.primary.key as com.google.crypto.tink.signature.Ed25519PublicKey).publicKeyBytes.toByteArray()
        val agree = (agreement.publicKeysetHandle.primary.key as com.google.crypto.tink.hybrid.HpkePublicKey).publicKeyBytes.toByteArray()
        return PublicIdentity.of(sign, agree)
    }
    override fun sign(data: ByteArray): ByteArray = signing.getPrimitive(config, PublicKeySign::class.java).sign(data)
    override fun decrypt(data: ByteArray, context: ByteArray): ByteArray = agreement.getPrimitive(config, HybridDecrypt::class.java).decrypt(data, context)
    override fun sealLocal(data: ByteArray, context: ByteArray): ByteArray = local.encrypt(data, context)
    override fun openLocal(data: ByteArray, context: ByteArray): ByteArray = local.decrypt(data, context)
    override fun generate(): PublicKeyMaterial = load()
    override fun load(): PublicKeyMaterial = identity().let { PublicKeyMaterial(it.signingPublicKey(), it.agreementPublicKey()) }
    override fun hasMaterial(): Boolean = false
    override fun delete() = Unit
}

internal class MemoryMeshDao : MeshDao() {
    val peerRows = linkedMapOf<String, MeshPeerRecord>()
    val messageRows = linkedMapOf<String, MeshMessageRecord>()
    val queueRows = linkedMapOf<String, MeshQueueRecord>()
    val seenRows = linkedMapOf<String, MeshSeenRecord>()
    var config: MeshSettingsRecord? = null
    override suspend fun peers() = peerRows.values.toList()
    override suspend fun peer(id: String) = peerRows[id]
    override suspend fun savePeer(peer: MeshPeerRecord) { peerRows[peer.id] = peer }
    override suspend fun messages() = messageRows.values.sortedByDescending { it.createdAt }
    override suspend fun history(peer: String, before: Long, beforeKey: String) = messageRows.values.filter { it.conversation == peer && (it.createdAt < before || it.createdAt == before && it.key < beforeKey) }.sortedWith(compareByDescending<MeshMessageRecord> { it.createdAt }.thenByDescending { it.key }).take(100)
    override suspend fun outgoing(id: String) = messageRows.values.firstOrNull { it.id == id && it.outgoing }
    override suspend fun addMessage(message: MeshMessageRecord): Long { if (message.key in messageRows) return -1; messageRows[message.key] = message; return 1 }
    override suspend fun messageState(id: String, state: String) { messageRows.entries.toList().forEach { (key, row) -> if (row.id == id && row.outgoing && row.state != "DELIVERED") messageRows[key] = row.copy(state = state) } }
    override suspend fun pending(peer: String) = messageRows.values.count { it.conversation == peer && it.outgoing && it.state in listOf("QUEUED","SENT_TO_PEER","RELAYED") }
    override suspend fun messageMode(id: String, mode: String) { messageRows.entries.toList().forEach { (key,row) -> if(row.id == id && row.outgoing) messageRows[key] = row.copy(connectionMode = mode) } }
    override suspend fun queue() = queueRows.values.toList()
    override suspend fun enqueue(record: MeshQueueRecord): Long { if (record.key in queueRows) return -1; queueRows[record.key] = record; return 1 }
    override suspend fun saveQueue(record: MeshQueueRecord) { queueRows[record.key] = record }
    override suspend fun removeQueue(id: String, sender: String) { queueRows.entries.removeAll { it.value.id == id && it.value.sender == sender } }
    override suspend fun receipt(key: String) = queueRows.values.firstOrNull { it.receiptFor == key }
    override suspend fun seen(key: String) = seenRows[key]
    override suspend fun seenCount() = seenRows.size
    override suspend fun addSeen(record: MeshSeenRecord): Long { if (record.key in seenRows) return -1; seenRows[record.key] = record; return 1 }
    override suspend fun settings() = config
    override suspend fun saveSettings(record: MeshSettingsRecord) { config = record }
    override suspend fun purgeSeen(now: Long) { seenRows.entries.removeAll { it.value.expiresAt <= now } }
    override suspend fun purgeQueue(now: Long) { queueRows.entries.removeAll { it.value.expiresAt <= now } }
    override suspend fun expireMessages(now: Long) { messageRows.entries.toList().forEach { (key,row) -> if (row.outgoing && row.expiresAt <= now && row.state in listOf("QUEUED","SENT_TO_PEER","RELAYED")) messageRows[key] = row.copy(state = "EXPIRED") } }
    override suspend fun trimHistory() = Unit
    override suspend fun clearPeers() = peerRows.clear()
    override suspend fun clearMessages() = messageRows.clear()
    override suspend fun clearQueue() = queueRows.clear()
    override suspend fun clearSeen() = seenRows.clear()
    override suspend fun clearSettings() { config = null }
}

internal class SimNetwork(private val scope: CoroutineScope, private val scheduler: TestCoroutineScheduler) {
    var now = 1_800_000_000_000L
    data class Node(val name: String, val crypto: TestCrypto, val dao: MemoryMeshDao, val identity: IdentityRepository, var mesh: MeshService) { val id get() = crypto.identity().publicIdHex() }
    data class Delivery(val target: Node, val link: MeshLink, val frame: ByteArray)
    val pending = ArrayDeque<Delivery>()
    val links = mutableMapOf<Pair<String,String>, MeshLink>()
    val modeLinks = mutableMapOf<Triple<String,String,ConnectionMode>,MeshLink>()
    suspend fun node(name: String): Node {
        val crypto = TestCrypto(); val dao = MemoryMeshDao()
        val identity = IdentityRepository(crypto, FakeProfileStore(), { now }, { name }, kotlinx.coroutines.test.StandardTestDispatcher(scheduler), GhostLog(RecordingSink()))
        identity.create(name)
        return Node(name, crypto, dao, identity, MeshService(dao, identity, crypto, scope, { now }))
    }
    suspend fun connect(a: Node, b: Node, connectionMode: ConnectionMode = ConnectionMode.BLE) {
        lateinit var left: MeshLink; lateinit var right: MeshLink
        left = object : MeshLink { override val id = "${a.name}>${b.name}:${connectionMode.name}"; override val mode = connectionMode; override val transport = "Fake (test only)"; override suspend fun send(frame: ByteArray) { pending.add(Delivery(b, right, frame.copyOf())) }; override fun close() = Unit }
        right = object : MeshLink { override val id = "${b.name}>${a.name}:${connectionMode.name}"; override val mode = connectionMode; override val transport = "Fake (test only)"; override suspend fun send(frame: ByteArray) { pending.add(Delivery(a, left, frame.copyOf())) }; override fun close() = Unit }
        links[a.id to b.id] = left; links[b.id to a.id] = right
        modeLinks[Triple(a.id,b.id,connectionMode)] = left; modeLinks[Triple(b.id,a.id,connectionMode)] = right
        a.mesh.opened(left); b.mesh.opened(right); pump()
    }
    suspend fun disconnect(a: Node,b: Node, mode: ConnectionMode? = null) {
        for ((key,link) in modeLinks.toMap()) {
            if ((key.first == a.id && key.second == b.id || key.first == b.id && key.second == a.id) && (mode == null || key.third == mode)) {
                (if(key.first == a.id) a else b).mesh.closed(link.id);modeLinks.remove(key)
            }
        }
        links.remove(a.id to b.id);links.remove(b.id to a.id)
    }
    suspend fun pair(a: Node,b: Node) {
        val aCode = a.mesh.state.value.peers.first { it.id == b.id }.comparisonCode
        val bCode = b.mesh.state.value.peers.first { it.id == a.id }.comparisonCode
        check(aCode == bCode && aCode.isNotEmpty())
        a.mesh.confirm(b.id,aCode,true); b.mesh.confirm(a.id,bCode,true); pump()
    }
    suspend fun pump() {
        var steps = 0
        do {
            scheduler.runCurrent()
            while (pending.isNotEmpty()) { check(steps++ < 1000) { "Packet storm" }; val next = pending.removeFirst(); next.target.mesh.receive(next.link,next.frame) }
            scheduler.runCurrent()
        } while (pending.isNotEmpty())
    }
    fun restart(node: Node) { node.mesh = MeshService(node.dao,node.identity,node.crypto,scope,{now}) }
}
