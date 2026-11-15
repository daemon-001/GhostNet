# Tasks: Direct Messaging

M3 tasks (unencrypted, experimental, labelled):

- [ ] 1. Record protobuf runtime decision; add `ghost_packet.proto`, generated code build step, compatibility test. (MSG-7)
- [ ] 2. `PacketCodec` and `PacketValidator` with the full rejection matrix. (MSG-2, 7)
- [ ] 3. Message state machine with allowed transitions and illegal-transition tests. (MSG-1, 3, 4, 6, 9)
- [ ] 4. `Dedup` plus transactional receive. (MSG-8)
- [ ] 5. `BleFramer`: chunking, ACK, reassembly, size caps, timeouts. Fault-injection tests. (MSG-3, 4)
- [ ] 6. `MessageService` send/receive over `FakeAdapter` with fault injection. (MSG-1 to 10, 15)
- [ ] 7. Retry policy and restart recovery tests. (MSG-4, 15)
- [ ] 8. Bridge, conversation list and chat UI with all states. UI labels M3 as unencrypted. (MSG-13)
- [ ] 9. Two-device test: exchange, restart, disconnect during send.

M4 tasks (after secure-pairing review):

- [ ] 10. `CryptoEnvelope` with Tink, canonical signed bytes, round-trip and tamper tests. (MSG-11, 12)
- [ ] 11. `ReceiptService` with signed receipts and verification tests. (MSG-5, 6)
- [ ] 12. Enforce trusted-peer-only acceptance. (MSG-13)
- [ ] 13. Local body encryption at rest. 
- [ ] 14. Relay-visible bytes contain no plaintext test. (MSG-11)
- [ ] 15. Device test and report.
