# Tasks: Mesh Routing

Current contract: `../mesh-completion/` and TDR section 13.

- [x] Pairing-gated relay policy and signed packet-hash relay acceptance.
- [x] Pure RoutingPolicy for trust, relay disable, hop limits, no immediate backward forwarding, and backoff.
- [x] Transactional bounded queue, sender quotas, TTL/seen caps, duplicate suppression and own-loop rejection.
- [x] Neighbor drain with sent-to evidence, persisted retry schedule and blocked-peer filtering.
- [x] Intended-recipient signed receipts through relays; replay/forged-receipt tests.
- [x] Distinct RELAYED / SENT_TO_PEER / DELIVERED states and explicit native relay switch.
- [x] Three-node real-crypto simulation, partition/heal, duplicate, expiry, and relay-disabled tests.
- [ ] Physical three-phone route with no A/C direct link; record models, versions, timings, and actual success rate.
