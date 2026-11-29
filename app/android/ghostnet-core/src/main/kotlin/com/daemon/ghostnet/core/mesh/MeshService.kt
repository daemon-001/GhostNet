package com.daemon.ghostnet.core.mesh

import com.daemon.ghostnet.core.identity.IdentityRepository
import com.daemon.ghostnet.core.identity.IdentityState
import com.daemon.ghostnet.core.identity.PublicIdentity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.security.SecureRandom
import java.util.Base64
import java.util.UUID

public interface MeshLink {
    public val id: String
    public val transport: String
    public val mode: ConnectionMode get() = ConnectionMode.fromLabel(transport)
    public val expectedPeerId: String get() = ""
    public fun updateNetworkMode(value: ConnectionMode) {}
    public suspend fun send(frame: ByteArray)
    public fun close()
}
public data class MeshPeerView(
    public val id: String, public val name: String, public val fingerprint: String,
    public val trust: String, public val connected: Boolean, public val transport: String,
    public val comparisonCode: String, public val confirmedLocal: Boolean, public val confirmedRemote: Boolean,
    public val connections: List<PeerConnectionView>, public val preference: String,
    public val remotePreference: String, public val selectedMode: String, public val connectionState: String,
    public val identityVerified: Boolean, public val modeNegotiated: Boolean,
)
public data class MeshMessageView(public val id: String, public val peerId: String, public val sender: String, public val body: String, public val createdAt: Long, public val outgoing: Boolean, public val state: String, public val emergency: Boolean, public val connectionMode: String)
public data class MeshSnapshot(
    public val peers: List<MeshPeerView> = emptyList(), public val messages: List<MeshMessageView> = emptyList(),
    public val relayEnabled: Boolean = true, public val emergencyMuted: Boolean = false, public val backgroundEnabled: Boolean = false,
    public val queued: Int = 0, public val relayed: Int = 0, public val received: Int = 0, public val rejected: Int = 0,
    public val rejectionCode: String = "", public val broadcastWaitSeconds: Int = 0, public val errorCode: String = "",
    public val loaded: Boolean = false,
)
public data class MessagePage(public val messages: List<MeshMessageView>, public val nextCursor: String)
/** Redacted session measurements; never includes packet, body, key, name, or identity fields. */
public data class MeshRuntimeDiagnostics(
    public val rejectionCounts: Map<String, Int>,
    public val lastExchangeAt: Map<String, Long>,
    public val duplicates: Int,
    public val pendingOwnMessages: Int,
)

