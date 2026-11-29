# Design: Mesh Routing

> Historical milestone draft. The implemented protocol 2 contract is [mesh-completion](../mesh-completion/design.md), authorized by the user's 2026-11-28 pending-feature request. TDR section 13 supersedes differing protocol/storage/platform sketches here; current acceptance is tracked in tasks.md and docs/testing.md.

## Pure core

```
RoutingEngine(state: RoutingState, clock, config) 
  onPacket(from, bytes) -> List<Effect>
  onNeighbourConnected(peer) -> List<Effect>
  onNeighbourLost(peer) -> List<Effect>
  tick() -> List<Effect>
Effect = Send(conn, bytes) | Persist(...) | Emit(event) | Drop(reason) | Schedule(at)
```

The engine decides, an executor applies effects inside a Room transaction. Tests assert effects and resulting storage with a fake clock and `FakeAdapter` meshes.

## Algorithm (controlled flooding)

On packet: validate, then `SeenPacket` insert-if-absent. Duplicate means drop. If recipient is self, deliver. Otherwise, if relay enabled and policy allows (RTE-10), enqueue with `receivedFrom`. For each currently `CONNECTED` neighbour except `receivedFrom` and within rate limit, send with `hop_count + 1`. Remaining eligible neighbours later: `onNeighbourConnected` drains the queue. Queue entries live until expiry or until forwarded to all current neighbours and a retention window passes (store-and-forward for future neighbours is the point, so retention is until expiry, bounded by queue limits).

To prevent unlimited re-send to the same neighbour, track per-queue-entry `sentTo` neighbour set (stored as a small table or compact column, decided at task time).

## Relay-accept ack

Transport frames are already ACKed by the framer. A **relay-accept ack** is a separate small signed-by-relay message the sender uses to move `SENT_TO_PEER` to `RELAYED`. It proves a neighbour stored the packet, not that it will forward. UI wording: "Handed to a relay". Format decided at M5 start.

## Receipts

Recipient creates `DELIVERY_RECEIPT { original message_id, recipient signature }`, routed as a normal packet addressed to the original sender with its own ID and expiry. Receipt dedup uses its own message ID. Receipts for unknown messages are dropped.

## Limits

Hop limit default 5. Expiry default 24 h for direct messages (assumed), shorter for emergency. Max skew tolerance 5 min. Per-neighbour send rate and per-origin queue quota set in config, measured later.

## Retry

`nextRetryAt = now + min(cap, base * 2^n) + jitter`. Persisted. Process restart reloads schedule. WorkManager is used only for deferred cleanup. Active forwarding happens while connections are live.

## Priority

`EMERGENCY` > `RECEIPT` > `DIRECT`. Eviction follows persistence rules.

## Failure handling

Transport send failure leaves the queue entry. Storage failure aborts the effect list atomically. Unknown packet types are dropped and counted.

## Simulation harness

`SimNetwork` creates N engines with `FakeAdapter` links, configurable loss, delay, duplication, partitions. Used for property-style tests (no duplicate visible messages, no delivery before receipt, queue bounds hold). Clearly labelled as simulation and never presented as radio proof.
