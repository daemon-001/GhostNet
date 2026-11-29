# Tasks: Diagnostics

Current contract: `../mesh-completion/` and TDR section 13. Native mesh/discovery snapshots supply live summaries; explicit detail/export supplies a redacted measurement snapshot. Session counters reset across process restart.

- [x] OS availability, permission booleans, actual BLE discovery/advertising capabilities and Wi-Fi state.
- [x] Connected count, queue count, pending own count, protocol/core/app versions and identity state.
- [x] Session received/relayed/rejected/duplicate counters and per-reason rejection totals.
- [x] Measured last successful packet exchange by transport; null before any exchange.
- [x] Explicit allowlist excluding names, IDs, addresses, bodies, QR data and keys; native redaction/empty-measurement test.
- [x] Premium diagnostics screen, native detail refresh and user-initiated OS share export.
- [x] Existing bridge self-test call/event/error path remains available.
- [ ] Physical Bluetooth/Wi-Fi toggles and mid-session permission revocation acceptance.
