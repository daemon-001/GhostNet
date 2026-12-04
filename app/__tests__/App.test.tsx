/**
 * @format
 */

import React from 'react';
import { Linking } from 'react-native';
import ReactTestRenderer from 'react-test-renderer';
import App from '../App';
import { useIdentityStore } from '../src/state/identityStore';
import { useDiscoveryStore } from '../src/state/discoveryStore';
import { useMeshStore } from '../src/state/meshStore';
import type { NativeMeshSnapshot } from '../src/native/NativeGhostNet';
import {
  BLE_CONNECTION,
  IDLE_CONNECTIONS,
} from '../test-utils/connectionFixtures';
import { useConnectionsStore } from '../src/state/connectionsStore';
import { useChatDrafts } from '../src/state/chatDrafts';

const mockNative = {
  getEngineInfo: jest.fn(),
  bridgeSelfTest: jest.fn(),
  onBridgeEvent: jest.fn(),
  getIdentity: jest.fn(),
  createIdentity: jest.fn(),
  setDisplayName: jest.fn(),
  resetIdentity: jest.fn(),
  onIdentityStateChanged: jest.fn(),
  getDiscoveryStatus: jest.fn(),
  requestDiscoveryPermissions: jest.fn(),
  startDiscovery: jest.fn(),
  stopDiscovery: jest.fn(),
  onDiscoveryStateChanged: jest.fn(),
  getMeshState: jest.fn(),
  getMessages: jest.fn(),
  onMeshStateChanged: jest.fn(),
  confirmPeer: jest.fn(),
  sendMessage: jest.fn(),
  resendMessage: jest.fn(),
  sendEmergency: jest.fn(),
  configureMesh: jest.fn(),
  createPairingQr: jest.fn(),
  scanPairingQr: jest.fn(),
  getDiagnostics: jest.fn(),
  setViewing: jest.fn(),
  getWifiState: jest.fn(),
  onWifiStateChanged: jest.fn(),
  requestWifiPermissions: jest.fn(),
  startWifiDiscovery: jest.fn(),
  connectWifiPeer: jest.fn(),
  stopWifi: jest.fn(),
  getConnectionsState: jest.fn(),
  onConnectionsStateChanged: jest.fn(),
  startConnection: jest.fn(),
  stopConnection: jest.fn(),
  setConnectionMode: jest.fn(),
  connectContact: jest.fn(),
  connectClassicPeer: jest.fn(),
  inviteToHotspot: jest.fn(),
  acceptHotspotInvite: jest.fn(),
  joinHotspot: jest.fn(),
};

jest.mock('../src/native/NativeGhostNet', () => ({
  __esModule: true,
  get default() {
    return mockNative;
  },
}));

jest.mock(
  'react-native-safe-area-context',
  () => jest.requireActual('react-native-safe-area-context/jest/mock').default,
);

const READY = {
  state: 'READY',
  deviceId: 'dev-1',
  displayName: 'Asha',
  publicIdHex: 'ab'.repeat(32),
  fingerprint: '1D8F 52D3 EC81 AC02 CD97 CB32 8152 3BE4',
  identityVersion: 1,
  createdAtEpochMs: 1_700_000_000_000,
};
const EMPTY_MESH: NativeMeshSnapshot = {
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
  errorCode: '',
  broadcastWaitSeconds: 0,
};
const PEER = {
  ...BLE_CONNECTION,
  id: 'cd'.repeat(32),
  name: 'Mira',
  fingerprint: 'ABCD '.repeat(7) + 'ABCD',
  trust: 'UNVERIFIED',
  connected: true,
  transport: 'Bluetooth LE',
  comparisonCode: '1234 '.repeat(7) + '1234',
  confirmedLocal: false,
  confirmedRemote: false,
};

type Renderer = ReactTestRenderer.ReactTestRenderer;

function text(renderer: Renderer): string {
  // React elements passed as props (for example a list footer) carry circular `_owner` fibers.
  return JSON.stringify(renderer.toJSON(), (key, value) =>
    key.startsWith('_') ? undefined : value,
  );
}

