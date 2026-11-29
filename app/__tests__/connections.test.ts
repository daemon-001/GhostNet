import { parseConnections, startConnection } from '../src/native/connections';
import { parseMesh } from '../src/native/mesh';
import {
  IDLE_CONNECTIONS,
  BLE_CONNECTION,
} from '../test-utils/connectionFixtures';
import type {
  NativeConnectionsSnapshot,
  NativeMeshSnapshot,
} from '../src/native/NativeGhostNet';

const mockNative = {
  getDiscoveryStatus: jest.fn(),
  requestDiscoveryPermissions: jest.fn(),
  requestWifiPermissions: jest.fn(),
  startConnection: jest.fn(),
};
jest.mock('../src/native/NativeGhostNet', () => ({
  __esModule: true,
  get default() {
    return mockNative;
  },
}));
beforeEach(() => {
  Object.values(mockNative).forEach(fn => fn.mockReset());
  mockNative.startConnection.mockResolvedValue(IDLE_CONNECTIONS);
});
test.each([
  { ...IDLE_CONNECTIONS, adapters: [] },
  {
    ...IDLE_CONNECTIONS,
    adapters: IDLE_CONNECTIONS.adapters.map(() => IDLE_CONNECTIONS.adapters[0]),
  },
  { ...IDLE_CONNECTIONS, hotspotOffers: ['someone'] },
  {
    ...IDLE_CONNECTIONS,
    adapters: IDLE_CONNECTIONS.adapters.map(adapter => ({
      ...adapter,
      state: 'ONLINE_GUESSED',
    })),
  },
])('rejects malformed or fabricated connection facts', raw => {
  expect(() => parseConnections(raw as NativeConnectionsSnapshot)).toThrow(
    'Invalid connection state',
  );
});
test('local Wi-Fi alone does not request Bluetooth permissions', async () => {
  await startConnection('LOCAL_WIFI');
  expect(mockNative.startConnection).toHaveBeenCalledWith('LOCAL_WIFI');
  expect(mockNative.requestDiscoveryPermissions).not.toHaveBeenCalled();
  expect(mockNative.requestWifiPermissions).not.toHaveBeenCalled();
});
test('denied Bluetooth access prevents starting the classic adapter', async () => {
  mockNative.getDiscoveryStatus.mockResolvedValue({
    state: 'PERMISSION_REQUIRED',
  });
  mockNative.requestDiscoveryPermissions.mockResolvedValue({
    state: 'PERMISSION_DENIED',
  });
  await expect(startConnection('BLUETOOTH_CLASSIC')).rejects.toMatchObject({
    code: 'PERMISSION_REQUIRED',
  });
  expect(mockNative.startConnection).not.toHaveBeenCalled();
});
test('Wi-Fi Aware requests nearby permission at use, before starting', async () => {
  mockNative.requestWifiPermissions.mockResolvedValue({ state: 'IDLE' });
  await startConnection('WIFI_AWARE');
  expect(
    mockNative.requestWifiPermissions.mock.invocationCallOrder[0],
  ).toBeLessThan(mockNative.startConnection.mock.invocationCallOrder[0]);
});
test('a selected conversation mode must be a live path to that peer', () => {
  const raw: NativeMeshSnapshot = {
    loaded: true,
    peers: [
      {
        ...BLE_CONNECTION,
        id: 'a'.repeat(64),
        name: 'Mira',
        fingerprint: 'AAAA',
        trust: 'TRUSTED',
        connected: true,
        transport: 'Local Wi-Fi',
        comparisonCode: 'AAAA',
        confirmedLocal: true,
        confirmedRemote: true,
        selectedMode: 'LOCAL_WIFI',
      },
    ],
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
  };
  expect(() => parseMesh(raw)).toThrow('Invalid mesh snapshot');
});
