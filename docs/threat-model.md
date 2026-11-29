# GhostNet protocol 2 threat model

Status: experimental implementation, reviewed against its tests and Tink's documented primitives. No independent cryptographic audit has occurred. TDR section 14 and the adaptive-connections spec supersede mandatory code/QR pairing with mutual consent and a separate optional verified-identity state.

## Boundaries and assets

Private signing/decryption keys stay in Kotlin. Tink keysets and local message bodies use Keystore-backed AEAD; private material never crosses the React Native bridge. JavaScript receives own conversation text for display. Public identity, trust, message metadata, and bounded routing queues are held in Room. Backup and device transfer are disabled.

All seven adapters move untrusted frames. Signed HELLO carries the chosen username, public identity and random nonce. Possession proof and acceptance bind both identities and session nonces. **Connect / Accept** on both phones saves a contact key using trust on first use (TOFU). It does not verify the person. A matching name never transfers trust to another key.

For stronger assurance, both people compare the entire live 128-bit code in contact details and confirm it. The UI distinguishes **Saved contact** from **Identity verified**. Previously code-verified schema-2 contacts migrate with both verified flags preserved. QR/camera UI and its dependency have been removed; legacy protocol validation helpers remain for existing tests, without conferring automatic trust.

## Controls and limits

| Threat | Implemented control | Evidence / limit |
| --- | --- | --- |
| Name impersonation | Names are labels; live proof plus mutual consent establishes key continuity, optional full-code comparison establishes the verified state | TOFU cannot detect first-contact substitution by a malicious intermediary. Recreated identities are separate unverified peers. |
| Sender forgery / body tampering | Ed25519 signature over canonical immutable header and ciphertext; HPKE context binds version, ID, sender, recipient | Real Tink round trips, tampering, context mismatch, and unpaired-injection tests. |
| Forged delivery | Recipient-signed receipt must refer to an own message addressed to that exact identity | Wrong-trusted-peer receipt test; transport ACK and relay ACK never mean delivery. |
| Replay / duplicates | Random 128-bit packet IDs, sender-qualified seen keys, expiry, atomic receive, cached receipts | Duplicate receive and own-loop checks. Seen storage is bounded to 10,000 records; new traffic is rejected at capacity until expiry cleanup. |
| Relay snooping | Only recipient can decrypt private message bodies | Three-node real-crypto simulation. Sender, recipient, time, length, and hops remain visible. |
| Malformed frames | 4,096-byte total cap before allocation, strict UTF-8 and canonical binary parser, 2,048-byte payload cap, signature verification | Multiple-MTU chunk tests, gaps/timeouts/overflow/trailing data, malformed-input corpus. |
| Flooding | 24 core sessions plus adapter-specific caps; 64 BLE sightings; bounded candidates; 128 persisted peers; 1,000 queue records; 100 per-origin relay records; 100 own pending per conversation; 60 incoming packets/link/minute | Full queues reject new traffic and preserve pending own records. No automatic identity-based peer eviction. Resource exhaustion is still possible. |
| Public broadcast abuse | Signed reports, 280 UTF-8 bytes, one own report/5 min and five/hour persisted across restarts, one received report/origin/5 min and 20 globally/minute; mute | Unknown senders remain unverified. Public identities are cheap; these limits reduce abuse, not Sybil attacks. |
| Local file extraction | Keystore-wrapped identity keysets and AEAD-encrypted message bodies | Room migration and actual Android Keystore tests. Database metadata remains readable to an attacker with app-private file access. |
| Permission/lifecycle changes | Request at use, bounded scans, explicit stops, permission checks, background opt-in service, delayed-start cancellation | Multi-OEM revocation, Doze, and radio stress acceptance remain unverified. |

## Protocol review decisions

The comparison code is 128 bits of the SHA-256 identity/nonce transcript, shown in eight groups of four hexadecimal characters. It replaces the proposed six-digit SAS to avoid relying on a short, grindable comparison without a commit/reveal protocol. Comparison remains a user task; careless confirmation defeats it. SHA-256 is used for hashing, never as a new cipher or KDF. Tink provides Ed25519, HPKE, and AEAD.

