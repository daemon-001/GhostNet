# GhostNet: judging and demo preparation

## Story

When the internet disappears, nearby people still need a way to find each other. GhostNet combines Android phones, Bluetooth, Wi-Fi, local identities and encrypted store-and-forward delivery. An optional self-hosted Internet relay extends the same chat while online. The Frankenstein category fits the combination and each phone's role as client, peer and relay.

The current prototype implements chosen-name discovery, mutual pairing, encrypted private chat, signed receipts, persisted queues, relay, public reports, Wi-Fi Direct, background opt-in, and diagnostics. Direct and three-node routing have been tested through a simulated transport with real cryptography. Physical multi-phone acceptance is still required before recording a radio demonstration. Avoid pitching it as an emergency service or guaranteeing delivery.

The adaptive-connections update adds a focused chat, Connect/Accept consent, optional identity comparison and per-chat Auto/manual selection over seven adapters. For a connection-switch demo, establish two real paths between the same phones, show both online in the picker, select Bluetooth and exchange messages, then select Auto and disable its current path to observe fallback. Use packet/receipt evidence and actual mode labels. Manual conflicting choices should queue visibly. Do not imply that this physical switch has been tested merely because the policy simulation passes.

## Kiro evidence already in the repository

- `GHOSTNET_KIRO_BLUEPRINT.md`: product, architecture, milestones, and demo objective.
- `.kiro/steering/{product,architecture,security,coding-standards}.md`: persistent scope and implementation constraints.
- `.kiro/specs/*/{requirements,design,tasks}.md`: requirements and task breakdowns. Mesh-completion records protocol 2; adaptive-connections records the user's current consent, Internet, mode and chat requirements.
- `docs/decisions/TDR-0001-technical-decisions.md`: decisions, alternatives, and platform constraints.
- `docs/testing.md`: executed checks and explicit device-verification limits.

These files are evidence of configured artifacts. They do not by themselves prove a Kiro IDE/CLI/Crew session occurred. This continuation was implemented with Codex; do not attribute its execution to Kiro. In the actual Kiro workflow, record the requirement, tool/feature used, actual change, and test result. Do not invent hook executions, Crew collaboration, MCP integrations, or property-based testing. No new Kiro hook has been configured in this milestone.

## Three-minute target video, after physical acceptance

| Time | Show |
| --- | --- |
| 0:00–0:20 | State the problem and show internet disabled on three physical phones. |
| 0:20–0:45 | Ghost-guided onboarding, local identity, discovery, and the permission explanation. |
| 0:45–1:25 | Pair A/C first; then remove their direct link. Pair B with A or C. Connect A/B and B/C. Send A to C through B; show the signed receipt and relay diagnostics. |
| 1:25–1:50 | Interrupt a route, queue a message, restore the route, and observe delivery. |
| 1:50–2:25 | Show Kiro itself, a steering file, an EARS requirement, its task, the actual Kiro session, and the matching test. |
| 2:25–2:50 | Explain current limits and the community that benefits. |
| 2:50–3:00 | End with the public repository and install/test instructions. |

Before recording, verify the same build is installed on all phones, the chosen names appear, comparison codes match, and there is no direct A/C connection during the relay segment. Record an actual successful run with timestamps and devices; do not substitute test fixtures for people. The judges' guidance supplied by the user emphasizes a real problem, playful but usable interfaces, community value, and visible Kiro usage.

## Submission work still required

Select and include an open-source license, make the GitHub repository public, retain the root `.kiro` directory, publish a working APK/download URL, include Kiro in Built With, write a factual Kiro usage account, and upload the final public demo video under three minutes. Record physical-device models/Android versions and actual radio results before making radio claims. Verify the submission form and deadline against the event's official rules before submitting.
