# Design: Emergency Broadcast

> Historical milestone draft. The implemented protocol 2 contract is [mesh-completion](../mesh-completion/design.md), authorized by the user's 2026-11-28 pending-feature request. TDR section 13 supersedes differing protocol/storage/platform sketches here; current acceptance is tracked in tasks.md and docs/testing.md.

## Packet

`GhostPacket` with `packet_type = EMERGENCY_BROADCAST`, `recipient_public_id` empty (broadcast), payload is plaintext UTF-8 text (<= 280 bytes) wrapped in a small Protobuf message with a type tag, signature over canonical header and payload by Ed25519. `hop_limit` default 4, expiry default 1 h.

## Components

`EmergencyService` (create, rate limit, store own), `EmergencyPolicy` (limits, mute), integration with `RoutingEngine` under the `EMERGENCY` priority class with separate global and per-origin quotas so broadcasts cannot starve direct messages and vice versa.

## Storage

Table `EmergencyMessage` (v4 in the schema plan): messageId, senderId, text, receivedAt, expiresAt, signatureVerified, own. Or reuse `Message` with `packetType` and `conversationId = "EMERGENCY"`. Decide at task time; reuse is preferred to limit schema growth.

## UX

Screen: warning panel (reach and limits), text field, remaining-rate indicator, confirm sheet with explicit text. Received list is separate from chats, amber styling, "Unverified" chip, sender fingerprint, relative time, expiry.

## Failure handling

Rate-limit block shows remaining time from the injected clock. Mute stops display and relaying but still counts rejected packets in diagnostics.

## Alternatives

Encrypting broadcasts to a group key: rejected for MVP (key distribution problem). Using location for relevance: forbidden.