Recipient, timestamps, hop limit, type, protocol, sender identity, ID, and ciphertext are signed. Hop count is mutable for forwarding and is bounded but is not a trustworthy proof of physical distance or of honest relaying. Relays can drop, delay, replay, or reset a mutable hop count; expiry, deduplication, quotas, and signature checks bound impact.

Packets older than expiry, with impossible/negative creation times, a lifetime over 24 hours, or creation more than two minutes in the future are rejected. Public reports expire after one hour; ordinary messages after 24 hours. Correct wall clocks are required. Clock failure can impair delivery and rate controls; diagnostics expose rejection reasons without claiming a measured clock offset.

## What this design does not promise

- No anonymity: radio observers see traffic; adjacent peers learn chosen names; relays see routing metadata. Random advertisements reduce direct public identity leakage, not radio tracking.
- No forward secrecy against later compromise of the static recipient X25519 key. There is no ratchet or cryptographic deletion guarantee.
- No guaranteed delivery, disaster-service availability, end-user authenticity beyond verified key ownership, or protection from a malicious trusted correspondent.
- No protection from a compromised/rooted phone, screenshots, malicious keyboards, shoulder surfing, or plaintext already rendered in memory.
- No automatic trust transfer based on a matching name, Bluetooth address, phone number, or recreated identity.

## Local connections and recovery (current 1.4 contract)

Per-peer mode availability comes from authenticated live sessions. Signed session-bound policy packets carry revision numbers and the requested mode; local policy delivery gates subsequent private traffic. Manual selections constrain both direct endpoints and do not relay or silently fall back. Incompatible fixed choices queue traffic. Control messages can still traverse other established links; selecting Bluetooth for a chat is not a global radio-off switch. Auto is a static transport preference, not a throughput measurement.

Signed nonce-bound heartbeats use a monotonic elapsed clock on Android and remove half-open negotiated sessions after the liveness deadline. Legacy peers without negotiation retain older liveness behavior. Brief races during radio failure or a policy change remain possible; online is recent path evidence, never a delivery guarantee.

Hotspot invitations encrypt Wi-Fi credentials for an already accepted live contact using HPKE with a separate context and short expiry. Users explicitly accept the OS network request. The host's own credentials are visible in its UI; received credentials remain native-owned. Bluetooth Classic uses Android bonding. Wi-Fi Aware's ephemeral network bootstrap is exchanged over discovery messages and is not confidential; application HPKE remains the private-message protection. LAN advertisements contain random aliases, but mDNS and network observers can still observe service activity.

Internet messaging was removed on 2026-11-29. The previous broker source is archived, and the Android app no longer includes the Internet adapter, relay URL controls or OkHttp dependency. Legacy storage columns remain for explicit schema migration; old Internet preferences migrate to Auto without deleting keys, verified contacts, message bodies or queues. The normal INTERNET permission remains necessary for local TCP sockets.

Desired local modes and their revision persist in Room schema 4. Signed nonce-bound capability packets describe enabled modes; shared-enabled and authenticated live paths are distinct. Live selection waits for the mode exchange. BLE uses random advertisement aliases to avoid opposite simultaneous dials, unique connection-attempt IDs, and creates an incoming link only on a real CCCD subscription. Radio sightings alone never establish identity.

Network ACK waits run in bounded ordered per-link control drains, outside the shared domain mutex. A stalled Wi-Fi handshake must not block a healthy BLE conversation. Transport framing, signature validation, manual-mode checks, quotas and recipient receipts still apply. One outstanding signed heartbeat per session prevents a late valid response being confused with a newer probe. Probes run at roughly five-second intervals with a 45-second Bluetooth idle deadline and a 20-second local Wi-Fi deadline; Android scheduling/network timeouts still limit how quickly a failure is observed. No instantaneous reconnection is promised.

The optional physical-test HTTP coordinator binds only loopback and is reachable through explicit ADB reverse tunnels. Its client exists only in the isolated instrumentation test APK, not the shipped app. Tests use separate identities and clearly labeled messages; production/user keys and conversations are not read or reset.

Independent protocol review, remaining radio interoperability, physical distance/roaming and OEM background tests remain acceptance work. They must not be inferred from passing simulated or loopback integration tests.