function byLabel(renderer: Renderer, label: string) {
  const nodes = renderer.root.findAll(
    n =>
      n.props.accessibilityLabel === label &&
      (typeof n.props.onPress === 'function' ||
        typeof n.props.onChangeText === 'function'),
  );
  if (nodes.length === 0) {
    throw new Error(`No element labelled ${label}`);
  }
  return nodes[0];
}

async function press(renderer: Renderer, label: string) {
  await ReactTestRenderer.act(async () => {
    byLabel(renderer, label).props.onPress();
  });
}

async function render(): Promise<Renderer> {
  let renderer!: Renderer;
  await ReactTestRenderer.act(async () => {
    renderer = ReactTestRenderer.create(<App />);
  });
  return renderer;
}

beforeEach(() => {
  Object.values(mockNative).forEach(fn => fn.mockReset());
  mockNative.onBridgeEvent.mockReturnValue({ remove: jest.fn() });
  mockNative.onIdentityStateChanged.mockReturnValue({ remove: jest.fn() });
  mockNative.onDiscoveryStateChanged.mockReturnValue({ remove: jest.fn() });
  mockNative.onMeshStateChanged.mockReturnValue({ remove: jest.fn() });
  mockNative.getMeshState.mockResolvedValue(EMPTY_MESH);
  mockNative.connectContact.mockImplementation((id: string, accept: boolean) =>
    Promise.resolve({
      ...EMPTY_MESH,
      peers: [{ ...PEER, id, confirmedLocal: accept }],
    }),
  );
  mockNative.getConnectionsState.mockResolvedValue(IDLE_CONNECTIONS);
  mockNative.onConnectionsStateChanged.mockReturnValue({ remove: jest.fn() });
  mockNative.onWifiStateChanged.mockReturnValue({ remove: jest.fn() });
  mockNative.getWifiState.mockResolvedValue({
    state: 'UNSUPPORTED',
    peers: [],
    errorCode: '',
    remainingSeconds: 0,
  });
  mockNative.createPairingQr.mockResolvedValue('data:image/png;base64,test');
  mockNative.getMessages.mockResolvedValue({ messages: [], nextCursor: '' });
  mockNative.getDiscoveryStatus.mockResolvedValue({
    state: 'IDLE',
    advertising: false,
    canAdvertise: true,
    remainingSeconds: 0,
    peers: [],
  });
  mockNative.getEngineInfo.mockResolvedValue({
    coreVersion: '0.1.0',
    protocolVersion: 1,
  });
  useIdentityStore.setState({ snapshot: null, errorCode: null, busy: false });
  useDiscoveryStore.setState({ snapshot: null, errorCode: null, busy: false });
  useMeshStore.setState({ snapshot: null, errorCode: null, busy: false });
  useConnectionsStore.setState({
    snapshot: null,
    errorCode: null,
    busy: false,
  });
  useChatDrafts.getState().clear();
});

test('shows a loading state until Kotlin reports the identity', async () => {
  mockNative.getIdentity.mockReturnValue(new Promise(() => {}));
  const renderer = await render();
  expect(text(renderer)).toContain('Loading identity');
});

test('fresh install shows onboarding and creates no identity by itself', async () => {
  mockNative.getIdentity.mockResolvedValue({ state: 'UNINITIALIZED' });
  const renderer = await render();
  expect(text(renderer)).toContain('Create your identity');
  expect(text(renderer)).toContain('Both people accept before messaging');
  expect(mockNative.createIdentity).not.toHaveBeenCalled();
});

test('creating an identity sends the typed name and shows the fingerprint', async () => {
  mockNative.getIdentity.mockResolvedValue({ state: 'UNINITIALIZED' });
  mockNative.createIdentity.mockResolvedValue(READY);
  const renderer = await render();
  await ReactTestRenderer.act(async () => {
    byLabel(renderer, 'Display name').props.onChangeText('Asha');
  });
  await press(renderer, 'Create identity');
  expect(mockNative.createIdentity).toHaveBeenCalledWith('Asha');
  expect(text(renderer)).toContain('Stay in reach');
  await press(renderer, 'Identity tab');
  expect(text(renderer)).toContain(READY.fingerprint);
});

