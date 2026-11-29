# Network Experience: tasks

- [x] Introduce dark violet semantic tokens, original ghost and consistent icons.
- [x] Build onboarding, four-tab shell, dashboard, nearby states, and identity editing.
- [x] Move native diagnostics behind Identity and retain self-test commands.
- [x] Implement foreground-only BLE scan/advertise and bounded peer aging.
- [x] Add manifest permissions, request-at-use flow, blocked-access settings path, and OS lifecycle cleanup.
- [x] Add validated TS snapshot/events and store concurrency guard.
- [x] Add behavior tests for permission timing/denial, malformed data, navigation, and native operations.
- [x] Run initial TS/Jest and native unit/lint/compile checks. See current results in `docs/testing.md`.
- [x] Complete and record final APK/emulator visual checks; unverified device cases remain explicit in `docs/testing.md`.
- [ ] Verify discovery on two physical Android phones with internet disabled.

Peer connection, chosen-name exchange, pairing, chat, Wi-Fi Direct, relay controls, broadcasts, and diagnostics are now implemented in `../mesh-completion/`. Physical acceptance remains explicit in the parent tasks and `docs/testing.md`.
