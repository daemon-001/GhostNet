# Tasks

- [x] Persist local mode choices and reconcile enabled adapters on lifecycle/radio recovery.
- [x] Repair LAN discovery/reconnect, stream registration ordering and BLE setup/recovery. Includes subscription-only incoming BLE sessions, unique retry IDs, per-link control drains and idle receipt caching.
- [x] Advertise signed enabled-mode capabilities and render live/shared peer paths after negotiation.
- [x] Compact Nearby mode controls and advanced setup without entering chat.
- [x] Remove active Internet feature; migrate obsolete choices safely.
- [x] Run automated checks and two-phone exchange/fallback/recovery tests. LAN/BLE only; results in `docs/testing.md` (2026-12-01).
- [ ] Build final APKs, document exact evidence and retain unresolved hardware limits. Evidence and limits documented; normal test-signed 1.4 debug/release rebuilt with the fix; private-signed owner build not produced.