test('an invalid name shows guidance from the native error code', async () => {
  mockNative.getIdentity.mockResolvedValue({ state: 'UNINITIALIZED' });
  mockNative.createIdentity.mockRejectedValue(
    Object.assign(new Error('x'), { code: 'INVALID_DISPLAY_NAME' }),
  );
  const renderer = await render();
  await ReactTestRenderer.act(async () => {
    byLabel(renderer, 'Display name').props.onChangeText('bad');
  });
  await press(renderer, 'Create identity');
  expect(text(renderer)).toContain('Use 1 to 32 characters');
  expect(text(renderer)).toContain('Create your identity');
});

test('KEY_UNAVAILABLE explains the problem and never auto-creates', async () => {
  mockNative.getIdentity.mockResolvedValue({
    state: 'KEY_UNAVAILABLE',
    displayName: 'Asha',
    fingerprint: READY.fingerprint,
  });
  const renderer = await render();
  expect(text(renderer)).toContain('Identity keys unavailable');
  expect(text(renderer)).toContain('will not create a new identity on its own');
  expect(mockNative.createIdentity).not.toHaveBeenCalled();
  expect(mockNative.resetIdentity).not.toHaveBeenCalled();
});

test('reset requires a second, explicit confirmation', async () => {
  mockNative.getIdentity.mockResolvedValue(READY);
  mockNative.resetIdentity.mockResolvedValue({ state: 'UNINITIALIZED' });
  const renderer = await render();
  await press(renderer, 'Identity tab');
  await press(renderer, 'Reset identity');
  expect(mockNative.resetIdentity).not.toHaveBeenCalled();
  expect(text(renderer)).toContain('cannot be undone');
  await press(renderer, 'Confirm delete identity');
  expect(mockNative.resetIdentity).toHaveBeenCalledWith('RESET_IDENTITY');
  expect(text(renderer)).toContain('Create your identity');
});

test('engine failure is shown as unavailable, not as working', async () => {
  mockNative.getIdentity.mockResolvedValue(READY);
  mockNative.getEngineInfo.mockRejectedValue(
    Object.assign(new Error('x'), { code: 'INTERNAL_ERROR' }),
  );
  const renderer = await render();
  await press(renderer, 'Identity tab');
  await press(renderer, 'Open diagnostics');
  expect(text(renderer)).toContain('Unavailable (INTERNAL_ERROR)');
});

const IDLE_DISCOVERY = {
  state: 'IDLE',
  advertising: false,
  canAdvertise: true,
  remainingSeconds: 0,
  peers: [],
};

test('the network starts by itself and no start or radio button exists', async () => {
  mockNative.getIdentity.mockResolvedValue(READY);
  mockNative.startDiscovery.mockResolvedValue({
    ...IDLE_DISCOVERY,
    state: 'DISCOVERING',
    advertising: true,
    remainingSeconds: 60,
  });
  const renderer = await render();
  expect(mockNative.startDiscovery).toHaveBeenCalledTimes(1);
  expect(mockNative.requestWifiPermissions).toHaveBeenCalledTimes(1);
  expect(text(renderer)).toContain('Listening for ghosts');
  for (const label of [
    'Find nearby devices',
    'Stop discovery',
    'Open Bluetooth settings',
    'Open Wi-Fi settings',
  ]) {
    expect(() => byLabel(renderer, label)).toThrow();
  }
  await press(renderer, 'Nearby tab');
  expect(text(renderer)).toContain('Quiet in the ghosthood');
  expect(text(renderer)).not.toContain('dBm');
});

test('missing Nearby access is requested without a button, then the network starts', async () => {
  mockNative.getIdentity.mockResolvedValue(READY);
  mockNative.getDiscoveryStatus.mockResolvedValue({
    ...IDLE_DISCOVERY,
    state: 'PERMISSION_REQUIRED',
  });
  mockNative.requestDiscoveryPermissions.mockResolvedValue(IDLE_DISCOVERY);
  mockNative.startDiscovery.mockResolvedValue({
    ...IDLE_DISCOVERY,
    state: 'DISCOVERING',
    remainingSeconds: 60,
  });
  const renderer = await render();
  expect(mockNative.requestDiscoveryPermissions).toHaveBeenCalledTimes(1);
  expect(mockNative.startDiscovery).toHaveBeenCalledTimes(1);
  expect(text(renderer)).toContain('Listening for ghosts');
});

