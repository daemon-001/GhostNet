# Design: Peer Discovery

> Historical milestone draft. The implemented protocol 2 contract is [mesh-completion](../mesh-completion/design.md), authorized by the user's 2026-11-28 pending-feature request. TDR section 13 supersedes differing protocol/storage/platform sketches here; current acceptance is tracked in tasks.md and docs/testing.md.

Implementation note (2026-11-26): the foreground discovery slice is documented in `../network-experience/design.md`. Its narrow `DiscoveryTransport` does not yet implement the full connection/frame adapter below. Session-scoped random aliases, service-data UUID filtering, a 60-second session limit, and foreground-only operation are the current decisions; GATT/HELLO remains planned.

## Components (`:ghostnet-core`)

- `PeerManager`: owns peer table, aging, connection cap, tie-break. Consumes `TransportAdapter`s via `AdapterRegistry`. No Android imports.
- `AdapterRegistry`: lists adapters with honest capabilities and states.
- `transport.ble.BleAdapter`: Android implementation. Sub-parts `BleScanner`, `BleAdvertiser`, `GattServerHost`, `GattClientConnection`, `BleFramer` (chunking, ACK, reassembly), `BlePermissionChecker`, `BluetoothStateReceiver`.
- `FakeAdapter`: in-memory, for tests of PeerManager and later routing.
- `PermissionStatusProvider` interface (Android impl in `:app`/core glue). Permission requests are made by the activity through the bridge. Core only reads status.

## BLE approach

- Custom 128-bit service UUID with two characteristics: `frameWrite` (write without response or with response, decided by measurement) and `frameNotify` (notify). Central writes frames to peripheral, peripheral notifies frames to central.
- Each phone runs GATT server and advertiser (if supported) plus scanner and client. Both directions are possible; only one connection is kept per peer pair.
- `BleFramer`: header (frame id, total length, chunk index, flags), chunks sized to negotiated MTU minus overhead, per-frame ACK, retransmit with timeout, bounded reassembly buffer, max frame size cap, rejects frames exceeding caps before allocating. Specifics finalized in `messaging` design; in M2 only handshake frames flow.
- GATT operations are serialized on a single queue per connection with timeouts. Failures close the `BluetoothGatt` and retry with back-off.

## Advertisement token

Advertise: service UUID plus a 6-byte token in service data. Proposed token: truncated HMAC-SHA256 of a time-bucket under a key derived from the Public ID? Not decided. The simplest safe option is a random per-session 6-byte token regenerated every start and every 15 minutes. Token is only a handle for dedup before handshake. Identity is established by the handshake. **Decision pending review.** No Public ID prefix is advertised.

## Handshake (M2 minimal)

On connect: exchange `HELLO` frame containing protocol version, Public ID, public identity, display name, nonce, and capabilities. M2 treats it as **unauthenticated claims**. Authentication arrives with pairing (M4). UI marks name as "unverified". Max frame size and field lengths enforced.

## Peer table

Keyed by identity when known, otherwise by token. Entry: first/last seen, adapter name, state, connection ref, rejection counters. Aging by injected clock. Peer list is derived only from adapter observations.

## State and events

```
AdapterState: UNSUPPORTED | DISABLED | PERMISSION_DENIED | IDLE | STARTING | ACTIVE(scanning?, advertising?) | ERROR(code)
ConnectionState: CONNECTING | HANDSHAKING | CONNECTED | CLOSING | CLOSED(reason)
```

Events are emitted from a single `SharedFlow` in `PeerManager`, bridged to JS. JS holds no discovery logic.

## Lifecycle

Discovery runs while the app is in the foreground and the user has started it. Foreground service is evaluated in a separate task with a spike on a device: it needs a declared type and matching permission on API 34+; `connectedDevice` prerequisites are satisfied by holding a Bluetooth runtime permission (TDR-0001). Persistent notification required. If not adopted, discovery stops on background and UI says so. Process death never auto-restarts discovery.

## Failure handling

Scan failure codes mapped to states. Start while already started is idempotent. Stop is always safe. Adapter errors never crash the engine.

## Alternatives

- Nearby Connections: excluded (blueprint).
- Classic Bluetooth RFCOMM: less suited to background-free discovery and more pairing friction. Not chosen.
