# Tasks

- [x] AMN-5..7: `NetworkRolePolicy` and tests (`NetworkRolePolicyTest`).
- [x] AMN-8: `NetworkOrchestrator` throttling and trusted-only filtering (`NetworkOrchestratorTest`).
- [x] AMN-3: `RadioEnablePolicy` and tests (`RadioEnablePolicyTest`); `RadioGuard` and bridge prompt.
- [x] AMN-5: `HotspotTransport` hosts and joins independently.
- [x] AMN-1, AMN-2: `autoStart`, `NetworkStatus`, removal of manual controls. Jest coverage in `App.test.tsx`.
- [x] AMN-9: password blanked in `connectionsMap`.
- [ ] Device test: two phones, one concurrent, one not. Not run.
- [ ] Device test: three phones, A to C through hub B across two hotspots. Not run.
- [ ] Device test: turn Wi-Fi and Bluetooth off while the app is open, confirm prompts and recovery. Not run.
- [ ] Measure which of the test phones report `isStaApConcurrencySupported()` and whether hosting plus joining actually works.
