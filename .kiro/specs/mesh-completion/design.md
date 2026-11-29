# Mesh completion: protocol 2 design

This is the current implementation contract. TDR section 13 records changes from the earlier protobuf, short-SAS, v3 database, and WorkManager sketches. `docs/threat-model.md` records the security review and remaining limitations. The protocol has not received an independent audit.

## Authority and layers

Kotlin `MeshService` owns identity exchange, pairing, validation, encryption, trust, deduplication, queues, retries, and message state. Room v2 is persistent authority. React Native presents typed snapshots through Zustand and sends commands; no keys, database, routing, or radio implementation exists in JavaScript.

`MeshLink` is the complete-frame interface. BLE GATT and Wi-Fi Direct implement it; pure `RoutingPolicy` is tested without Android. A bounded native event channel serializes link events. The domain mutex protects state. Queue draining snapshots send plans and releases that mutex before waiting on a radio, so users can still enqueue or revoke trust during transmission. Eligibility is checked again immediately before each send.

## Discovery, names, and live proof

BLE advertisements retain random 64-bit session aliases and the existing service UUID. Scan/advertise sessions remain limited to 60 seconds with a 10-second restart guard. They are now connectable. Name and identity are exchanged in signed bounded HELLO frames, never squeezed into the legacy advertisement.

Each connection has a fresh 32-byte nonce. Signed possession proofs cover a domain-separated SHA-256 transcript, sorted by identity, containing both identities and their corresponding nonces. Both endpoints derive the same 128-bit comparison value. Signed confirmation packets bind that transcript plus a true/false confirmation. Both local and remote confirmation are needed for TRUSTED. A new identity never inherits a prior identity's trust based on its name.

QR payloads use `ghostnet://pair/v2/` with bounded public identity, nonce, and expiry. The native verifier checks the selected current peer and nonce, expiry, and prior use. QR generation produces a PNG; ZXing scans offline. Scanning does not auto-confirm trust. Manual full-code verification remains available without a camera.

If duplicate physical links connect the same identities, both endpoints choose by transport preference (Wi-Fi first) and then the shared nonce transcript. Radio addresses only identify transient OS transport handles and are not identity or persisted metadata.

## Wire and delivery

Packets use a bounded canonical length-prefixed binary encoding: magic GNP2, version 2, random ID, full public identity, recipient, creation/expiry, kind, signed hop limit, payload, signature, and mutable hop count. There is no protobuf runtime. Strict UTF-8, ID, length, version, timestamp, type, recipient, and hop checks precede domain changes. Frame max 4,096 bytes; payload max 2,048.

Private text uses Tink X25519 HPKE. Context includes domain/version, message ID, sender, and recipient. Ed25519 signs immutable header plus ciphertext. A trusted recipient verifies, decrypts, atomically persists AEAD-encrypted local text and seen marker plus receipt, then sends a signed receipt. Only the exact intended recipient can mark an outgoing message DELIVERED. State updates cannot downgrade Delivered or overwrite a relay state with a later transport ACK.

BLE uses serialized writes/indications, MTU-aware chunks, sequential reassembly, idle/absolute timeouts, and an explicit full-frame ACK. Wi-Fi uses bounded length/sequence framing over local group sockets with the same ACK distinction. ACK means complete transport transfer; signed receipt means recipient persistence.

## Relay, storage, and lifecycle

Relay accepts a private packet only if the relay trusts its sender or recipient. Public reports have separate limits. Signed relay acceptance binds the hash of the submitted packet and the current neighbor; it never substitutes for delivery. No immediate backward forwarding. Queue retries have persisted attempts/next retry, exponential delay plus jitter, a 20-attempt cap, expiry, and bounded storage. Receipts and public reports drain before ordinary data. Full queues reject new work instead of evicting pending own messages.

Room migration 1→2 adds peers, encrypted messages, seen markers, queue, and settings in one migration, preserving the existing device profile. History pages contain 100 rows with timestamp plus sender-qualified key cursors. A JobScheduler job purges expired records without radio access. Background mode is optional, non-sticky, and uses the Android connected-device service; normal backgrounding closes links. Background mode does not remove scan deadlines or force-stop/Doze limitations.

Wi-Fi Direct DNS-SD announces only a random session token and protocol version. It requires Android 13+ Nearby Wi-Fi permission, Wi-Fi, and Android's Location Mode for discovery, with no location permission or coordinate collection. Local sockets require manifest INTERNET permission; no external endpoint is configured. Wi-Fi and BLE share all identity/trust/message/relay logic.

Diagnostics export is an allowlist of versions, permission booleans, OS radio state, queue counts, session rejection counts, duplicate counts, and measured last-exchange times. Unknown times are null. Session counters are not persisted. UI language and the threat model disclose public broadcast visibility, metadata exposure, lack of forward secrecy, and unverified physical acceptance.
