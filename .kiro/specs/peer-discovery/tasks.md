# Tasks: Peer Discovery

Current contract: `../mesh-completion/` and TDR section 13. DiscoveryTransport handles sightings; MeshLink handles complete frames. This replaces the originally proposed generalized adapter registry.

- [x] Native permission/availability states, optional BLE hardware, neverForLocation permissions and settings recovery.
- [x] Balanced 60-second scan/advertise sessions, service-data filter, random 64-bit aliases and cooldown.
- [x] Bounded 64-sighting table, monotonic aging, actual RSSI, and alias parsing/aging tests.
- [x] Connectable GATT server/client, serialized writes/indications, MTU handling and complete-frame ACK.
- [x] Signed HELLO carries chosen names, live proof, three-connection cap, deterministic duplicate-link selection.
- [x] Native bridge/events and real Nearby names with neutral unknown state; no generated Ghost usernames.
- [x] Opt-in connected-device service, default background stop and radio/permission loss cleanup.
- [x] Optional Wi-Fi Direct discovery/selection, actual DNS-SD candidates, same MeshLink protocol and permission recovery.
- [x] Kotlin protocol tests and TS permission/denial/no-auto-scan/UI tests.
- [ ] Physical BLE/Wi-Fi discovery, GATT transfer, radio shutdown, stale callbacks, and OEM lifecycle acceptance.
