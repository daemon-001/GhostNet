// Test-only loopback coordinator for the opt-in Android physical harness.
import http from 'node:http';
import { mkdirSync, writeFileSync } from 'node:fs';
const output = new URL('../build/physical-tests/', import.meta.url);
mkdirSync(output, { recursive: true });
const states = new Map();
const queues = new Map([['moto', []], ['pixel', []]]);
let sequence = 0;
http.createServer(async (request, response) => {
  response.setHeader('content-type', 'application/json');
  try {
    if (request.method === 'GET' && request.url === '/state') {
      response.end(JSON.stringify(Object.fromEntries(states))); return;
    }
    if (request.method !== 'POST') { response.writeHead(404).end('{}'); return; }
    if (request.url === '/reset') {
      states.clear();
      for (const queue of queues.values()) queue.length = 0;
      sequence = 0;
      response.end('{}'); return;
    }
    let body = '';
    for await (const chunk of request) {
      body += chunk;
      if (body.length > 32768) throw new Error('Too large');
    }
    const value = JSON.parse(body);
    const queue = queues.get(value.role);
    if (!queue) throw new Error('Invalid role');
    if (request.url === '/command') {
      const command = { ...value, sequence: ++sequence };
      queue.push(command); response.end(JSON.stringify(command)); return;
    }
    if (request.url !== '/poll') { response.writeHead(404).end('{}'); return; }
    states.set(value.role, { ...value, updatedAt: new Date().toISOString() });
    writeFileSync(new URL(`${value.role}-state.json`, output), JSON.stringify(states.get(value.role), null, 2));
    const command = queue[0];
    if (command && value.sequence >= command.sequence) queue.shift();
    response.end(JSON.stringify(queue[0] ?? { sequence: value.sequence }));
  } catch { response.writeHead(400).end('{}'); }
}).listen(17990, '127.0.0.1', () => console.log('Physical test coordinator on loopback 17990'));
