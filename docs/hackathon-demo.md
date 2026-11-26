# GhostNet: judging and demo preparation

## Story

When the internet disappears, nearby people still need a way to find each other. GhostNet is building an offline communications network from Android phones, Bluetooth radios, local identities, and eventually encrypted store-and-forward delivery. The Frankenstein category fits the combination of technologies and the role each phone plays as client, peer, and relay.

The current prototype demonstrates identity and foreground BLE discovery. Encrypted messages and the three-phone relay are the target demonstration, not implemented claims. Avoid pitching it as an emergency service or guaranteeing delivery.

## Kiro evidence already in the repository

- `GHOSTNET_KIRO_BLUEPRINT.md`: product, architecture, milestones, and demo objective.
- `.kiro/steering/{product,architecture,security,coding-standards}.md`: persistent scope and implementation constraints.
- `.kiro/specs/*/{requirements,design,tasks}.md`: requirements and task breakdowns. The current network-experience spec records the actual implementation slice.
- `docs/decisions/TDR-0001-technical-decisions.md`: decisions, alternatives, and platform constraints.
- `docs/testing.md`: executed checks and explicit device-verification limits.

These files are evidence of configured artifacts. They do not by themselves prove a Kiro IDE/CLI/Crew session occurred. This continuation was implemented with Codex; do not attribute its execution to Kiro. In the actual Kiro workflow, record the requirement, tool/feature used, actual change, and test result. Do not invent hook executions, Crew collaboration, MCP integrations, or property-based testing. No new Kiro hook has been configured in this milestone.

## Three-minute target video, once the relay exists

| Time | Show |
| --- | --- |
| 0:00–0:20 | State the problem and show internet disabled on three physical phones. |
| 0:20–0:45 | Ghost-guided onboarding, local identity, discovery, and the permission explanation. |
| 0:45–1:25 | Pair A/B/C. Send A to C through B. Show the authenticated delivery receipt and relay diagnostics. |
| 1:25–1:50 | Interrupt a route, queue a message, restore the route, and observe delivery. |
| 1:50–2:25 | Show Kiro itself, a steering file, an EARS requirement, its task, the actual Kiro session, and the matching test. |
| 2:25–2:50 | Explain current limits and the community that benefits. |
| 2:50–3:00 | End with the public repository and install/test instructions. |

Until messaging works, demonstrate discovery honestly and say the relay is planned. The judges' guidance supplied by the user emphasizes a real problem, a playful but usable interface, community value, and visible Kiro usage.

## Submission work still required

Select and include an open-source license, make the GitHub repository public, retain the root `.kiro` directory, publish a working APK/download URL, include Kiro in Built With, write a factual Kiro usage account, and upload the final public demo video under three minutes. Record physical-device models/Android versions and actual radio results before making radio claims. Verify the submission form and deadline against the event's official rules before submitting.
