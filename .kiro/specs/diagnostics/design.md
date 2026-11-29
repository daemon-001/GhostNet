# Design: Diagnostics

> Historical milestone draft. The implemented protocol 2 contract is [mesh-completion](../mesh-completion/design.md), authorized by the user's 2026-11-28 pending-feature request. TDR section 13 supersedes differing protocol/storage/platform sketches here; current acceptance is tracked in tasks.md and docs/testing.md.

## Model

`DiagnosticsSnapshot` is an immutable data class with only allowlisted fields:

| Field | Source of truth |
| --- | --- |
| adapter states, capabilities | `AdapterRegistry` (read from OS APIs) |
| permission status | `PermissionStatusProvider` |
| discovery state, peer count, connection count | `PeerManager` |
| last packet exchange per transport | adapter-level success events recorded with the injected clock |
| relay queue count, pending own messages | Room queries |
| rejection counters by reason | `DiagnosticsCounters` (incremented by `PacketValidator` and routing) |
| protocol version, app version | constants and `BuildConfig` |
| identity state and fingerprint | `IdentityRepository` |

No field is computed from guesses. Signal strength is not shown unless the OS reports RSSI for a scan result, and then it is labelled "RSSI (dBm), indicative only".

## Components

`DiagnosticsCounters` (atomic counters by enum), `DiagnosticsSnapshotProvider` (combine flows), `DiagnosticsExporter` (plain text from the snapshot only).

## UI

Single scrollable screen with sections. Pull-free, event-driven. Each row shows value and source label. Loading, error, and "unknown" states. Accessibility labels. No graphs of fabricated activity.

## Early delivery

M2 ships adapter, permission, discovery, peer and connection sections. Later milestones add queue and rejection data as their sources appear. Sections without a source yet are omitted, not faked.

## Alternatives

Third-party analytics: forbidden (no network). Free-form log viewer: rejected (leak risk).