test('blocked permission does not start discovery and only offers app settings', async () => {
  mockNative.getIdentity.mockResolvedValue(READY);
  const denied = {
    ...IDLE_DISCOVERY,
    state: 'PERMISSION_DENIED',
    errorCode: 'PERMISSION_BLOCKED',
  };
  mockNative.getDiscoveryStatus.mockResolvedValue({
    ...denied,
    state: 'PERMISSION_REQUIRED',
    errorCode: undefined,
  });
  mockNative.requestDiscoveryPermissions.mockResolvedValue(denied);
  const renderer = await render();
  expect(mockNative.startDiscovery).not.toHaveBeenCalled();
  expect(mockNative.requestWifiPermissions).not.toHaveBeenCalled();
  expect(text(renderer)).toContain('Open app settings');
  expect(text(renderer)).not.toContain('dBm');
});

test('a radio that is off is reported as being re-enabled, not offered as a switch', async () => {
  mockNative.getIdentity.mockResolvedValue(READY);
  mockNative.getDiscoveryStatus.mockResolvedValue({
    ...IDLE_DISCOVERY,
    state: 'DISABLED',
  });
  mockNative.startDiscovery.mockResolvedValue({
    ...IDLE_DISCOVERY,
    state: 'DISABLED',
  });
  mockNative.getConnectionsState.mockResolvedValue({
    ...IDLE_CONNECTIONS,
    role: 'SEARCHING',
    bluetoothOn: false,
    wifiOn: true,
  });
  const renderer = await render();
  expect(mockNative.startDiscovery).toHaveBeenCalledTimes(1);
  expect(text(renderer)).toContain('Bluetooth is off');
  expect(text(renderer)).toContain('Off, asking Android to turn it on');
  expect(text(renderer)).toContain('Looking for people');
  expect(() => byLabel(renderer, 'Open Bluetooth settings')).toThrow();
});

test('the network role chosen by native code is shown read-only', async () => {
  mockNative.getIdentity.mockResolvedValue(READY);
  mockNative.getConnectionsState.mockResolvedValue({
    ...IDLE_CONNECTIONS,
    role: 'HUB',
    bluetoothOn: true,
    wifiOn: true,
  });
  const renderer = await render();
  expect(text(renderer)).toContain('Extending the network');
});

test('empty messages explain pairing without fake conversations', async () => {
  mockNative.getIdentity.mockResolvedValue(READY);
  const renderer = await render();
  await press(renderer, 'Messages tab');
  expect(text(renderer)).toContain('A quiet beginning');
  expect(text(renderer)).toContain('accept the connection on both phones');
});

test('Nearby shows the chosen username rather than the random radio alias', async () => {
  mockNative.getIdentity.mockResolvedValue(READY);
  mockNative.getMeshState.mockResolvedValue({ ...EMPTY_MESH, peers: [PEER] });
  mockNative.getDiscoveryStatus.mockResolvedValue({
    state: 'DISCOVERING',
    advertising: true,
    canAdvertise: true,
    remainingSeconds: 50,
    peers: [
      {
        token: '1b40aabbccddeeff',
        rssi: -60,
        lastSeenElapsedMs: 100,
        state: 'DISCOVERED',
        displayName: 'Mira',
        publicId: PEER.id,
      },
    ],
  });
  const renderer = await render();
  await press(renderer, 'Nearby tab');
  expect(text(renderer)).toContain('Mira');
  expect(text(renderer)).not.toContain('Ghost 1b40');
  expect(text(renderer)).toContain('Connect with Mira');
  expect(mockNative.connectContact).not.toHaveBeenCalled();
  await press(renderer, 'Connect with Mira');
  expect(mockNative.connectContact).toHaveBeenCalledWith(PEER.id, true);
  expect(text(renderer)).not.toContain(PEER.comparisonCode);
  expect(mockNative.createPairingQr).not.toHaveBeenCalled();
  expect(mockNative.confirmPeer).not.toHaveBeenCalled();
});

