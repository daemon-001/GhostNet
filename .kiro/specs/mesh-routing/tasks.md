# Tasks: Mesh Routing (Milestone 5)

Blocked until: messaging M3/M4 complete and decision RTE-10 answered.

- [x] 1. Record RTE-10 policy in TDR (section 12). Relay-accept ack format still to record.
- [ ] 2. `RoutingEngine` pure core with effects; unit tests for dedup, hop limit, expiry, no-backward-forward. (RTE-2, 5, 7, 8, 11)
- [ ] 3. Rate limits and per-origin quotas with tests. (RTE-9)
- [ ] 4. `RelayQueue` integration with persistence bounds and eviction. (RTE-3, 9; PER-5)
- [ ] 5. Neighbour-connected drain with `sentTo` tracking. (RTE-6)
- [ ] 6. Retry schedule with persisted `nextRetryAt` and restart test. (RTE-12)
- [ ] 7. Delivery receipts via routing; tests for forged and replayed receipts. (RTE-4, 13)
- [ ] 8. Relay-accept ack and `RELAYED` state wiring. (RTE-3)
- [ ] 9. `SimNetwork` harness and partition/heal/duplicate-storm tests. (RTE-1 to 16)
- [ ] 10. Relay on/off switch in UI and bridge. (RTE-16)
- [ ] 11. Three-device test and written results (models, versions, times, success rates).
