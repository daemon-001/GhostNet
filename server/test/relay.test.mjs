import test from 'node:test';
import assert from 'node:assert/strict';
import { once } from 'node:events';
import { createHash, generateKeyPairSync, sign } from 'node:crypto';
import { WebSocket } from 'ws';
import { createRelayServer } from '../src/relay.mjs';

function identity() {
  const ed = generateKeyPairSync('ed25519');
  const x = generateKeyPairSync('x25519');
  const bytes = Buffer.concat([Buffer.from([1]), ed.publicKey.export({ format: 'der', type: 'spki' }).subarray(-32), x.publicKey.export({ format: 'der', type: 'spki' }).subarray(-32)]);
  return { bytes, id: createHash('sha256').update(bytes).digest('hex'), privateKey: ed.privateKey };
}
async function setup(t, options) {
  const relay = createRelayServer(options);
  relay.server.listen(0, '127.0.0.1'); await once(relay.server, 'listening');
  t.after(() => relay.close());
  return `ws://127.0.0.1:${relay.server.address().port}/mesh`;
}
async function client(url, keys = identity(), authenticate = true) {
  const socket = new WebSocket(url);
  const queued = []; const waits = [];
  socket.on('error', () => {});
  socket.on('message', raw => {
    const value = JSON.parse(raw.toString());
    const position = waits.findIndex(wait => wait.type === value.type);
    if (position === -1) queued.push(value);
    else { const [wait] = waits.splice(position, 1); clearTimeout(wait.timer); wait.resolve(value); }
  });
  const next = type => {
    const position = queued.findIndex(value => value.type === type);
    if (position !== -1) return Promise.resolve(queued.splice(position, 1)[0]);
    return new Promise((resolve, reject) => {
      const wait = { type, resolve, timer: setTimeout(() => { waits.splice(waits.indexOf(wait), 1); reject(new Error(`Timeout waiting for ${type}`)); }, 3000) };
      waits.push(wait);
    });
  };
  await once(socket, 'open');
  const challenge = await next('challenge');
  const signature = sign(null, Buffer.from(`ghostnet.internet.auth.v1:${challenge.nonce}:${keys.id}`), keys.privateKey).toString('base64');
  const auth = { type: 'auth', version: 1, identity: keys.bytes.toString('base64'), signature };
  const result = { socket, keys, next, auth, send: value => socket.send(JSON.stringify(value)), challenge };
  if (authenticate) { result.send(auth); result.welcome = await next('welcome'); }
  return result;
}

test('health exposes no directory or private state', async t => {
  const url = await setup(t);
  const base = url.replace('ws:', 'http:').replace('/mesh', '');
  const health = await fetch(`${base}/health`);
  assert.deepEqual(await health.json(), { ok: true, protocol: 1 });
  assert.equal((await fetch(`${base}/peers`)).status, 404);
});
test('invalid signatures and signatures replayed against a fresh challenge fail closed', async t => {
  const url = await setup(t);
  const a = await client(url, identity(), false);
  const badClosed = once(a.socket, 'close');
  a.send({ ...a.auth, signature: Buffer.alloc(64).toString('base64') });
  assert.equal((await badClosed)[0], 1008);
  const b = await client(url, a.keys, false);
  assert.notEqual(a.challenge.nonce, b.challenge.nonce);
  const replayClosed = once(b.socket, 'close'); b.send(a.auth);
  assert.equal((await replayClosed)[0], 1008);
});
test('invite links authenticated identities, forwards opaque frames and transport ACKs', async t => {
  const url = await setup(t); const a = await client(url); const b = await client(url);
  a.send({ type: 'connect', code: b.welcome.invite });
  assert.equal((await a.next('link')).peer, b.keys.id);
  assert.equal((await b.next('link')).peer, a.keys.id);
  const data = Buffer.from([0, 255, 128, 1, 37, 89]).toString('base64');
  a.send({ type: 'frame', to: b.keys.id, from: 'forged', seq: 7, data });
  assert.deepEqual(await b.next('frame'), { type: 'frame', from: a.keys.id, seq: 7, data });
  b.send({ type: 'ack', to: a.keys.id, seq: 7 });
  assert.deepEqual(await a.next('ack'), { type: 'ack', from: b.keys.id, seq: 7 });
});
test('frames cannot be routed before establishing an allowed link', async t => {
  const url = await setup(t); const a = await client(url); const b = await client(url);
  const closed = once(a.socket, 'close');
  a.send({ type: 'frame', to: b.keys.id, seq: 1, data: 'YQ==' });
  assert.equal((await closed)[0], 1008);
});
test('oversized and noncanonical frame encodings never reach the recipient', async t => {
  const url = await setup(t); const a = await client(url); const b = await client(url);
  a.send({ type: 'connect', code: b.welcome.invite }); await a.next('link'); await b.next('link');
  const closed = once(a.socket, 'close');
  a.send({ type: 'frame', to: b.keys.id, seq: 1, data: Buffer.alloc(4097).toString('base64') });
  assert.equal((await closed)[0], 1008);
  const c = await client(url); c.send({ type: 'connect', code: b.welcome.invite }); await c.next('link'); await b.next('link');
  const bad = once(c.socket, 'close'); c.send({ type: 'frame', to: b.keys.id, seq: 2, data: 'Y Q==' });
  assert.equal((await bad)[0], 1008);
});
test('disconnect removes ephemeral invite and notifies the remaining linked peer', async t => {
  const url = await setup(t); const a = await client(url); const b = await client(url);
  a.send({ type: 'connect', code: b.welcome.invite }); await a.next('link'); await b.next('link');
  const code = b.welcome.invite; const closed = once(b.socket, 'close'); b.socket.close(); await closed;
  assert.equal((await a.next('unlink')).peer, b.keys.id);
  a.send({ type: 'connect', code }); assert.equal((await a.next('error')).code, 'INVITE_NOT_FOUND');
});
test('contact refresh connects known online identities without publishing a directory', async t => {
  const url = await setup(t); const a = await client(url); const b = await client(url);
  a.send({ type: 'contacts', peers: [b.keys.id, 'a'.repeat(64)] });
  assert.equal((await a.next('link')).peer, b.keys.id);
  assert.equal((await b.next('link')).peer, a.keys.id);
});
test('connection capacity and per-client packet rates are bounded', async t => {
  const url = await setup(t, { maxClients: 2 }); const a = await client(url); await client(url);
  const extra = new WebSocket(url);extra.on('error', () => {});
  assert.equal((await once(extra, 'close'))[0], 1013);
  const closed = once(a.socket, 'close');
  for (let i = 0; i < 241; i++) a.send({ type: 'contacts', peers: [] });
  assert.equal((await closed)[0], 1008);
});