test('pairing confirmation sends the exact live comparison code', async () => {
  mockNative.getIdentity.mockResolvedValue(READY);
  mockNative.getMeshState.mockResolvedValue({ ...EMPTY_MESH, peers: [PEER] });
  mockNative.confirmPeer.mockResolvedValue({
    ...EMPTY_MESH,
    peers: [{ ...PEER, confirmedLocal: true }],
  });
  const renderer = await render();
  await press(renderer, 'Nearby tab');
  await press(renderer, 'Connect with Mira');
  await press(renderer, 'Show identity details');
  await press(renderer, 'The codes match — verify identity');
  expect(mockNative.confirmPeer).toHaveBeenCalledWith(
    PEER.id,
    PEER.comparisonCode,
    true,
  );
  expect(useMeshStore.getState().snapshot?.peers[0].trust).toBe('UNVERIFIED');
});

test('private message creation uses native send and retains text on failure', async () => {
  mockNative.getIdentity.mockResolvedValue(READY);
  mockNative.getMeshState.mockResolvedValue({
    ...EMPTY_MESH,
    peers: [{ ...PEER, trust: 'TRUSTED' }],
  });
  mockNative.sendMessage.mockRejectedValue(
    Object.assign(new Error('x'), { code: 'STORAGE_FAILURE' }),
  );
  const renderer = await render();
  await press(renderer, 'Messages tab');
  await press(renderer, 'Open conversation with Mira');
  await ReactTestRenderer.act(async () => {
    byLabel(renderer, 'Message').props.onChangeText('Hello offline');
  });
  await press(renderer, 'Send message');
  expect(mockNative.sendMessage).toHaveBeenCalledWith(PEER.id, 'Hello offline');
  expect(byLabel(renderer, 'Message').props.value).toBe('Hello offline');
});

test('chat focuses on the conversation and offers only verified online manual paths', async () => {
  mockNative.getIdentity.mockResolvedValue(READY);
  mockNative.getMeshState.mockResolvedValue({
    ...EMPTY_MESH,
    peers: [{ ...PEER, trust: 'TRUSTED' }],
  });
  mockNative.setConnectionMode.mockResolvedValue({
    ...EMPTY_MESH,
    peers: [{ ...PEER, trust: 'TRUSTED', preference: 'BLE' }],
  });
  const renderer = await render();
  await press(renderer, 'Messages tab');
  await press(renderer, 'Open conversation with Mira');
  expect(
    renderer.root.findAll(node => node.props.accessibilityRole === 'tablist'),
  ).toHaveLength(0);
  expect(
    renderer.root.findAll(
      node => node.props.accessibilityLabel === 'Open your identity',
    ),
  ).toHaveLength(0);
  await press(renderer, 'Choose chat connection');
  expect(byLabel(renderer, 'Use Bluetooth LE').props.disabled).toBe(false);
  expect(byLabel(renderer, 'Use Local Wi-Fi').props.disabled).toBe(true);
  await press(renderer, 'Use Bluetooth LE');
  expect(mockNative.setConnectionMode).toHaveBeenCalledWith(PEER.id, 'BLE');
});

test('incoming consent has an explicit Accept action and makes no automatic trust call', async () => {
  mockNative.getIdentity.mockResolvedValue(READY);
  mockNative.getMeshState.mockResolvedValue({
    ...EMPTY_MESH,
    peers: [{ ...PEER, confirmedRemote: true }],
  });
  mockNative.connectContact.mockResolvedValue({
    ...EMPTY_MESH,
    peers: [
      {
        ...PEER,
        confirmedRemote: true,
        confirmedLocal: true,
        trust: 'TRUSTED',
      },
    ],
  });
  const renderer = await render();
  await press(renderer, 'Messages tab');
  expect(mockNative.connectContact).not.toHaveBeenCalled();
  await press(renderer, 'Accept Mira');
  expect(mockNative.connectContact).toHaveBeenCalledWith(PEER.id, true);
  expect(useMeshStore.getState().snapshot?.peers[0].identityVerified).toBe(
    false,
  );
});

test('opening contact details and returning to chat preserves a draft', async () => {
  mockNative.getIdentity.mockResolvedValue(READY);
  mockNative.getMeshState.mockResolvedValue({
    ...EMPTY_MESH,
    peers: [{ ...PEER, trust: 'TRUSTED' }],
  });
  const renderer = await render();
  await press(renderer, 'Messages tab');
  await press(renderer, 'Open conversation with Mira');
  await ReactTestRenderer.act(async () =>
    byLabel(renderer, 'Message').props.onChangeText('Keep this draft'),
  );
  await press(renderer, 'View contact details');
  await press(renderer, 'Back');
  expect(byLabel(renderer, 'Message').props.value).toBe('Keep this draft');
});

