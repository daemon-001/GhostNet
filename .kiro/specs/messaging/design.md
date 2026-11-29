# Design: Direct Messaging

> Historical milestone draft. The implemented protocol 2 contract is [mesh-completion](../mesh-completion/design.md), authorized by the user's 2026-11-28 pending-feature request. TDR section 13 supersedes differing protocol/storage/platform sketches here; current acceptance is tracked in tasks.md and docs/testing.md.

## Components (`:ghostnet-core`, `com.daemon.ghostnet.messaging`)

- `MessageService`: send, receive, state transitions. Uses `MessageStore`, `PacketCodec`, `CryptoEnvelope`, `PeerManager`, injected `Clock`.
- `PacketCodec`: Protobuf encode/decode with size checks before decode.
- `PacketValidator`: ordered checks (size, version, structure, expiry with skew tolerance, hop limits, addressing, authentication). Returns a typed `Rejection(reason)` counted by `DiagnosticsCounters`.
- `CryptoEnvelope` (M4): `seal(plaintext, context) -> encrypted_payload + authentication_data`, `open(...)`. Wraps Tink only. Interface allows a fake for M3 and tests. M3 uses `NullEnvelope` that is marked unencrypted in code and UI.
- `ReceiptService`: creates and verifies `DELIVERY_RECEIPT` packets.
- `Dedup`: `SeenPacket` lookups inside the receive transaction.

## Send flow

1. Validate text, create `Message(QUEUED)` in one transaction (and the outgoing packet if the recipient is known).
2. If a `CONNECTED` peer matches the recipient, send frame. On ACK, transition to `SENT_TO_PEER`.
3. On failure, schedule retry using the retry policy (exponential back-off, max attempts, bounded by expiry).
4. On receipt packet: validate, match message ID and recipient, set `DELIVERED`.
5. On expiry timer: `EXPIRED` (also checked lazily at load).

## Receive flow

Frame arrives, size check, decode, validate, dedup insert and message insert in one transaction, emit `MessageReceived`, then enqueue a receipt. If dedup finds a duplicate, still re-send a receipt (idempotent) but do not create another message.

## State transitions (allowed)

`QUEUED -> SENT_TO_PEER -> DELIVERED`, `QUEUED|SENT_TO_PEER -> FAILED|EXPIRED`, `SENT_TO_PEER -> QUEUED` (connection lost before receipt, if policy allows retry), `RELAYED` added in `mesh-routing`. `DELIVERED` is terminal. Illegal transitions throw in tests and are rejected in production code with a counter.

## Framing

`BleFramer` is part of the transport adapter. Messaging sees whole frames only. Frame ACK semantics: the adapter's `send` completes after the peer's transport-level ACK.

## Signed bytes (M4)

Canonical serialization of header fields except `hop_count`, plus `encrypted_payload`. Deterministic Protobuf serialization is not guaranteed by default, so the signed input is a purpose-built canonical byte layout (documented in `docs/protocol.md`) instead of re-serialized Protobuf. Reviewed with `secure-pairing`.

## Message body at rest

Bodies are stored encrypted with a Tink AEAD key wrapped by Keystore (AAD = message ID). Needed because the sender cannot decrypt its own HPKE ciphertext. Decision recorded in TDR.

## Alternatives

Plain JSON packets rejected (size, ambiguity). Sending from the UI thread of JS rejected (architecture boundary).
