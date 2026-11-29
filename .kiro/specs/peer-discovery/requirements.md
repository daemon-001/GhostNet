# Spec: Peer Discovery (Milestone 2)

> Historical milestone draft. The implemented protocol 2 contract is [mesh-completion](../mesh-completion/design.md), authorized by the user's 2026-11-28 pending-feature request. TDR section 13 supersedes differing protocol/storage/platform sketches here; current acceptance is tracked in tasks.md and docs/testing.md.

Status: **M2a foreground discovery implemented; full M2 incomplete.** The user authorized development continuation on 2026-11-26. Implemented slice and deviations: `../network-experience/`. GATT/HELLO, connections, and physical-radio acceptance remain open. Depends on: device-identity (READY).

## Goal

Discover nearby GhostNet devices over BLE with internet disabled, show them honestly, and report permission and adapter state. Discovery never implies trust.

## User stories

- As a user, I start and stop discovery and see which nearby devices are real, discovered right now.
- As a user, if Bluetooth is off, a permission is denied, or my phone cannot advertise, I see why and what I can do.
- As a user, I see that a discovered device is not trusted until I pair.

## Peer connection vocabulary (exact, shown in UI)

`KNOWN` (stored, not seen recently), `DISCOVERED` (seen in scan within the last N seconds), `CONNECTED` (live transport connection established and GhostNet handshake complete), `REACHABLE` (routing knows a path; M5). Only `KNOWN`, `DISCOVERED`, `CONNECTED` exist in M2.

## Functional requirements (EARS)

| ID | Requirement |
| --- | --- |
| DSC-1 | WHEN the user starts discovery, THE SYSTEM SHALL request only the permissions needed (`BLUETOOTH_SCAN`, `BLUETOOTH_ADVERTISE`, `BLUETOOTH_CONNECT`) at that moment, with an explanation. |
| DSC-2 | IF a permission is denied, THEN THE SYSTEM SHALL report `PERMISSION_DENIED` (or `PERMISSION_DENIED_PERMANENTLY`) per capability and SHALL keep unaffected capabilities working. |
| DSC-3 | THE SYSTEM SHALL read adapter state from the OS: `UNSUPPORTED`, `DISABLED`, `PERMISSION_DENIED`, `IDLE`, `SCANNING`, `ADVERTISING`, `SCANNING_AND_ADVERTISING`. |
| DSC-4 | WHEN Bluetooth is switched off or a permission is revoked during discovery, THE SYSTEM SHALL stop radio work, update state within 2 s of the OS signal, and SHALL NOT report stale peers as present. |
| DSC-5 | THE SYSTEM SHALL scan using a filter on the GhostNet service UUID. |
| DSC-6 | THE SYSTEM SHALL advertise the service UUID plus a short token as designed in `design.md`. It SHALL NOT advertise display name or the full Public ID. |
| DSC-7 | IF the device does not support BLE advertising, THEN THE SYSTEM SHALL still scan and SHALL report `ADVERTISING_UNSUPPORTED` in diagnostics. |
| DSC-8 | THE SYSTEM SHALL list only peers actually observed in scans. THE SYSTEM SHALL NOT synthesize peers, signal strength, or counts. |
| DSC-9 | THE SYSTEM SHALL mark a peer `DISCOVERED` when seen within the last 30 s (configurable) and downgrade to `KNOWN`/remove afterward. |
| DSC-10 | WHEN a stable GhostNet handshake completes on a connection, THE SYSTEM SHALL learn the peer's Public ID and display name. Until then the peer is identified only by the opaque token. |
| DSC-11 | THE SYSTEM SHALL respect Android scan throttling by limiting scan restarts and backing off. |
| DSC-12 | THE SYSTEM SHALL cap concurrent connections (default 3) and refuse extra with a counted reason. |
| DSC-13 | WHEN both devices attempt to connect to each other, THE SYSTEM SHALL keep exactly one connection by deterministic ordering of Public IDs/tokens. |
| DSC-14 | WHEN the user stops discovery, THE SYSTEM SHALL stop scanning and advertising and release GATT resources. |
| DSC-15 | THE SYSTEM SHALL NOT start discovery automatically on app launch. |
| DSC-16 | THE SYSTEM SHALL expose a `TransportAdapter` interface independent of routing and storage and ship a BLE implementation plus a fake for tests. |

## Non-functional requirements

- Discovery power use is user-controlled. Default scan mode is balanced, not low-latency. Mode choice is recorded as measured, not assumed.
- Measured and reported: time-to-first-discovery between two devices (device test).
- Foreground-only operation in M2 unless the foreground-service decision (below) is approved.

## Platform constraints

minSdk 31 permission model. `BLUETOOTH_SCAN` with `neverForLocation`. Legacy advertisement payload is tiny. BLE addresses are randomized and must not be used as identity. Scan throttling and connection limits vary per device (R-31, R-32). Emulator has no BLE: automated tests use the fake adapter, radio claims need two real phones (R-03).

## Security and privacy

Advertisement is observable by any nearby radio. The token must not reveal the Public ID or display name. Token scheme to be decided in design (rotating recommended). No tracking claims. Handshake data is untrusted until pairing. Malformed handshake frames are rejected and counted.

## Interfaces (Kotlin)

```kotlin
interface TransportAdapter {
    val transportName: String
    val state: StateFlow<AdapterState>
    val capabilities: AdapterCapabilities
    suspend fun startDiscovery()
    suspend fun stopDiscovery()
    fun observeDiscoveredPeers(): Flow<DiscoveredPeer>
    suspend fun connect(peer: TransportPeerRef): TransportConnection
}
interface TransportConnection {
    val peerRef: TransportPeerRef
    val state: StateFlow<ConnectionState>
    suspend fun send(frame: ByteArray)       // complete frame in
    fun receive(): Flow<ByteArray>           // complete frames out
    suspend fun close()
}
```

Bridge events: `AdapterStateChanged`, `PeerDiscovered`, `PeerUpdated`, `PeerLost`, `ConnectionStateChanged`, `PermissionStateChanged`. Commands: `startDiscovery`, `stopDiscovery`, `getAdapterStatus`, `requestDiscoveryPermissions`.

## Error and lifecycle cases

Bluetooth off, permission revoked, permission denied permanently, GATT status 133, scan start failure codes, app backgrounded, process death during discovery (discovery is not auto-resumed), multiple rapid start/stop, advertiser unsupported, connection cap reached.

## Acceptance criteria

1. Two physical devices with internet disabled discover each other and each shows the other as `DISCOVERED`.
2. Denied permissions show guidance and do not crash; granting later works without restart.
3. An unsupported or advertise-less device degrades gracefully and says so.
4. Turning Bluetooth off mid-discovery clears peers and shows `DISABLED`.
5. No peer appears that is not physically present (verified by turning the other device's discovery off and seeing the peer leave).
6. Reported measurements include device models, Android versions, and times. If no devices are available, acceptance is reported as **not verified**.

## Test plan

Unit: adapter state machine, token scheme, peer table aging with fake clock, connection cap, tie-break. Integration: engine with fake adapter. Device: Milestone 2 matrix (A/B discovery, permission revoke, BT toggle, background and return).

## Open decisions

Token scheme (static versus rotating, rotation interval). Foreground service versus scan-only when backgrounded (see `connectedDevice` prerequisites in TDR). Scan mode defaults after measurement.
