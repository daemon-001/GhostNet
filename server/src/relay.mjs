import http from 'node:http';
import { createHash, createPublicKey, randomBytes, verify } from 'node:crypto';
import { pathToFileURL } from 'node:url';
import { WebSocket, WebSocketServer } from 'ws';

const PUBLIC_KEY_PREFIX = Buffer.from('302a300506032b6570032100', 'hex');
const ID = /^[a-f0-9]{64}$/;

function decodeBase64(value, max) {
  if (typeof value !== 'string' || value.length > Math.ceil(max / 3) * 4) throw new Error('INVALID_ENCODING');
  const bytes = Buffer.from(value, 'base64');
  if (bytes.length > max || bytes.toString('base64') !== value) throw new Error('INVALID_ENCODING');
  return bytes;
}

/** Online-only opaque packet relay. There is no message database or public contact directory. */
export function createRelayServer({ maxClients = 64, maxPerIp = 16 } = {}) {
  const online = new Map();
  const invites = new Map();
  const ipCounts = new Map();
  const server = http.createServer((request, response) => {
    if (request.method === 'GET' && request.url === '/health') {
      response.writeHead(200, { 'content-type': 'application/json', 'cache-control': 'no-store' });
      response.end('{"ok":true,"protocol":1}');
    } else { response.writeHead(404); response.end(); }
  });
  server.headersTimeout = 10_000;
  const wss = new WebSocketServer({ server, path: '/mesh', maxPayload: 8192, perMessageDeflate: false });
  const send = (socket, message) => {
    if (socket.readyState !== WebSocket.OPEN || socket.bufferedAmount > 128 * 1024) return false;
    socket.send(JSON.stringify(message)); return true;
  };
  const unlink = (socket, peerId) => {
    socket.peers.delete(peerId);
    const peer = online.get(peerId);
    peer?.peers.delete(socket.identity);
    if (peer) send(peer, { type: 'unlink', peer: socket.identity });
  };
  const connect = (socket, peerId) => {
    if (!ID.test(peerId) || peerId === socket.identity) throw new Error('INVALID_PEER');
    const peer = online.get(peerId);
    if (!peer) { send(socket, { type: 'error', code: 'PEER_OFFLINE' }); return; }
    if (socket.peers.has(peerId)) return;
    if (socket.peers.size >= 8 || peer.peers.size >= 8) throw new Error('LINK_LIMIT');
    socket.peers.add(peerId); peer.peers.add(socket.identity);
    send(peer, { type: 'link', peer: socket.identity });
    send(socket, { type: 'link', peer: peerId });
  };
  wss.on('connection', (socket, request) => {
    socket.on('error', () => {});
    const ip = request.socket.remoteAddress ?? 'unknown';
    if (wss.clients.size > maxClients || (ipCounts.get(ip) ?? 0) >= maxPerIp) {
      socket.close(1013, 'CAPACITY'); return;
    }
    ipCounts.set(ip, (ipCounts.get(ip) ?? 0) + 1);
    socket.identity = ''; socket.invite = ''; socket.peers = new Set(); socket.alive = true;
    socket.windowStart = Date.now(); socket.received = 0;
    const nonce = randomBytes(32).toString('base64');
    const deadline = setTimeout(() => { if (!socket.identity) socket.close(1008, 'AUTH_TIMEOUT'); }, 10_000);
    send(socket, { type: 'challenge', version: 1, nonce });
    socket.on('pong', () => { socket.alive = true; });
    socket.on('message', (raw, binary) => {
      try {
        if (binary || raw.length > 8192) throw new Error('INVALID_MESSAGE');
        const now = Date.now();
        if (now - socket.windowStart >= 60_000) { socket.windowStart = now; socket.received = 0; }
        if (++socket.received > 240) throw new Error('RATE_LIMITED');
        const value = JSON.parse(raw.toString('utf8'));
        if (!value || typeof value !== 'object' || Array.isArray(value)) throw new Error('INVALID_MESSAGE');
        if (!socket.identity) {
          if (value.type !== 'auth' || value.version !== 1) throw new Error('AUTH_REQUIRED');
          const identity = decodeBase64(value.identity, 65);
          const signature = decodeBase64(value.signature, 64);
          if (identity.length !== 65 || identity[0] !== 1 || signature.length !== 64) throw new Error('INVALID_IDENTITY');
          const id = createHash('sha256').update(identity).digest('hex');
          const key = createPublicKey({ key: Buffer.concat([PUBLIC_KEY_PREFIX, identity.subarray(1, 33)]), format: 'der', type: 'spki' });
          const context = Buffer.from(`ghostnet.internet.auth.v1:${nonce}:${id}`, 'utf8');
          if (!verify(null, context, key, signature)) throw new Error('AUTH_FAILED');
          const previous = online.get(id);
          if (previous) { previous.close(4001, 'SESSION_REPLACED'); for (const peer of [...previous.peers]) unlink(previous, peer); }
          socket.identity = id;
          do { socket.invite = randomBytes(6).toString('hex').toUpperCase(); } while (invites.has(socket.invite));
          online.set(id, socket); invites.set(socket.invite, id); clearTimeout(deadline);
          send(socket, { type: 'welcome', invite: socket.invite });
          return;
        }
        if (value.type === 'connect') {
          const peerId = typeof value.code === 'string' ? invites.get(value.code.replace(/\s/g, '').toUpperCase()) : value.peer;
          if (typeof peerId !== 'string') { send(socket, { type: 'error', code: 'INVITE_NOT_FOUND' }); return; }
          connect(socket, peerId); return;
        }
        if (value.type === 'contacts') {
          if (!Array.isArray(value.peers) || value.peers.length > 128 || value.peers.some(id => typeof id !== 'string' || !ID.test(id))) throw new Error('INVALID_CONTACTS');
          for (const id of value.peers) {
            if (socket.peers.size >= 8) break;
            const peer = online.get(id);
            if (peer && peer !== socket && peer.peers.size < 8) connect(socket, id);
          }
          return;
        }
        if (value.type === 'unlink') {
          if (typeof value.peer !== 'string' || !socket.peers.has(value.peer)) return;
          unlink(socket, value.peer); return;
        }
        if (value.type !== 'frame' && value.type !== 'ack') throw new Error('INVALID_TYPE');
        if (typeof value.to !== 'string' || !socket.peers.has(value.to) || !Number.isInteger(value.seq) || value.seq < 0 || value.seq > 0x7fffffff) throw new Error('INVALID_ROUTE');
        const peer = online.get(value.to);
        if (!peer) { unlink(socket, value.to); return; }
        if (value.type === 'frame') {
          const frame = decodeBase64(value.data, 4096);
          if (frame.length === 0) throw new Error('INVALID_FRAME');
          if (!send(peer, { type: 'frame', from: socket.identity, seq: value.seq, data: value.data })) send(socket, { type: 'error', code: 'PEER_BACKPRESSURE' });
        } else send(peer, { type: 'ack', from: socket.identity, seq: value.seq });
      } catch {
        socket.close(1008, 'INVALID_REQUEST');
      }
    });
    socket.on('close', () => {
      clearTimeout(deadline);
      ipCounts.set(ip, Math.max(0, (ipCounts.get(ip) ?? 1) - 1));
      if (ipCounts.get(ip) === 0) ipCounts.delete(ip);
      if (socket.identity && online.get(socket.identity) === socket) online.delete(socket.identity);
      if (socket.invite) invites.delete(socket.invite);
      for (const peer of [...socket.peers]) unlink(socket, peer);
    });
  });
  const heartbeat = setInterval(() => {
    for (const socket of wss.clients) {
      if (!socket.alive) { socket.terminate(); continue; }
      socket.alive = false; socket.ping();
    }
  }, 25_000);
  heartbeat.unref();
  return {
    server,
    close: async () => {
      clearInterval(heartbeat);
      for (const socket of wss.clients) socket.terminate();
      await new Promise(resolve => wss.close(resolve));
      await new Promise(resolve => server.close(resolve));
    },
  };
}

if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) {
  const relay = createRelayServer();
  const host = process.env.HOST ?? '127.0.0.1';
  const port = Number(process.env.PORT ?? 8787);
  if (!Number.isInteger(port) || port < 1 || port > 65535) throw new Error('INVALID_PORT');
  relay.server.listen(port, host, () => console.info(`GhostNet relay listening on port ${port}`));
  for (const signal of ['SIGINT', 'SIGTERM']) process.once(signal, () => { relay.close().then(() => process.exit(0)); });
}