test('broadcasts require review and a separate explicit confirmation', async () => {
  mockNative.getIdentity.mockResolvedValue(READY);
  mockNative.sendEmergency.mockResolvedValue(EMPTY_MESH);
  const renderer = await render();
  await press(renderer, 'Open nearby broadcasts');
  await ReactTestRenderer.act(async () => {
    byLabel(renderer, 'Broadcast text').props.onChangeText('Meet at the gate');
  });
  await press(renderer, 'Review broadcast');
  expect(mockNative.sendEmergency).not.toHaveBeenCalled();
  expect(text(renderer)).toContain('PUBLIC · NOT ENCRYPTED');
  await press(renderer, 'Confirm public broadcast');
  expect(mockNative.sendEmergency).toHaveBeenCalledWith('Meet at the gate');
});

test('saving a display name uses the native identity operation', async () => {
  mockNative.getIdentity.mockResolvedValue(READY);
  mockNative.setDisplayName.mockResolvedValue({
    ...READY,
    displayName: 'Mira',
  });
  const renderer = await render();
  await press(renderer, 'Identity tab');
  await ReactTestRenderer.act(async () => {
    byLabel(renderer, 'Edit display name').props.onChangeText('Mira');
  });
  await press(renderer, 'Save display name');
  expect(mockNative.setDisplayName).toHaveBeenCalledWith('Mira');
  expect(text(renderer)).toContain('Mira');
});

test('identity load failure offers a retry', async () => {
  mockNative.getIdentity.mockRejectedValueOnce(
    Object.assign(new Error('x'), { code: 'STORAGE_FAILURE' }),
  );
  const renderer = await render();
  expect(text(renderer)).toContain('could not read or write');
  mockNative.getIdentity.mockResolvedValue({ state: 'UNINITIALIZED' });
  await press(renderer, 'Try again');
  expect(text(renderer)).toContain('Create your identity');
});

test('Nearby has no manual connection or radio switches and no Internet mode', async () => {
  mockNative.getIdentity.mockResolvedValue(READY);
  const renderer = await render();
  await press(renderer, 'Nearby tab');
  const manual = renderer.root.findAll(
    node =>
      node.props.accessibilityRole === 'switch' ||
      /^(Enable|Start|Stop|Configure) /.test(
        node.props.accessibilityLabel ?? '',
      ),
  );
  expect(manual).toHaveLength(0);
  expect(mockNative.startConnection).not.toHaveBeenCalled();
  expect(text(renderer)).not.toContain('Internet relay');
});

const STRANGER_ID = '9f3c' + '00'.repeat(30);
const broadcast = (
  id: string,
  sender: string,
  body: string,
  createdAt: number,
  outgoing = false,
) => ({
  id: id.padStart(32, '0'),
  peerId: 'emergency',
  sender,
  body,
  createdAt,
  outgoing,
  state: outgoing ? 'QUEUED' : 'RECEIVED',
  emergency: true,
  connectionMode: '',
});

test('Broadcast tab shows a chat feed with name and four character tag', async () => {
  mockNative.getIdentity.mockResolvedValue(READY);
  mockNative.getMeshState.mockResolvedValue({
    ...EMPTY_MESH,
    peers: [PEER],
    messages: [
      broadcast('3', READY.publicIdHex, 'Mine', 3000, true),
      broadcast('2', STRANGER_ID, 'From far away', 2000),
      broadcast('1', PEER.id, 'Meet at the gate', 1000),
    ],
  });
  const renderer = await render();
  await press(renderer, 'Messages tab');
  await press(renderer, 'Open nearby broadcast chat');
  const out = text(renderer);
  expect(out).toContain('Meet at the gate');
  expect(out).toContain('Mira');
  expect(out).toContain('#CDCD');
  expect(out).toContain('Unknown ghost');
  expect(out).toContain('#9F3C');
  expect(out).toContain('Asha (You)');
  expect(out).not.toContain('"You"');
  expect(out).toContain('does not prove who they are');
  // The list is inverted, so the newest item is first in the tree and shown at the bottom.
  expect(out.indexOf('Mine')).toBeLessThan(out.indexOf('From far away'));
  expect(out.indexOf('From far away')).toBeLessThan(
    out.indexOf('Meet at the gate'),
  );
});

