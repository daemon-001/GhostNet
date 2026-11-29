---
inclusion: always
---

# GhostNet: Security

Status: **experimental prototype.** Do not describe GhostNet as production-grade secure until the cryptographic design is reviewed and tested.

## Hard rules

1. Never invent cryptography. Use Google Tink primitives only (see TDR-0001). No custom ciphers, KDFs, MACs, or nonce schemes.
2. Never log private keys, key material, plaintext bodies, QR pairing secrets, or full packets. Use the redacting logger.
3. Private key material never crosses the React Native bridge and never reaches JavaScript.
4. Never use phone number, IMEI, advertising ID, serial number, or MAC address as identity.
5. Never mark a message delivered, a peer trusted, or a transport connected without verified evidence from the OS or an authenticated packet.
6. Parse untrusted input defensively: size limits first, then decode, then validate, then act.
7. Do not silently regenerate a lost identity. A missing or undecryptable key is an explicit error state that needs user action.

## Assets

Identity private keys, trusted-peer list, message plaintext (local), relay queue contents (ciphertext), pairing challenges.

## Threats to design against

Impersonated peers, replayed packets, duplicate delivery, malformed or oversized packets, relays that drop/delay/reorder/replay, device loss and local database extraction, connection and message flooding, permission revocation and radio shutdown, clock skew and wrong system time.

## Mitigations (required, each needs a test)

| Threat | Mitigation |
| --- | --- |
| Impersonation | Mutual signed consent records a contact key using TOFU. This does not verify the person. Optional full live-code comparison on both phones establishes the separate verified-identity flag; never equate chosen names or acceptance with verification. |
| Tampering | Authenticated encryption plus signature; protocol version, sender, recipient, and message ID bound into authenticated context. |
| Replay / duplicates | Per-message random ID, `SeenPacket` table, expiry, receipts idempotent. |
| Flooding | Packet size cap, per-peer and global rate limits, bounded queues with eviction policy, connection caps. |
| Relay snooping | Relays handle opaque ciphertext only. |
| Relay dropping | Not preventable. UI never promises delivery. |
| Device loss | Keys wrapped by Android Keystore. Local bodies encrypted at rest (TDR-0001). Backup disabled for key and DB material. |
| Clock skew | Expiry uses sender-asserted times with bounded tolerance and a relay-side maximum TTL. Skew is shown in diagnostics. |
| Parser attacks | Strict length checks before allocation, bounded canonical protocol 2 binary encoding, malformed-input tests. See TDR section 13. |

## Known metadata exposure (must be documented, not hidden)

Relays can see sender and recipient public IDs, timestamps, size, hop count. Adjacent radios can observe advertisements. Rotating or hashed advertised identifiers are a design item in the peer-discovery spec. Do not claim anonymity.

## Permissions

Request at the moment the user starts the relevant feature, never at launch. Explain why. Handle "denied" and "denied permanently". Declare only what the target SDK needs, verified against official Android docs. `BLUETOOTH_SCAN` uses `neverForLocation` unless a documented need says otherwise. No location access is collected.

## Android data protection

- `android:allowBackup="false"` and data-extraction rules exclude key and database files, because Keystore keys do not restore to another device.
- Release declares the normal `INTERNET` permission for local Wi-Fi sockets. Internet messaging and the relay client were removed in app 1.4. No public endpoint, account or analytics is configured. Private bodies remain HPKE ciphertext; public reports are explicitly public. Physical-test loopback HTTP is isolated to the instrumentation APK.

- Release builds disable debuggable and verbose logging.

## Secure-development checklist per feature

- [ ] Threat considered in the feature spec
- [ ] Input limits and malformed-input tests
- [ ] No secrets in logs (log-redaction test or grep check)
- [ ] Failure mode is closed (reject), not open (accept)
- [ ] Permission denial and revocation handled
