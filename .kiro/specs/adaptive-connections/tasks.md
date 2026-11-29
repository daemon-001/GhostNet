# Adaptive connection tasks

- [x] Native connection policy, simultaneous modes, preference negotiation and Room migration.
- [x] Mutual connect/accept flow with optional full identity comparison and no QR UI.
- [x] Shared Wi-Fi and hotspot adapters with permission/recovery controls (physical acceptance below).
- [x] Bluetooth Classic adapter and Android bonding flow (physical acceptance below).
- [x] Wi-Fi Aware adapter with capability gating (physical acceptance below).
- [x] Self-hosted relay, Internet adapter, configuration/invite UI and deployment instructions. Local native relay exchange passes; public deployment is operator setup.
- [x] Focused premium chat, mode picker, conversation/request list and compact composer.
- [x] Meaningful native/JS/server tests, migration tests, builds and available-device smoke tests. 60 JS, 83 JVM, 26 isolated Pixel and 8 Node tests pass; final debug/release builds and release emulator smoke pass. Details and limits in `docs/testing.md`.
- [ ] Physical multi-radio interoperability, hardware/OEM acceptance and independent protocol review (report honestly if unavailable).