test('muted broadcasts hide the feed and point to Network controls', async () => {
  mockNative.getIdentity.mockResolvedValue(READY);
  mockNative.getMeshState.mockResolvedValue({
    ...EMPTY_MESH,
    emergencyMuted: true,
  });
  const renderer = await render();
  await press(renderer, 'Messages tab');
  await press(renderer, 'Open nearby broadcast chat');
  expect(text(renderer)).toContain('Broadcasts are muted');
  expect(() => byLabel(renderer, 'Broadcast text')).toThrow();
});

test('Nearby lists what the phone needs and opening a device shows Expanding network', async () => {
  mockNative.getIdentity.mockResolvedValue(READY);
  mockNative.getMeshState.mockResolvedValue({ ...EMPTY_MESH, peers: [PEER] });
  mockNative.getConnectionsState.mockResolvedValue({
    ...IDLE_CONNECTIONS,
    bluetoothOn: true,
    wifiOn: false,
  });
  mockNative.getDiscoveryStatus.mockResolvedValue({
    state: 'DISCOVERING',
    advertising: true,
    canAdvertise: true,
    remainingSeconds: 50,
    peers: [
      {
        token: '1b40aabbccddeeff',
        rssi: -60,
        lastSeenElapsedMs: 100,
        state: 'DISCOVERED',
        displayName: 'Mira',
        publicId: PEER.id,
      },
    ],
  });
  const sendIntent = jest
    .spyOn(Linking, 'sendIntent')
    .mockResolvedValue(undefined);
  const renderer = await render();
  await press(renderer, 'Nearby tab');
  await press(renderer, 'Phone setup');
  expect(text(renderer)).toContain('Shared hotspot or Wi-Fi');
  await press(renderer, 'Open Wi-Fi settings');
  expect(sendIntent).toHaveBeenCalledWith('android.settings.WIFI_SETTINGS');
  await press(renderer, 'Expand network with Mira');
  expect(text(renderer)).toContain('Link with Mira');
  expect(text(renderer)).toContain('Optional');
  sendIntent.mockRestore();
});

test('Messages pins the nearby broadcast chat at the top with the latest broadcast', async () => {
  mockNative.getIdentity.mockResolvedValue(READY);
  mockNative.getMeshState.mockResolvedValue({
    ...EMPTY_MESH,
    peers: [PEER],
    messages: [broadcast('1', PEER.id, 'Meet at the gate', 1000)],
  });
  const renderer = await render();
  expect(() => byLabel(renderer, 'Broadcast tab')).toThrow();
  await press(renderer, 'Messages tab');
  const out = text(renderer);
  expect(out).toContain('Nearby broadcast');
  expect(out).toContain('Mira #CDCD: Meet at the gate');
  expect(out.indexOf('Nearby broadcast')).toBeLessThan(
    out.indexOf('A quiet beginning'),
  );
  await press(renderer, 'Open nearby broadcast chat');
  expect(() => byLabel(renderer, 'Broadcast text')).not.toThrow();
  await press(renderer, 'Back to conversations');
  expect(text(renderer)).toContain('Nearby broadcast');
});

test('the open screen is reported to native code so it can skip its notifications, and no in-app popup exists', async () => {
  mockNative.getIdentity.mockResolvedValue(READY);
  mockNative.getMeshState.mockResolvedValue({ ...EMPTY_MESH, peers: [PEER] });
  const renderer = await render();
  expect(mockNative.setViewing).toHaveBeenLastCalledWith('');
  await press(renderer, 'Messages tab');
  expect(mockNative.setViewing).toHaveBeenLastCalledWith('messages');
  await press(renderer, 'Open nearby broadcast chat');
  expect(mockNative.setViewing).toHaveBeenLastCalledWith('broadcast');
  await ReactTestRenderer.act(async () => {
    useMeshStore.setState({
      snapshot: {
        ...EMPTY_MESH,
        peers: [{ ...PEER, confirmedRemote: true }],
      },
    });
  });
  expect(text(renderer)).not.toContain('wants to connect');
  expect(() => byLabel(renderer, 'Dismiss alert')).toThrow();
});
