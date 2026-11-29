# GhostNet self-hosted relay (archived)

The user removed Internet messaging on 2026-11-29. App 1.4 has no relay configuration, Internet adapter or GhostNet relay-client dependency. The following source and historical setup instructions are retained for reference; they do not describe the current app.

An optional WebSocket broker for GhostNet's Internet connection mode. Offline Bluetooth/Wi-Fi messaging works without it. This repository does not configure a public service.

## Run locally

Use Node 22.13 or later and the locked dependencies:

```powershell
cd server
npm.cmd ci --ignore-scripts
npm.cmd test
npm.cmd start
```

By default the server listens on `127.0.0.1:8787`. `HOST` and `PORT` override the bind address and port. `GET /health` returns readiness and protocol version, with no user directory. WebSocket traffic uses `/mesh`.

## Deploy with TLS

Use a host with Docker Compose, a domain pointing to that host, and inbound ports 80/443 available. Set `GHOSTNET_DOMAIN` to the domain you control, then run from this directory:

```powershell
$env:GHOSTNET_DOMAIN='relay.example.com'
docker compose up --build -d
docker compose logs --tail 50
```

The supplied Caddy service terminates TLS and proxies to the private relay container. Do not expose the unencrypted container port publicly. Configure your host firewall and check HTTPS certificate issuance before connecting phones. The Compose deployment and public certificate issuance have not been exercised in this workspace; the local server and native client exchange have.

On **both phones**, open **Nearby → Connections → Internet**, save `https://relay.example.com`, and connect. Enter the other phone's displayed invite code to find them, then use **Connect / Accept**. Codes last for that server connection and change after reconnecting. Saved contacts reconnect when both are online on the same server. A connected server alone never means a contact is online. Public releases require WSS; they reject plain HTTP/WS.

## What the broker does

- Challenges each connection with a fresh random nonce; verifies an Ed25519 signature and the hash of the supplied public identity.
- Links online clients by temporary invite code or a saved public ID; there is no public people directory.
- Forwards bounded opaque frames and transport ACKs. Only the intended recipient's signed application receipt means Delivered.
- Keeps no message history or offline queue. Queues and retry state live on phones. Restarting the broker disconnects clients and invalidates codes.
- Limits clients (64 total, 16 per source IP), links (8 per client), frames (4,096 bytes), input rate (240 messages/minute/client), and queued socket output. These prototype limits can constrain busy chats and large shared-NAT deployments.

The broker sees IP addresses, public identities, communication partners, packet size/timing and application routing metadata. Signed HELLO frames include chosen display names. Private message bodies use the existing recipient HPKE encryption before reaching the broker. A compromised broker can drop traffic and substitute first-contact identities; mutual acceptance is trust on first use, not an out-of-band identity check. Compare the full live code in contact details when stronger assurance is needed. There is no forward secrecy, anonymity or independent protocol audit. See the [threat model](../docs/threat-model.md).

Keep application and reverse-proxy logs free of request bodies, invite codes and frames. The included broker logs its listening port and does not persist private payloads. Operators remain responsible for host access, updates, TLS, monitoring and capacity. There are no administration, account recovery or abuse-management services.

## Android loopback integration check

The core instrumentation suite has an opt-in relay test using temporary in-memory Tink keys under a separate test UID. Start the server on a dedicated local port, build/install the core test APK, then use:

```powershell
adb -s <serial> reverse tcp:8787 tcp:8787
adb -s <serial> shell am instrument -w -e ghostnetRelayTestUrl ws://127.0.0.1:8787/mesh com.daemon.ghostnet.core.test/androidx.test.runner.AndroidJUnitRunner
adb -s <serial> reverse --remove tcp:8787
```

The test manifest alone allows cleartext loopback. The released app still requires WSS. This test exercises two native clients, real key possession authentication, invite resolution, encrypted frame transfer and ACK; it does not establish two-phone radio interoperability or public TLS hosting.
