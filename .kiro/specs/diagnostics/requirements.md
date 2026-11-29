# Spec: Diagnostics (grows from Milestone 2, completed in Milestone 7)

> Historical milestone draft. The implemented protocol 2 contract is [mesh-completion](../mesh-completion/design.md), authorized by the user's 2026-11-28 pending-feature request. TDR section 13 supersedes differing protocol/storage/platform sketches here; current acceptance is tracked in tasks.md and docs/testing.md.

Status: **Draft for review. Do not implement until approved.**

## Goal

Show measured, real engine state so users and judges can see what is actually happening. No simulated values.

## Functional requirements (EARS)

| ID | Requirement |
| --- | --- |
| DIA-1 | THE SYSTEM SHALL show per-adapter availability and state read from the OS (supported, enabled, permission). |
| DIA-2 | THE SYSTEM SHALL show permission status for each permission the app uses. |
| DIA-3 | THE SYSTEM SHALL show discovery state, discovered peer count, and active connection count from `PeerManager`. |
| DIA-4 | THE SYSTEM SHALL show the timestamp of the last successful packet exchange per transport, or "none yet". |
| DIA-5 | THE SYSTEM SHALL show relay queue size and pending own-message count from storage. |
| DIA-6 | THE SYSTEM SHALL show packet rejection counters by reason (`BAD_VERSION`, `TOO_LARGE`, `EXPIRED`, `BAD_SIGNATURE`, `DUPLICATE`, `HOP_LIMIT`, `MALFORMED`, `RATE_LIMITED`, `NOT_ADDRESSED`, `QUEUE_FULL`). |
| DIA-7 | THE SYSTEM SHALL show protocol version, app version, identity state, and identity fingerprint. |
| DIA-8 | THE SYSTEM SHALL show an advertising-supported flag and BLE capabilities read from the OS. |
| DIA-9 | THE SYSTEM SHALL never show private keys, message plaintext, QR challenges, SAS inputs, or full BLE addresses. |
| DIA-10 | WHEN a value is unknown or not yet measured, THE SYSTEM SHALL display "unknown" or "none", never a placeholder number. |
| DIA-11 | THE SYSTEM SHALL provide an export of counters as plain text with no sensitive content (user-initiated share only). |
| DIA-12 | THE SYSTEM SHALL record counters in memory and persist only aggregate counts that are useful across restart, with a documented list. |

## Non-functional

Reading diagnostics does not alter engine state. Updates are event-driven, not busy polling. Counters are thread-safe.

## Security and privacy

Diagnostics output is redacted by construction: the diagnostics model is an explicit allowlist of fields. Export contains no peer display names by default.

## Interfaces

`DiagnosticsCounters` (increment API used by validators), `DiagnosticsSnapshotProvider.snapshot(): DiagnosticsSnapshot` plus `Flow`. Bridge: `getDiagnostics()`, event `DiagnosticsUpdated`.

## Acceptance criteria

1. Every displayed number traces to a named source (table in design).
2. No fake values (review check plus unit tests with fakes proving zero when nothing happened).
3. Redaction test passes.
4. Counters match injected rejection scenarios.
5. Screen shows loading, empty, and error states.

## Test plan

Unit: counters, snapshot assembly, redaction allowlist. UI: states. Device: toggle Bluetooth and permissions and observe diagnostics change.

## Open decisions

Which counters persist across restarts. Export format.
