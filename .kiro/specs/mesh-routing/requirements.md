# Spec: Mesh Routing and Store-and-Forward (Milestone 5)

> Historical milestone draft. The implemented protocol 2 contract is [mesh-completion](../mesh-completion/design.md), authorized by the user's 2026-11-28 pending-feature request. TDR section 13 supersedes differing protocol/storage/platform sketches here; current acceptance is tracked in tasks.md and docs/testing.md.

Status: **Draft for review. Do not implement until approved.** Depends on: messaging, secure-pairing, message-persistence.

## Goal

A phone B relays opaque packets between A and C when A and C cannot talk directly. Conservative controlled flooding with TTL, hop limit, dedup, and rate limits. No claim of optimal routing or guaranteed delivery.

## Functional requirements (EARS)

| ID | Requirement |
| --- | --- |
| RTE-1 | THE SYSTEM SHALL give every packet a unique random message ID, a finite expiry, and a finite hop limit (default 5, max 8). |
| RTE-2 | WHEN a packet arrives, THE SYSTEM SHALL run `PacketValidator` and drop it with a counted reason if the version, size, authentication, expiry, or hop count is invalid. |
| RTE-3 | WHEN a valid packet arrives for another recipient, THE SYSTEM SHALL record it as seen and, if the relay queue accepts it, store it and set the sender's view to `RELAYED` only after the sender receives an authenticated relay-accept ack from that neighbour. (ack scheme in design) |
| RTE-4 | WHEN a valid packet arrives addressed to this device, THE SYSTEM SHALL decrypt, store a message, and create a receipt. |
| RTE-5 | WHEN a packet is already in `SeenPacket`, THE SYSTEM SHALL not forward or store it again and SHALL not create another message. |
| RTE-6 | WHEN a new neighbour connection becomes `CONNECTED`, THE SYSTEM SHALL forward eligible queued packets to it, subject to rate limits. |
| RTE-7 | THE SYSTEM SHALL NOT forward a packet back to the connection it came from. |
| RTE-8 | WHEN forwarding, THE SYSTEM SHALL increment `hop_count` and SHALL NOT forward packets whose `hop_count >= hop_limit`. |
| RTE-9 | THE SYSTEM SHALL enforce per-neighbour send rate, per-origin quota in the relay queue, and total queue bounds (PER-5). |
| RTE-10 | **Decided (TDR-0001 section 12).** THE SYSTEM SHALL relay a direct-message packet only if its sender signature verifies against an identity the relay has paired with (`TRUSTED`), or its recipient is such an identity. THE SYSTEM SHALL relay emergency broadcasts from any valid signed identity under the stricter emergency limits. |
| RTE-11 | WHEN a packet's expiry passes, THE SYSTEM SHALL remove it from the queue and mark own messages `EXPIRED`. |
| RTE-12 | THE SYSTEM SHALL retry with exponential back-off and jitter bounded by expiry and a maximum attempt count, using stored `nextRetryAt`. |
| RTE-13 | THE SYSTEM SHALL deliver receipts back through the same relay mechanism. A lost receipt leaves the sender at `RELAYED` until expiry. |
| RTE-14 | THE SYSTEM SHALL read time only from the injected clock and tolerate clock skew within a configured bound. |
| RTE-15 | THE SYSTEM SHALL let a relay see only opaque ciphertext and routing metadata. |
| RTE-16 | THE SYSTEM SHALL let the user disable relaying (relay switch). When disabled, only own and addressed packets are handled. |

## Non-functional

Routing logic runs on `FakeAdapter` networks of arbitrary topology in JVM tests, deterministic with a seeded fake clock. Metrics measured on devices: delivery success rate over repeated trials, latency, queue size. Battery impact measured in a fixed test, not claimed.

## Security

Flooding and queue-filling DoS, replay, relay dropping/delaying/reordering, metadata exposure (R-24, R-60, R-61). Relays cannot forge receipts because they lack the recipient's signing key.

## Interfaces

`RoutingEngine.onPacket(fromConnection, bytes)`, `RoutingEngine.onNeighbourConnected(peer)`, `RoutingEngine.enqueueOwn(packet)`, `RoutingEngine.tick()`. All side effects through `RoutingEffects` (send, store, emit) so tests assert on effects.

## Acceptance criteria (device)

1. A sends to C through B while A and C cannot communicate directly (verified by disabling A-C path, documented how).
2. B cannot read plaintext (test and device inspection of B's DB).
3. Repeated packet delivery yields one chat message.
4. Sender is `DELIVERED` only after C's authenticated receipt.
5. B temporarily disconnects and later reconnects: queued packet is forwarded.
6. Hop limit and expiry rejections are shown in diagnostics.

## Test plan

Unit/simulation: dedup, hop limit, expiry, backward-forward suppression, rate and quota limits, retry schedule, eviction, partition and heal topologies, duplicate storms. Device: the 3-phone matrix from the blueprint.

## Open decisions

RTE-10 decided: pairing-gated relaying (TDR-0001 section 12). Still open: relay-accept ack format, default hop limit, queue bounds, priority classes.
