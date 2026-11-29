# Spec: Direct Messaging (Milestones 3 and 4)

> Historical milestone draft. The implemented protocol 2 contract is [mesh-completion](../mesh-completion/design.md), authorized by the user's 2026-11-28 pending-feature request. TDR section 13 supersedes differing protocol/storage/platform sketches here; current acceptance is tracked in tasks.md and docs/testing.md.

Status: **Draft for review. Do not implement until approved.** Depends on: device-identity, peer-discovery, message-persistence. Encryption part depends on secure-pairing.

## Goal

Send and receive text messages between two directly connected phones with persistence, honest status, and (from M4) end-to-end encryption and authentication. Relay behavior is in `mesh-routing`.

## User stories

- As a user, I send a text to a connected peer and see its real status.
- As a user, my history is still there after restarting the app.
- As a user, I never see a message marked delivered unless the recipient confirmed it.

## Functional requirements (EARS)

| ID | Requirement |
| --- | --- |
| MSG-1 | WHEN the user sends text, THE SYSTEM SHALL create a `Message` with a random 128-bit ID, state `QUEUED`, persist it, and then attempt transmission. |
| MSG-2 | THE SYSTEM SHALL cap message text at 1000 UTF-8 bytes in MVP and reject longer input with `MESSAGE_TOO_LONG`. |
| MSG-3 | WHEN a frame is written to a live connection and the transport reports completion, THE SYSTEM SHALL set `SENT_TO_PEER` only after the framer's ACK for the whole frame. |
| MSG-4 | IF the connection drops before ACK, THEN THE SYSTEM SHALL keep the message `QUEUED` and retry per policy. It SHALL NOT mark it `DELIVERED`. |
| MSG-5 | WHEN the recipient decrypts, authenticates, and stores a message, THE SYSTEM SHALL send an authenticated `DELIVERY_RECEIPT`. |
| MSG-6 | WHEN the sender receives a valid receipt for its message ID from the intended recipient, THE SYSTEM SHALL set `DELIVERED`. No other event sets `DELIVERED`. |
| MSG-7 | THE SYSTEM SHALL reject packets that are oversized, wrong version, expired, malformed, mis-addressed, or fail authentication, and count each reason. |
| MSG-8 | THE SYSTEM SHALL deduplicate by message ID so a repeated packet never creates a second visible message. |
| MSG-9 | WHEN a message passes its expiry without receipt, THE SYSTEM SHALL set `EXPIRED`. |
| MSG-10 | THE SYSTEM SHALL allow resend of a `FAILED` or `EXPIRED` message by creating a new message ID. Resend of `QUEUED` is automatic and idempotent. |
| MSG-11 | (M4) THE SYSTEM SHALL encrypt message bodies to the recipient and authenticate the sender, using Tink as in TDR-0001. The relay-visible payload SHALL contain no readable text. |
| MSG-12 | (M4) THE SYSTEM SHALL bind protocol version, sender ID, recipient ID, and message ID into the authenticated context. |
| MSG-13 | THE SYSTEM SHALL accept messages only from peers allowed by policy: in M3 (pre-pairing) from any connected peer, labelled **unauthenticated and unencrypted, experimental**; in M4 only from `TRUSTED` peers. |
| MSG-14 | THE SYSTEM SHALL NOT log message bodies, keys, or full packets. |
| MSG-15 | THE SYSTEM SHALL restore pending messages from storage after process death and continue per policy. |

## Packet schema

Versioned Protobuf (`protocol/proto/ghost_packet.proto`), starting from the blueprint's `GhostPacket`. Canonical encoding for signing is defined in design. Fields: version, message_id, sender_public_id, recipient_public_id, created_at, expires_at, hop_limit, hop_count, packet_type, encrypted_payload, authentication_data. `hop_count` is mutable by relays, so it is excluded from the signed bytes (design item).

## Limits (initial, to be measured)

Max packet 2 KB, max frame reassembly buffer 4 KB, per-peer send rate and receive rate limits, max pending per conversation 100.

## Non-functional

Message state changes are transactional with queue changes. Latency and throughput are measured and reported, not promised.

## Security and privacy

M3 is explicitly unencrypted and labelled so in UI and docs. Protocol sketch and threats in `secure-pairing` and TDR-0001. Replay protection through `SeenPacket`. Receipts are signed.

## Bridge API

`sendMessage(peerPublicId, text)`, `resendMessage(messageId)`, `getConversations()`, `getMessages(conversationId, cursor)`; events `MessageStateChanged`, `MessageReceived`. State is authoritative from Kotlin.

## Error and lifecycle cases

Disconnect mid-frame, partial writes, out-of-order chunks, duplicate chunks, ACK loss, receiver killed after persist before receipt, sender killed after persist before send, Bluetooth off during send, permission revoked.

## Acceptance criteria

1. Two phones exchange a message with internet disabled (device test).
2. After app restart history is preserved.
3. Disconnect during send does not mark delivered.
4. Duplicate packet creates one visible message.
5. Oversized, expired, wrong-version, malformed packets are rejected with tests.
6. (M4) A modified payload or signature is rejected. Relay-visible bytes contain no plaintext (test searches packet bytes).
7. Sender shows `DELIVERED` only after a verified receipt (test).

## Test plan

Unit: codec, validation matrix, dedup, state transitions, retry policy, encryption round trip, tamper tests. Integration: two engines over `FakeAdapter` with fault injection (drop, duplicate, reorder, disconnect). Device: A/B direct exchange, restart, BT off during transfer.

## Open decisions

Protobuf runtime (`protobuf-javalite` or Wire). ACK/chunk parameters after measurement. Policy for accepting unpaired senders pre-M4.
