import {
  broadcastFeed,
  senderName,
  senderTag,
  UNKNOWN_SENDER,
} from '../src/native/broadcast';
import { setupProgress, setupSteps } from '../src/native/networkSetup';
import type { MeshSnapshot } from '../src/native/mesh';
import type { DiscoverySnapshot } from '../src/native/discovery';
import {
  BLE_CONNECTION,
  IDLE_CONNECTIONS,
} from '../test-utils/connectionFixtures';

const MIRA = 'ab'.repeat(32);
const STRANGER = '9f3c' + '00'.repeat(30);

const peer = (over: Partial<MeshSnapshot['peers'][number]> = {}) => ({
  ...BLE_CONNECTION,
  id: MIRA,
  name: 'Mira',
  fingerprint: '',
  trust: 'UNVERIFIED',
  connected: true,
  transport: 'Bluetooth LE',
  comparisonCode: '',
  confirmedLocal: false,
  confirmedRemote: false,
  ...over,
});
const message = (
  id: string,
  over: Partial<MeshSnapshot['messages'][number]> = {},
) => ({
  id: id.padStart(32, '0'),
  peerId: MIRA,
  sender: MIRA,
  body: 'private words',
  createdAt: 1000,
  outgoing: false,
  state: 'RECEIVED',
  emergency: false,
  connectionMode: 'BLE',
  ...over,
});
const snapshot = (over: Partial<MeshSnapshot> = {}): MeshSnapshot => ({
  loaded: true,
  peers: [],
  messages: [],
  relayEnabled: true,
  emergencyMuted: false,
  backgroundEnabled: false,
  queued: 0,
  relayed: 0,
  received: 0,
  rejected: 0,
  rejectionCode: '',
  broadcastWaitSeconds: 0,
  errorCode: '',
  ...over,
});

describe('broadcast helpers', () => {
  test('the tag is the first four fingerprint characters in upper case', () => {
    expect(senderTag('9f3c' + '0'.repeat(60))).toBe('#9F3C');
  });

  test('names come from known peers, own messages say You, others are unknown', () => {
    const state = snapshot({ peers: [peer()] });
    expect(senderName(state, message('1', { emergency: true }))).toBe('Mira');
    expect(
      senderName(state, message('2', { emergency: true, outgoing: true })),
    ).toBe('You');
    expect(
      senderName(state, message('3', { emergency: true, sender: STRANGER })),
    ).toBe(UNKNOWN_SENDER);
  });

  test('the feed keeps only broadcasts, oldest first', () => {
    const feed = broadcastFeed(
      snapshot({
        messages: [
          message('3', { emergency: true, createdAt: 3000 }),
          message('2'),
          message('1', { emergency: true, createdAt: 1000 }),
        ],
      }),
    );
    expect(feed.map(m => m.createdAt)).toEqual([1000, 3000]);
  });
});

describe('setupSteps', () => {
  const discovery = (over: Partial<DiscoverySnapshot> = {}) =>
    ({
      state: 'DISCOVERING',
      advertising: true,
      canAdvertise: true,
      peers: [],
      remainingSeconds: 30,
      ...over,
    } as DiscoverySnapshot);
  const connections = (
    over: Partial<typeof IDLE_CONNECTIONS> = {},
    adapters: Record<
      string,
      Partial<(typeof IDLE_CONNECTIONS.adapters)[number]>
    > = {},
  ) => ({
    ...IDLE_CONNECTIONS,
    bluetoothOn: true,
    wifiOn: true,
    ...over,
    adapters: IDLE_CONNECTIONS.adapters.map(a => ({
      ...a,
      ...adapters[a.mode],
    })),
  });
  const byId = (steps: ReturnType<typeof setupSteps>, id: string) =>
    steps.find(step => step.id === id);

  test('nothing is claimed before native state arrives', () => {
    const steps = setupSteps({ connections: null, discovery: null });
    expect(steps.every(step => step.status === 'unknown')).toBe(true);
  });

  test('Wi-Fi off asks the user to open Wi-Fi settings', () => {
    const steps = setupSteps({
      connections: connections({ wifiOn: false }),
      discovery: discovery(),
    });
    expect(byId(steps, 'wifi')).toMatchObject({
      status: 'todo',
      action: 'wifi-settings',
    });
    expect(byId(steps, 'network')?.action).toBe('wifi-settings');
  });

  test('a hotspot invite offers to join it', () => {
    const steps = setupSteps({
      connections: connections({ hotspotOffers: [MIRA] }),
      discovery: discovery(),
      peer: peer(),
    });
    expect(byId(steps, 'network')).toMatchObject({
      status: 'todo',
      action: 'join-hotspot',
    });
  });

  test('a hosted hotspot offers to invite the person', () => {
    const steps = setupSteps({
      connections: connections({}, { HOTSPOT: { state: 'HOSTING' } }),
      discovery: discovery(),
      peer: peer(),
    });
    expect(byId(steps, 'network')).toMatchObject({
      status: 'todo',
      action: 'invite-hotspot',
    });
  });

  test('a joined hotspot and a live link complete the checklist', () => {
    const steps = setupSteps({
      connections: connections(
        {},
        { HOTSPOT: { state: 'JOINED', networkName: 'Ravi' } },
      ),
      discovery: discovery(),
      peer: peer(),
    });
    expect(byId(steps, 'network')?.detail).toContain('Ravi');
    expect(byId(steps, 'link')?.status).toBe('done');
    expect(steps.every(step => step.status === 'done')).toBe(true);
    expect(setupProgress(steps)).toEqual({ done: 3, total: 3 });
  });

  test('Wi-Fi steps become optional once a Bluetooth link is live', () => {
    const steps = setupSteps({
      connections: connections({ wifiOn: false }),
      discovery: discovery(),
      peer: peer(),
    });
    expect(byId(steps, 'wifi')?.optional).toBe(true);
    expect(setupProgress(steps).total).toBe(3);
  });

  test('blocked Nearby access points to app settings', () => {
    const steps = setupSteps({
      connections: connections(),
      discovery: discovery({
        state: 'PERMISSION_DENIED',
        errorCode: 'PERMISSION_BLOCKED',
      }),
    });
    expect(byId(steps, 'access')).toMatchObject({
      status: 'todo',
      action: 'app-settings',
    });
  });
});