/** Native authority for pairing, authenticated delivery, local history, and store-and-forward. */
public class MeshService(
    private val dao: MeshDao, private val identity: IdentityRepository, private val crypto: MeshCrypto,
    private val scope: CoroutineScope, private val clock: () -> Long,
    private val onNetworkInvite: (String,String) -> Unit = { _,_ -> },
    private val monotonicClock: () -> Long = clock,
    private val identify: (String, String, String) -> Unit = { _, _, _ -> },
) {
    private data class ControlFrame(val bytes: ByteArray, val policyRevision: Long = -1)
    private data class Session(val link: MeshLink, val nonce: ByteArray, val openedAt: Long, var lastEvidenceAt: Long, var peer: PublicIdentity? = null, var hello: PeerHello? = null, var authenticated: Boolean = false, var mode: ConnectionMode = link.mode, var modeNegotiated: Boolean = false, var policySentRevision: Long = -1, var lastProbeAt: Long = 0, var pendingProbe: String = "", var remoteModes: Set<ConnectionMode> = emptySet(), var capabilityRevision: Long = -1, val controls: ArrayDeque<ControlFrame> = ArrayDeque(), var sendingControls: Boolean = false)
    private val mutex = Mutex()
    private val sessions = linkedMapOf<String, Session>()
    private val mutableState = MutableStateFlow(MeshSnapshot())
    public val state: StateFlow<MeshSnapshot> = mutableState.asStateFlow()
    private val plaintextCache = linkedMapOf<String, String>()
    private val rate = mutableMapOf<String, Pair<Long, Int>>()
    private val sentTo = mutableMapOf<String, MutableSet<String>>()
    private val scannedChallenges = linkedSetOf<String>()
    private var settings = MeshSettingsRecord()
    private var loaded = false
    private var relayed = 0
    private var received = 0
    private var rejected = 0
    private var rejection = ""
    private val rejectionCounts = linkedMapOf<String, Int>()
    private val lastExchangeAt = linkedMapOf<String, Long>()
    private var duplicates = 0
    private val flushing = java.util.concurrent.atomic.AtomicBoolean(false)
    private data class SendPlan(val queued: MeshQueueRecord, val targets: List<Session>)
    public val backgroundEnabled: Boolean get() = mutableState.value.backgroundEnabled
    public fun reportFailure(code: String) { mutableState.value = mutableState.value.copy(errorCode = code) }

    public suspend fun refresh(): MeshSnapshot = mutex.withLock { load(); publish() }
    public suspend fun diagnostics(): MeshRuntimeDiagnostics = mutex.withLock {
        MeshRuntimeDiagnostics(rejectionCounts.toMap(), lastExchangeAt.toMap(), duplicates, dao.queue().count { it.own && it.receiptFor.isEmpty() })
    }
    public suspend fun history(peerId: String, cursor: String): MessagePage = mutex.withLock {
        if (cursor.length > 300) throw MeshFailure("INVALID_CURSOR")
        val position = if (cursor.isEmpty()) Long.MAX_VALUE to "~" else {
            try { with(Wire) { decode(Base64.getUrlDecoder().decode(cursor)) { readLong() to text(100) } } }
            catch (_: IllegalArgumentException) { throw MeshFailure("INVALID_CURSOR") }
        }
        val records = dao.history(peerId, position.first, position.second)
        val next = if (records.size == 100) records.last().let { row -> Base64.getUrlEncoder().withoutPadding().encodeToString(with(Wire) { encode { writeLong(row.createdAt); text(row.key,100) } }) } else ""
        val page = MessagePage(records.map { messageView(it) }, next)
        while (plaintextCache.size > 200) plaintextCache.remove(plaintextCache.keys.first())
        page
    }
    private suspend fun load() { if (!loaded) { settings = dao.settings() ?: MeshSettingsRecord(); loaded = true } }
    private suspend fun ownIdentity(): PublicIdentity {
        if (identity.ensureLoaded().state != IdentityState.READY) throw MeshFailure("NO_IDENTITY")
        return try { crypto.identity() } catch (_: com.daemon.ghostnet.core.identity.KeyUnavailableException) { identity.load(); throw MeshFailure("KEY_UNAVAILABLE") }
    }
    private suspend fun packet(kind: PacketKind, recipient: String, payload: ByteArray, ttl: Long = 86_400_000, limit: Int = 5, id: String = newId()): MeshPacket {
        val own = ownIdentity()
        val timestamp = clock()
        return MeshPacket(id,own,recipient,timestamp,timestamp+ttl,kind,payload,limit).signed(crypto)
    }

    public suspend fun opened(link: MeshLink) { mutex.withLock {
        load()
        if (sessions.containsKey(link.id)) return@withLock
        if (sessions.size >= 24) { link.close(); reject("CONNECTION_LIMIT"); return@withLock }
        val session = Session(link, ByteArray(32).also { SecureRandom().nextBytes(it) }, clock(),monotonicClock(),lastProbeAt = monotonicClock())
        sessions[link.id] = session
        try { hello(session) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { sessions.remove(link.id); link.close(); reject("HANDSHAKE_FAILED") }
        publish()
    } }
    /** Called under the domain mutex. Only the finite per-link drain waits for transport ACKs. */
    private fun queueControl(session: Session, bytes: ByteArray, policyRevision: Long = -1) {
        if(session.controls.size >= 16) { session.link.close();throw MeshFailure("CONTROL_QUEUE_FULL") }
        session.controls.addLast(ControlFrame(bytes,policyRevision))
        if(session.sendingControls) return
        session.sendingControls = true
        scope.launch {
            while(true) {
                val next = mutex.withLock {
                    if(sessions[session.link.id] !== session) session.controls.clear()
                    session.controls.removeFirstOrNull().also { if(it == null) session.sendingControls = false }
                } ?: return@launch
                try { session.link.send(next.bytes) }
                catch(e: kotlinx.coroutines.CancellationException) { throw e }
                catch (_: java.io.IOException) { session.link.close();closed(session.link.id);return@launch }
                if(next.policyRevision >= 0) {
                    mutex.withLock {
                        if(sessions[session.link.id] === session) {
                            session.policySentRevision = maxOf(session.policySentRevision,next.policyRevision)
                            publish()
                        }
                    }
                    wakeQueue(true)
                }
            }
        }
    }
    private suspend fun hello(session: Session) {
        val profile = identity.ensureLoaded()
        queueControl(session,packet(PacketKind.HELLO, "", PeerHello(profile.displayName ?: throw MeshFailure("NO_IDENTITY"), session.nonce).encoded(), 120_000).encoded())
    }
    public suspend fun closed(linkId: String) { mutex.withLock { sessions.remove(linkId); publish() }; wakeQueue(true) }
    public suspend fun stop() { mutex.withLock { sessions.values.toList().forEach { it.link.close() }; sessions.clear(); publish() } }
    public suspend fun announceName() { mutex.withLock { sessions.values.toList().forEach { session -> try { hello(session) } catch (_: java.io.IOException) { session.link.close() } }; publish() } }

    public suspend fun receive(link: MeshLink, bytes: ByteArray) { mutex.withLock {
        load()
        try {
            val session = sessions[link.id] ?: throw MeshFailure("UNKNOWN_CONNECTION")
            if (!allowRate(link.id, 60, 60_000)) throw MeshFailure("RATE_LIMITED")
            val incoming = MeshPacket.decode(bytes, clock())
            if (!PublicCrypto.verify(incoming.identity, incoming.authenticatedBytes(), incoming.signature)) throw MeshFailure("INVALID_SIGNATURE")
            when (incoming.kind) {
                PacketKind.HELLO -> {
                    if (incoming.sender == ownIdentity().publicIdHex()) throw MeshFailure("SELF_CONNECTION")
                    if (link.expectedPeerId.isNotEmpty() && incoming.sender != link.expectedPeerId) throw MeshFailure("IDENTITY_CHANGED")
                    if (session.peer != null && session.peer != incoming.identity) throw MeshFailure("IDENTITY_CHANGED")
                    val hello = PeerHello.decode(incoming.payload)
                    if (session.hello != null && !hello.nonce.contentEquals(session.hello?.nonce)) session.authenticated = false
                    session.peer = incoming.identity; session.hello = hello
                    val prior = dao.peer(incoming.sender)
                    if (prior == null && dao.peers().size >= 128) throw MeshFailure("PEER_TABLE_FULL")
                    dao.savePeer(prior?.copy(displayName = hello.name) ?: MeshPeerRecord(incoming.sender, incoming.identity.encoded(), hello.name))
                    identify(link.id, hello.name, incoming.sender)
                    queueControl(session,packet(PacketKind.PROOF, incoming.sender, proof(session, incoming.identity, hello.nonce), 120_000).encoded())
                }
                PacketKind.PROOF -> {
                    val peer = session.peer ?: throw MeshFailure("HELLO_REQUIRED")
                    if (incoming.identity != peer || incoming.recipient != ownIdentity().publicIdHex() || !incoming.payload.contentEquals(proof(session, peer, session.hello?.nonce ?: throw MeshFailure("HELLO_REQUIRED")))) throw MeshFailure("INVALID_PROOF")
                    session.authenticated = true
                    val duplicate = sessions.values.filter { it !== session && it.authenticated && it.peer == peer && it.mode == session.mode }.firstOrNull()
                    if (duplicate != null) {
                        // Both endpoints rank physical links by a shared nonce transcript, not local IDs/MACs.
                        val keep = listOf(session, duplicate).minBy { comparison(it) }
                        val drop = if (keep === session) duplicate else session
                        sessions.remove(drop.link.id); drop.link.close()
                        if (drop === session) return@withLock
                    }
                    val record = dao.peer(incoming.sender) ?: throw MeshFailure("UNKNOWN_PEER")
                    sendConsent(session, record)
                    sendPolicy(session, record)
                    sendCapabilities(session)
                    wakeQueue(true)
                }
                PacketKind.TRUST -> {
                    requireSession(session, incoming)
                    val expectedTrue = trustProof(session, true)
                    val expectedFalse = trustProof(session, false)
                    val confirms = incoming.payload.contentEquals(expectedTrue)
                    if (!confirms && !incoming.payload.contentEquals(expectedFalse)) throw MeshFailure("INVALID_CONFIRMATION")
                    val peer = dao.peer(incoming.sender) ?: throw MeshFailure("UNKNOWN_PEER")
                    val updated = peer.copy(confirmedRemote = confirms, verifiedRemote = confirms)
                    dao.savePeer(updated.copy(trust = if (updated.trust == "BLOCKED") "BLOCKED" else if (updated.confirmedLocal && confirms) "TRUSTED" else "UNVERIFIED"))
                    wakeQueue()
                }
                PacketKind.CONTACT -> {
                    requireSession(session, incoming)
                    val yes = trustProof(session, true)
                    val no = trustProof(session, false)
                    val confirms = incoming.payload.contentEquals(yes)
                    if (!confirms && !incoming.payload.contentEquals(no)) throw MeshFailure("INVALID_CONFIRMATION")
                    val peer = dao.peer(incoming.sender) ?: throw MeshFailure("UNKNOWN_PEER")
                    val updated = peer.copy(confirmedRemote = confirms, verifiedRemote = false)
                    dao.savePeer(updated.copy(trust = if (updated.trust == "BLOCKED") "BLOCKED" else if (updated.confirmedLocal && confirms) "TRUSTED" else "UNVERIFIED"))
                    wakeQueue()
                }
                PacketKind.LINK_POLICY -> {
                    requireSession(session, incoming)
                    val peer = dao.peer(incoming.sender) ?: throw MeshFailure("UNKNOWN_PEER")
                    val expectedTranscript = proof(session, incoming.identity, session.hello?.nonce ?: throw MeshFailure("HELLO_REQUIRED"))
                    val policy = with(Wire) { decode(incoming.payload) {
                        val transcript = blob(32)
                        if (!transcript.contentEquals(expectedTranscript)) throw MeshFailure("INVALID_SESSION")
                        val revision = readLong()
                        val remote = ConnectionMode.parse(text(24))
                        val remoteLink = ConnectionMode.parse(text(24))
                        if (revision < 0 || remoteLink == ConnectionMode.AUTO) throw MeshFailure("INVALID_CONNECTION_MODE")
                        Triple(revision,remote,remoteLink)
                    } }
                    if (session.mode == ConnectionMode.LOCAL_WIFI && policy.third == ConnectionMode.HOTSPOT) { session.mode = ConnectionMode.HOTSPOT;session.link.updateNetworkMode(ConnectionMode.HOTSPOT) }
                    session.modeNegotiated = true
                    if (policy.first >= peer.remoteRevision) dao.savePeer(peer.copy(remoteMode = policy.second.name, remoteRevision = policy.first))
                    wakeQueue(true)
                }
                PacketKind.CAPABILITIES -> {
                    requireSession(session,incoming)
                    val expected = proof(session,incoming.identity,session.hello?.nonce ?: throw MeshFailure("HELLO_REQUIRED"))
                    with(Wire) { decode(incoming.payload) {
                        if(!blob(32).contentEquals(expected)) throw MeshFailure("INVALID_SESSION")
                        val revision = readLong(); val mask = readInt()
                        val allowed = ConnectionMode.localModes.fold(0) { bits, mode -> bits or (1 shl mode.ordinal) }
                        if(revision < 0 || mask and allowed.inv() != 0) throw MeshFailure("INVALID_CAPABILITIES")
                        if(revision >= session.capabilityRevision) {
                            session.capabilityRevision = revision
                            session.remoteModes = ConnectionMode.localModes.filter { mask and (1 shl it.ordinal) != 0 }.toSet()
                        }
                    } }
                }
                PacketKind.NETWORK_INVITE -> {
                    requireSession(session,incoming)
                    if(dao.peer(incoming.sender)?.trust != "TRUSTED" || incoming.expiresAt - incoming.createdAt > 120_000) throw MeshFailure("PEER_NOT_TRUSTED")
                    val context = "ghostnet.network.invite.v1:${incoming.id}:${incoming.sender}:${incoming.recipient}".toByteArray()
                    val data = crypto.decrypt(incoming.payload,context)
                    if(data.size > 1000) throw MeshFailure("INVALID_NETWORK_INVITE")
                    onNetworkInvite(incoming.sender,Wire.utf8(data))
                }
                PacketKind.PING, PacketKind.PONG -> {
                    requireSession(session,incoming)
                    if(incoming.expiresAt - incoming.createdAt > 30_000) throw MeshFailure("INVALID_HEARTBEAT")
                    val transcript = proof(session,incoming.identity,session.hello?.nonce ?: throw MeshFailure("HELLO_REQUIRED"))
                    if(incoming.kind == PacketKind.PING) {
                        if(!incoming.payload.contentEquals(transcript)) throw MeshFailure("INVALID_HEARTBEAT")
                        session.lastEvidenceAt = monotonicClock()
                        queueControl(session,packet(PacketKind.PONG,incoming.sender,transcript + incoming.id.toByteArray(),30_000).encoded())
                    } else {
                        if(session.pendingProbe.isEmpty() || !incoming.payload.contentEquals(transcript + session.pendingProbe.toByteArray())) throw MeshFailure("INVALID_HEARTBEAT")
                        session.lastEvidenceAt = monotonicClock();session.pendingProbe = ""
                    }
                }
                else -> { if (!session.authenticated) throw MeshFailure("HANDSHAKE_REQUIRED"); routed(session, incoming) }
            }
            lastExchangeAt[session.link.transport] = clock()
            publish()
        } catch (e: MeshFailure) {
            if (e.code in listOf("IDENTITY_CHANGED", "SELF_CONNECTION")) { sessions.remove(link.id); link.close() }
            reject(e.code); publish()
        }
        catch (_: java.security.GeneralSecurityException) { reject("CRYPTO_REJECTED"); publish() }
        catch (_: java.io.IOException) { reject("STORAGE_OR_LINK_FAILURE"); publish("STORAGE_FAILURE") }
    } }

    private suspend fun proof(session: Session, peer: PublicIdentity, remoteNonce: ByteArray): ByteArray {
        val own = ownIdentity()
        val parts = if (own.publicIdHex() < peer.publicIdHex()) own.encoded() + peer.encoded() + session.nonce + remoteNonce else peer.encoded() + own.encoded() + remoteNonce + session.nonce
        return Wire.hash("ghostnet.handshake.v2".toByteArray() + parts)
    }
    private suspend fun comparison(session: Session): String = Wire.hex(proof(session, session.peer ?: throw MeshFailure("HELLO_REQUIRED"), session.hello?.nonce ?: throw MeshFailure("HELLO_REQUIRED"))).take(32).uppercase().chunked(4).joinToString(" ")
    private suspend fun trustProof(session: Session, yes: Boolean): ByteArray = proof(session, session.peer ?: throw MeshFailure("HELLO_REQUIRED"), session.hello?.nonce ?: throw MeshFailure("HELLO_REQUIRED")) + byteArrayOf(if (yes) 1 else 0)
    private fun peerSessions(peerId: String): List<Session> = sessions.values.filter { it.authenticated && it.peer?.publicIdHex() == peerId }
    /** Signed live-session probes detect half-open sockets without treating an enabled radio as presence. */
    public suspend fun checkConnections() { mutex.withLock {
        load()
        val now = monotonicClock()
        val live = sessions.values.filter { it.authenticated && it.modeNegotiated }.toList()
        val expired = live.filter {
            val deadline = if(it.mode in setOf(ConnectionMode.BLE,ConnectionMode.BLUETOOTH_CLASSIC)) 45_000 else 20_000
            now - it.lastEvidenceAt > deadline
        }
        for(session in expired) { sessions.remove(session.link.id);session.link.close() }
        if(expired.isNotEmpty()) wakeQueue(true)
        for(session in live.filter { sessions[it.link.id] === it && now-it.lastProbeAt >= 5_000 && it.pendingProbe.isEmpty() }) {
            val remote = session.peer ?: continue
            val outgoing = packet(PacketKind.PING,remote.publicIdHex(),proof(session,remote,session.hello?.nonce ?: continue),30_000)
            session.lastProbeAt = now;session.pendingProbe = outgoing.id
            queueControl(session,outgoing.encoded())
        }
        publish()
    } }
    private fun pairingSession(peerId: String): Session? = peerSessions(peerId).minByOrNull { it.mode.priority }
    private suspend fun sendConsent(session: Session, record: MeshPeerRecord) {
        val kind = if (record.verifiedLocal) PacketKind.TRUST else PacketKind.CONTACT
        queueControl(session,packet(kind, record.id, trustProof(session, record.confirmedLocal), 120_000).encoded())
    }
    private fun enabledModes(): Set<ConnectionMode> = settings.enabledModes.split(',').mapNotNull { name -> ConnectionMode.localModes.firstOrNull { it.name == name } }.toSet()
    public suspend fun enabledConnectionModes(): Set<ConnectionMode> = mutex.withLock { load();enabledModes() }
    private suspend fun capabilities(session: Session): ByteArray {
        val transcript = proof(session,session.peer ?: throw MeshFailure("HELLO_REQUIRED"),session.hello?.nonce ?: throw MeshFailure("HELLO_REQUIRED"))
        val mask = enabledModes().fold(0) { bits, mode -> bits or (1 shl mode.ordinal) }
        return packet(PacketKind.CAPABILITIES,session.peer!!.publicIdHex(),with(Wire) { encode { blob(transcript,32);writeLong(settings.enabledModesRevision);writeInt(mask) } },120_000).encoded()
    }
    private suspend fun sendCapabilities(session: Session) { queueControl(session,capabilities(session)) }
    public suspend fun configureEnabledModes(modes: Set<ConnectionMode>) { mutex.withLock {
        load()
        val value = modes.filter { it in ConnectionMode.localModes }.sortedBy { it.ordinal }.joinToString(",") { it.name }
        if(settings.enabledModes == value) return@withLock
        settings = settings.copy(enabledModes = value,enabledModesRevision = settings.enabledModesRevision+1)
        dao.saveSettings(settings);publish()
        sessions.values.filter { it.authenticated }.forEach { queueControl(it,capabilities(it)) }
    } }
    private suspend fun policyPacket(session: Session, record: MeshPeerRecord): ByteArray {
        val transcript = proof(session, session.peer ?: throw MeshFailure("HELLO_REQUIRED"), session.hello?.nonce ?: throw MeshFailure("HELLO_REQUIRED"))
        val payload = with(Wire) { encode { blob(transcript,32); writeLong(record.connectionRevision); text(record.connectionMode,24); text(session.mode.name,24) } }
        return packet(PacketKind.LINK_POLICY, record.id, payload,120_000).encoded()
    }
    private suspend fun sendPolicy(session: Session, record: MeshPeerRecord) {
        queueControl(session,policyPacket(session,record),record.connectionRevision)
    }
    public suspend fun setConnectionMode(peerId: String, value: String): MeshSnapshot = mutex.withLock {
        val mode = ConnectionMode.parse(value)
        if(mode == ConnectionMode.INTERNET) throw MeshFailure("INVALID_CONNECTION_MODE")
        val peer = dao.peer(peerId) ?: throw MeshFailure("UNKNOWN_PEER")
        val live = peerSessions(peerId)
        if(mode != ConnectionMode.AUTO && live.none { it.mode == mode && it.modeNegotiated }) throw MeshFailure("CONNECTION_UNAVAILABLE")
        val updated = peer.copy(connectionMode = mode.name,connectionRevision = peer.connectionRevision+1)
        dao.savePeer(updated)
        live.forEach { queueControl(it,policyPacket(it,updated),updated.connectionRevision) }
        publish()
    }
    /** Mutual signed consent records a known contact; it does not claim out-of-band verification. */
    public suspend fun connectContact(peerId: String, accept: Boolean): MeshSnapshot = mutex.withLock {
        load()
        val session = pairingSession(peerId)
        if (accept && session == null) throw MeshFailure("PEER_DISCONNECTED")
        val peer = dao.peer(peerId) ?: throw MeshFailure("UNKNOWN_PEER")
        val updated = peer.copy(confirmedLocal = accept, confirmedRemote = accept && peer.confirmedRemote,
            verifiedLocal = accept && peer.verifiedLocal, verifiedRemote = accept && peer.verifiedRemote,
            trust = if (!accept) "BLOCKED" else if (peer.confirmedRemote) "TRUSTED" else "UNVERIFIED")
        dao.savePeer(updated)
        if (!accept) dao.queue().filter { it.own && it.recipient == peerId }.forEach { dao.messageState(it.id,"FAILED"); dao.removeQueue(it.id,it.sender) }
        if (session != null) sendConsent(session,updated)
        wakeQueue(); publish()
    }
    private suspend fun requireSession(session: Session, packet: MeshPacket) {
        if (!session.authenticated || session.peer != packet.identity || packet.recipient != ownIdentity().publicIdHex()) throw MeshFailure("INVALID_SESSION")
    }
    public suspend fun confirm(peerId: String, code: String, accept: Boolean): MeshSnapshot = mutex.withLock {
        load()
        val session = pairingSession(peerId)
        if (accept && session == null) throw MeshFailure("PEER_DISCONNECTED")
        if (accept && session != null && code != comparison(session)) throw MeshFailure("COMPARISON_CHANGED")
        val peer = dao.peer(peerId) ?: throw MeshFailure("UNKNOWN_PEER")
        val updated = peer.copy(confirmedLocal = accept, confirmedRemote = accept && peer.confirmedRemote, verifiedLocal = accept, verifiedRemote = accept && peer.verifiedRemote)
        dao.savePeer(updated.copy(trust = if (!accept) "BLOCKED" else if (updated.confirmedRemote) "TRUSTED" else "UNVERIFIED"))
        if (!accept) dao.queue().filter { it.own && it.recipient == peerId }.forEach { dao.messageState(it.id,"FAILED"); dao.removeQueue(it.id,it.sender) }
        if (session != null) sendConsent(session,updated)
        wakeQueue(); publish()
    }
    public suspend fun pairingPayload(peerId: String): String = mutex.withLock {
        val session = pairingSession(peerId) ?: throw MeshFailure("PEER_DISCONNECTED")
        val own = ownIdentity()
        val content = with(Wire) { encode { blob(own.encoded(), 65); blob(session.nonce, 32); writeLong(clock() + 120_000) } }
        "ghostnet://pair/v2/" + Base64.getUrlEncoder().withoutPadding().encodeToString(content)
    }
    public suspend fun verifyPairingPayload(peerId: String, payload: String): String = mutex.withLock {
        if (payload.length > 400 || !payload.startsWith("ghostnet://pair/v2/")) throw MeshFailure("INVALID_PAIRING_QR")
        val session = pairingSession(peerId) ?: throw MeshFailure("PEER_DISCONNECTED")
        val bytes = try { Base64.getUrlDecoder().decode(payload.removePrefix("ghostnet://pair/v2/")) } catch (_: IllegalArgumentException) { throw MeshFailure("INVALID_PAIRING_QR") }
        val challengeId = Wire.hex(Wire.hash(bytes))
        if (challengeId in scannedChallenges) throw MeshFailure("PAIRING_QR_ALREADY_USED")
        with(Wire) { decode(bytes) {
            val id = PublicIdentity.decode(blob(65)); val nonce = blob(32); val expires = readLong()
            if (id != session.peer || !nonce.contentEquals(session.hello?.nonce) || expires <= clock() || expires > clock() + 180_000) throw MeshFailure("PAIRING_QR_MISMATCH")
        } }
        if (scannedChallenges.size >= 128) scannedChallenges.remove(scannedChallenges.first())
        scannedChallenges.add(challengeId)
        comparison(session)
    }
    public suspend fun sendText(peerId: String, text: String): MeshSnapshot = mutex.withLock {
        load()
        val body = text.toByteArray(Charsets.UTF_8)
        if (text.isBlank() || body.size > 1000) throw MeshFailure("MESSAGE_TOO_LONG")
        val peer = dao.peer(peerId)?.takeIf { it.trust == "TRUSTED" } ?: throw MeshFailure("PEER_NOT_TRUSTED")
        if (dao.pending(peerId) >= 100) throw MeshFailure("CONVERSATION_FULL")
        val target = PublicIdentity.decode(peer.identity) ?: throw MeshFailure("INVALID_IDENTITY")
        val id = newId(); val own = ownIdentity().publicIdHex()
        val context = messageContext(id, own, peerId)
        val outgoing = packet(PacketKind.DATA, peerId, PublicCrypto.encrypt(target, body, context), id = id)
        val record = MeshMessageRecord("$own:$id", id, peerId, own, peerId, crypto.sealLocal(body, id.toByteArray()), outgoing.createdAt, outgoing.expiresAt, true, "QUEUED")
        if (dao.queue().size >= 1000 || dao.seenCount() >= 10_000) throw MeshFailure("QUEUE_FULL")
        dao.send(record, queueRecord(outgoing, own = true))
        plaintextCache[record.key] = text
        wakeQueue(); publish()
    }
    public suspend fun resend(id: String): MeshSnapshot {
        val prior = mutex.withLock { dao.outgoing(id)?.takeIf { it.state in listOf("FAILED", "EXPIRED") } ?: throw MeshFailure("MESSAGE_NOT_RETRYABLE") }
        return sendText(prior.conversation, Wire.utf8(crypto.openLocal(prior.body, prior.id.toByteArray())))
    }
    public suspend fun broadcast(text: String): MeshSnapshot = mutex.withLock {
        load()
        if (text.isBlank() || text.toByteArray(Charsets.UTF_8).size > 280) throw MeshFailure("BROADCAST_TOO_LONG")
        if (broadcastWait() > 0) throw MeshFailure("BROADCAST_RATE_LIMITED")
        if (dao.queue().size >= 1000 || dao.seenCount() >= 10_000) throw MeshFailure("QUEUE_FULL")
        val now = clock()
        val outgoing = packet(PacketKind.EMERGENCY, "", text.toByteArray(Charsets.UTF_8), 3_600_000, 4)
        val record = MeshMessageRecord("${outgoing.sender}:${outgoing.id}", outgoing.id, "emergency", outgoing.sender, "", crypto.sealLocal(outgoing.payload, outgoing.id.toByteArray()), now, outgoing.expiresAt, true, "QUEUED", true)
        dao.send(record, queueRecord(outgoing, own = true))
        settings = settings.copy(lastBroadcastAt = now, broadcastWindow = if (now - settings.broadcastWindow >= 3_600_000) now else settings.broadcastWindow, broadcastCount = if (now - settings.broadcastWindow >= 3_600_000) 1 else settings.broadcastCount + 1)
        dao.saveSettings(settings)
        wakeQueue(); publish()
    }
    public suspend fun configure(relay: Boolean, mute: Boolean, background: Boolean): MeshSnapshot = mutex.withLock {
        load(); settings = settings.copy(relayEnabled = relay, emergencyMuted = mute, backgroundEnabled = background); dao.saveSettings(settings); wakeQueue(); publish()
    }
    public suspend fun inviteToNetwork(peerId: String, payload: String) { val outgoing = mutex.withLock {
        if(payload.toByteArray().size > 1000) throw MeshFailure("INVALID_NETWORK_INVITE")
        val peer = dao.peer(peerId)?.takeIf { it.trust == "TRUSTED" } ?: throw MeshFailure("PEER_NOT_TRUSTED")
        val selected = selectedMode(peer) ?: throw MeshFailure("PEER_DISCONNECTED")
        val session = peerSessions(peerId).firstOrNull { it.mode == selected } ?: throw MeshFailure("PEER_DISCONNECTED")
        val target = PublicIdentity.decode(peer.identity) ?: throw MeshFailure("INVALID_IDENTITY")
        val id = newId();val own = ownIdentity().publicIdHex()
        val context = "ghostnet.network.invite.v1:$id:$own:$peerId".toByteArray()
        session to packet(PacketKind.NETWORK_INVITE,peerId,PublicCrypto.encrypt(target,payload.toByteArray(),context),120_000,id = id).encoded()
    }; outgoing.first.link.send(outgoing.second) }
    private fun selectedMode(peer: MeshPeerRecord): ConnectionMode? = ConnectionPolicy.select(
        peerSessions(peer.id).filter { it.modeNegotiated && it.policySentRevision >= peer.connectionRevision }.map { it.mode }.toSet(),
        ConnectionMode.parse(peer.connectionMode), ConnectionMode.parse(peer.remoteMode),
    )
    private suspend fun targetsFor(queued: MeshQueueRecord): List<Session> {
        if (queued.own && queued.recipient.isNotEmpty()) {
            val peer = dao.peer(queued.recipient)
            if (peer != null) {
                val mode = selectedMode(peer)
                if (mode != null) return peerSessions(peer.id).filter { it.mode == mode }.take(1)
                if (peer.connectionMode != "AUTO" || peer.remoteMode != "AUTO") return emptyList()
            }
        }
        return sessions.values.filter { it.authenticated && RoutingPolicy.eligible(it.peer?.publicIdHex() ?: "",queued.originLinkPeer,dao.peer(it.peer?.publicIdHex() ?: "")?.trust == "BLOCKED") }
            .groupBy { it.peer?.publicIdHex() }.values.map { group -> group.minBy { it.mode.priority } }
    }
    private fun broadcastWait(): Long {
        val minute = if (settings.lastBroadcastAt == 0L) 0 else (settings.lastBroadcastAt + 300_000 - clock()).coerceAtLeast(0)
        val hour = if (settings.broadcastCount >= 5) (settings.broadcastWindow + 3_600_000 - clock()).coerceAtLeast(0) else 0
        return maxOf(minute, hour)
    }

    private suspend fun routed(session: Session, packet: MeshPacket) {
        val own = ownIdentity().publicIdHex()
        if (packet.sender == own) throw MeshFailure("OWN_PACKET_LOOP")
        val directPeer = session.peer?.publicIdHex() ?: throw MeshFailure("HANDSHAKE_REQUIRED")
        if (dao.peer(directPeer)?.trust == "BLOCKED" || dao.peer(packet.sender)?.trust == "BLOCKED") throw MeshFailure("PEER_BLOCKED")
        val key = "${packet.sender}:${packet.id}"
        if (packet.recipient == own && packet.kind in listOf(PacketKind.DATA, PacketKind.RECEIPT)) {
            val peer = dao.peer(packet.sender)
            if (peer != null && (peer.connectionMode != "AUTO" || peer.remoteMode != "AUTO")) {
                if (directPeer != packet.sender || selectedMode(peer) != session.mode) throw MeshFailure("CONNECTION_MODE_REQUIRED")
            }
        }
        if (packet.kind == PacketKind.RELAY_ACK) {
            requireSession(session, packet)
            val ack = Wire.utf8(packet.payload).split(':')
            val queued = dao.queue().firstOrNull { it.own && it.sender == own && it.id == ack.firstOrNull() } ?: return
            if (ack.size != 2 || ack[1] != Wire.hex(Wire.hash(queued.packet))) throw MeshFailure("INVALID_RELAY_ACK")
            if (directPeer !in (sentTo[queued.key] ?: emptySet())) throw MeshFailure("UNSOLICITED_RELAY_ACK")
            if (dao.peer(directPeer)?.trust != "TRUSTED") throw MeshFailure("UNTRUSTED_RELAY")
            dao.messageState(queued.id, "RELAYED"); return
        }
        if (packet.kind !in listOf(PacketKind.DATA, PacketKind.RECEIPT, PacketKind.EMERGENCY)) throw MeshFailure("INVALID_TYPE")
        if (dao.seen(key) != null) {
            duplicates++
            dao.receipt(key)?.let { receipt -> dao.saveQueue(receipt.copy(nextRetryAt = clock()));wakeQueue() }
            if (packet.kind == PacketKind.DATA && packet.recipient != own && dao.queue().any { it.key == key }) {
                queueControl(session,this.packet(PacketKind.RELAY_ACK, directPeer, "${packet.id}:${Wire.hex(Wire.hash(packet.encoded()))}".toByteArray(), 120_000).encoded())
            }
            return
        }
        if (dao.seenCount() >= 10_000) throw MeshFailure("SEEN_TABLE_FULL")
        if (dao.queue().size >= 1000 || dao.queue().count { it.sender == packet.sender } >= 100) throw MeshFailure("QUEUE_FULL")
        if (packet.kind == PacketKind.EMERGENCY) {
            if (settings.emergencyMuted) throw MeshFailure("EMERGENCY_MUTED")
            if (packet.payload.size > 280 || !allowRate("emergency:${packet.sender}", 1, 300_000) || !allowRate("emergency:global", 20, 60_000)) throw MeshFailure("BROADCAST_RATE_LIMITED")
            val body = Wire.utf8(packet.payload)
            if (body.isBlank()) throw MeshFailure("EMPTY_BROADCAST")
            val record = MeshMessageRecord(key, packet.id, "emergency", packet.sender, "", crypto.sealLocal(packet.payload, packet.id.toByteArray()), packet.createdAt, packet.expiresAt, false, "RECEIVED", true)
            dao.receive(MeshSeenRecord(key, packet.expiresAt), record, if (settings.relayEnabled && packet.hops < packet.hopLimit) queueRecord(packet.copy(hops = packet.hops + 1), directPeer) else null)
            received++; wakeQueue(); return
        }
        if (packet.recipient != own) {
            RoutingPolicy.rejection(packet, settings.relayEnabled, dao.peer(packet.sender)?.trust == "TRUSTED", dao.peer(packet.recipient)?.trust == "TRUSTED")?.let { throw MeshFailure(it) }
            dao.receive(MeshSeenRecord(key, packet.expiresAt), null, queueRecord(packet.copy(hops = packet.hops + 1), directPeer))
            queueControl(session,packet(PacketKind.RELAY_ACK, directPeer, "${packet.id}:${Wire.hex(Wire.hash(packet.encoded()))}".toByteArray(), 120_000).encoded())
            relayed++; wakeQueue(); return
        }
        if (dao.peer(packet.sender)?.trust != "TRUSTED") throw MeshFailure("PEER_NOT_TRUSTED")
        if (packet.kind == PacketKind.RECEIPT) {
            val originalId = Wire.utf8(packet.payload)
            val original = dao.outgoing(originalId) ?: throw MeshFailure("UNKNOWN_RECEIPT")
            if (original.recipient != packet.sender) throw MeshFailure("FORGED_RECEIPT")
            dao.receive(MeshSeenRecord(key, packet.expiresAt), null, null)
            dao.messageState(originalId, "DELIVERED"); dao.removeQueue(originalId, own); return
        }
        val body = crypto.decrypt(packet.payload, messageContext(packet.id, packet.sender, own))
        if (body.size > 1000 || Wire.utf8(body).isBlank()) throw MeshFailure("INVALID_MESSAGE")
        val receipt = packet(PacketKind.RECEIPT, packet.sender, packet.id.toByteArray())
        val record = MeshMessageRecord(key, packet.id, packet.sender, packet.sender, own, crypto.sealLocal(body, packet.id.toByteArray()), packet.createdAt, packet.expiresAt, false, "RECEIVED", connectionMode = session.mode.name)
        dao.receive(MeshSeenRecord(key, packet.expiresAt), record, queueRecord(receipt, own = true, receiptFor = key))
        received++; wakeQueue()
    }
    private fun queueRecord(packet: MeshPacket, origin: String = "", own: Boolean = false, receiptFor: String = ""): MeshQueueRecord =
        MeshQueueRecord("${packet.sender}:${packet.id}", packet.id, packet.sender, packet.recipient, packet.encoded(), packet.expiresAt, originLinkPeer = origin, own = own, receiptFor = receiptFor)
    private fun wakeQueue(routesChanged: Boolean = false) { scope.launch {
        if(routesChanged) mutex.withLock {
            val now = clock()
            dao.queue().filter { it.nextRetryAt > now && it.expiresAt > now && !(it.receiptFor.isNotEmpty() && it.nextRetryAt >= it.expiresAt) }.forEach { dao.saveQueue(it.copy(nextRetryAt = now)) }
        }
        tick()
    } }
    public suspend fun tick() {
        if (!flushing.compareAndSet(false,true)) return
        try {
            val plans = mutex.withLock {
                load()
                val now = clock()
                sessions.values.filter { !it.authenticated && now - it.openedAt > 20_000 }.toList().forEach { sessions.remove(it.link.id); it.link.close() }
                dao.maintain(now)
                val result = mutableListOf<SendPlan>()
                val ready = dao.queue().filter { it.nextRetryAt <= now }.sortedWith(
                    compareBy<MeshQueueRecord> { if (it.receiptFor.isNotEmpty()) 0 else if (it.recipient.isEmpty()) 1 else if (it.own) 2 else 3 }.thenBy { it.expiresAt },
                )
                for (queued in ready) {
                    if (queued.own && queued.recipient.isNotEmpty() && queued.receiptFor.isEmpty() && dao.peer(queued.recipient)?.trust != "TRUSTED") {
                        dao.messageState(queued.id,"FAILED"); dao.removeQueue(queued.id,queued.sender); continue
                    }
                    if (!queued.own && !settings.relayEnabled) continue
                    if (!queued.own && queued.recipient.isEmpty() && settings.emergencyMuted) continue
                    if (queued.attempts >= 20) { if (queued.own) dao.messageState(queued.id,"FAILED"); dao.removeQueue(queued.id,queued.sender); continue }
                    val candidates = targetsFor(queued)
                    if (candidates.isEmpty()) continue
                    dao.saveQueue(queued.copy(attempts=queued.attempts+1,nextRetryAt=now+RoutingPolicy.retryDelay(queued.id,queued.attempts)))
                    result += SendPlan(queued,candidates)
                }
                sentTo.keys.retainAll(dao.queue().map { it.key }.toSet())
                publish()
                result
            }
            // Radio waits must never hold the domain mutex: users can still queue or revoke trust.
            for (plan in plans) {
                for (session in plan.targets) {
                    val eligible = mutex.withLock {
                        val exists = dao.queue().any { it.key == plan.queued.key }
                        val allowed = exists && plan.queued.expiresAt > clock() && session.authenticated && sessions[session.link.id] === session &&
                            (plan.queued.own || (settings.relayEnabled && (plan.queued.recipient.isNotEmpty() || !settings.emergencyMuted))) &&
                            dao.peer(session.peer?.publicIdHex() ?: "")?.trust != "BLOCKED" && session in targetsFor(plan.queued)
                        if (allowed) sentTo.getOrPut(plan.queued.key) { mutableSetOf() }.add(session.peer?.publicIdHex() ?: "")
                        allowed
                    }
                    if (!eligible) continue
                    try {
                        session.link.send(plan.queued.packet)
                        mutex.withLock {
                            lastExchangeAt[session.link.transport] = clock()
                            if(plan.queued.receiptFor.isNotEmpty()) {
                                // Retain the signed receipt for duplicate DATA, without continuously retransmitting it.
                                dao.receipt(plan.queued.receiptFor)?.let { cached -> dao.saveQueue(cached.copy(nextRetryAt = cached.expiresAt)) }
                            }
                            if (plan.queued.own) dao.messageMode(plan.queued.id,session.mode.name)
                            if (plan.queued.own && dao.outgoing(plan.queued.id)?.state == "QUEUED") dao.messageState(plan.queued.id,"SENT_TO_PEER")
                            publish()
                        }
                    } catch (_: java.io.IOException) { session.link.close(); mutex.withLock { sessions.remove(session.link.id); publish() } }
                }
            }
        } catch(e:MeshFailure) { mutex.withLock { reject(e.code); publish() } }
        catch(_:java.io.IOException) { reportFailure("STORAGE_FAILURE") }
        finally { flushing.set(false) }
    }
    public suspend fun reset() { mutex.withLock { sessions.values.forEach { it.link.close() }; sessions.clear(); dao.reset(); plaintextCache.clear(); sentTo.clear(); scannedChallenges.clear(); rate.clear(); rejectionCounts.clear(); lastExchangeAt.clear(); duplicates = 0; relayed = 0; received = 0; rejected = 0; rejection = ""; loaded = false; mutableState.value = MeshSnapshot() } }
    public suspend fun cleanup() { mutex.withLock { dao.maintain(clock()) } }
    private fun allowRate(key: String, cap: Int, window: Long): Boolean {
        if (rate.size > 256) rate.entries.removeAll { clock() - it.value.first >= 300_000 }
        if (rate.size > 512 && key !in rate) return false
        val prior = rate[key]
        val count = if (prior == null || clock() - prior.first >= window) 0 else prior.second
        if (count >= cap) return false
        rate[key] = (if (count == 0) clock() else prior?.first ?: clock()) to count + 1
        return true
    }
    private fun reject(code: String) { rejected++; rejection = code; rejectionCounts[code] = (rejectionCounts[code] ?: 0) + 1 }
    private suspend fun publish(error: String = ""): MeshSnapshot {
        val peers = dao.peers().map { record ->
            val live = peerSessions(record.id)
            val selected = selectedMode(record)
            val session = pairingSession(record.id)
            val connectionState = when {
                ConnectionPolicy.conflict(ConnectionMode.parse(record.connectionMode),ConnectionMode.parse(record.remoteMode)) -> "PREFERENCE_CONFLICT"
                selected != null -> "CONNECTED"
                live.any { it.policySentRevision < record.connectionRevision } -> "NEGOTIATING"
                record.connectionMode != "AUTO" || record.remoteMode != "AUTO" -> "WAITING_FOR_MODE"
                else -> "OFFLINE"
            }
            MeshPeerView(record.id, record.displayName, PublicIdentity.decode(record.identity)?.fingerprint() ?: "", record.trust,
                live.isNotEmpty(), selected?.label ?: "", if (session != null) comparison(session) else "", record.confirmedLocal, record.confirmedRemote,
                ConnectionMode.localModes.map { mode -> PeerConnectionView(mode.name,mode.label,live.any { it.mode == mode && it.modeNegotiated && it.policySentRevision >= record.connectionRevision }, mode in enabledModes() && mode in (live.maxByOrNull { it.capabilityRevision }?.remoteModes ?: emptySet())) },
                record.connectionMode, record.remoteMode, selected?.name ?: "", connectionState,
                record.verifiedLocal && record.verifiedRemote, live.any { it.modeNegotiated })
        }
        val messages = dao.messages().take(200).map { messageView(it) }
        while (plaintextCache.size > 200) plaintextCache.remove(plaintextCache.keys.first())
        return MeshSnapshot(peers, messages, settings.relayEnabled, settings.emergencyMuted, settings.backgroundEnabled, dao.queue().count { it.nextRetryAt < it.expiresAt }, relayed, received, rejected, rejection, (broadcastWait() / 1000).toInt(), error, true).also { mutableState.value = it }
    }
    private fun messageView(record: MeshMessageRecord): MeshMessageView {
        val body = plaintextCache.getOrPut(record.key) { try { Wire.utf8(crypto.openLocal(record.body, record.id.toByteArray())) } catch (_: java.security.GeneralSecurityException) { "[Message keys unavailable]" } }
        return MeshMessageView(record.id, record.conversation, record.sender, body, record.createdAt, record.outgoing, record.state, record.emergency, record.connectionMode)
    }
    public companion object {
        public fun newId(): String = UUID.randomUUID().toString().replace("-", "")
        public fun messageContext(id: String, sender: String, recipient: String): ByteArray = "ghostnet.message.v2:$id:$sender:$recipient".toByteArray()
    }
}
