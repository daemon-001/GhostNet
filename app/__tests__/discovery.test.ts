import { parseDiscovery, subscribeToDiscovery } from '../src/native/discovery';
import { useDiscoveryStore } from '../src/state/discoveryStore';
import type { NativeDiscoverySnapshot } from '../src/native/NativeGhostNet';

const mockNative = {
  getDiscoveryStatus: jest.fn(),
  requestDiscoveryPermissions: jest.fn(),
  startDiscovery: jest.fn(),
  stopDiscovery: jest.fn(),
  onDiscoveryStateChanged: jest.fn(),
};
jest.mock('../src/native/NativeGhostNet', () => ({
  __esModule: true,
  get default() {
    return mockNative;
  },
}));
const IDLE: NativeDiscoverySnapshot = {
  state: 'IDLE',
  advertising: false,
  canAdvertise: true,
  peers: [],
  remainingSeconds: 0,
};

beforeEach(() => {
  Object.values(mockNative).forEach(fn => fn.mockReset());
  useDiscoveryStore.setState({ snapshot: null, busy: false, errorCode: null });
});

test.each([
  { state: 'CONNECTED' },
  { remainingSeconds: 61 },
  { advertising: 'yes' },
  {
    peers: [
      {
        token: 'mac-address',
        state: 'DISCOVERED',
        rssi: -50,
        lastSeenElapsedMs: 1,
      },
    ],
  },
  {
    peers: [
      {
        token: 'aabbccddeeff0011',
        state: 'CONNECTED',
        rssi: -50,
        lastSeenElapsedMs: 1,
      },
    ],
  },
  {
    peers: [
      {
        token: 'aabbccddeeff0011',
        state: 'DISCOVERED',
        rssi: Infinity,
        lastSeenElapsedMs: 1,
      },
    ],
  },
])('rejects malformed native snapshots %j', changes => {
  expect(() =>
    parseDiscovery({ ...IDLE, ...changes } as NativeDiscoverySnapshot),
  ).toThrow('Invalid discovery snapshot');
});

test('native sightings keep their reported state and signal', () => {
  const peer = {
    token: 'aabbccddeeff0011',
    state: 'KNOWN',
    rssi: -71,
    lastSeenElapsedMs: 1200,
  };
  expect(parseDiscovery({ ...IDLE, peers: [peer] }).peers).toEqual([peer]);
});

test('invalid events are dropped and subscriptions are removed', () => {
  let emit: (snapshot: NativeDiscoverySnapshot) => void = () => {};
  const remove = jest.fn();
  mockNative.onDiscoveryStateChanged.mockImplementation(listener => {
    emit = listener;
    return { remove };
  });
  const listener = jest.fn();
  const unsubscribe = subscribeToDiscovery(listener);
  emit({ ...IDLE, state: 'TRUSTED' });
  expect(listener).not.toHaveBeenCalled();
  emit(IDLE);
  expect(listener).toHaveBeenCalledWith(IDLE);
  unsubscribe();
  expect(remove).toHaveBeenCalledTimes(1);
});

test('rapid repeated taps issue one start command', async () => {
  let resolve!: (snapshot: NativeDiscoverySnapshot) => void;
  mockNative.getDiscoveryStatus.mockReturnValue(
    new Promise<NativeDiscoverySnapshot>(r => {
      resolve = r;
    }),
  );
  mockNative.startDiscovery.mockResolvedValue({
    ...IDLE,
    state: 'DISCOVERING',
    remainingSeconds: 60,
  });
  const first = useDiscoveryStore.getState().toggle();
  const second = useDiscoveryStore.getState().toggle();
  resolve(IDLE);
  await Promise.all([first, second]);
  expect(mockNative.startDiscovery).toHaveBeenCalledTimes(1);
});

test('a stop uses native state and does not restart scanning', async () => {
  mockNative.getDiscoveryStatus.mockResolvedValue({
    ...IDLE,
    state: 'DISCOVERING',
    remainingSeconds: 10,
  });
  mockNative.stopDiscovery.mockResolvedValue(IDLE);
  await useDiscoveryStore.getState().toggle();
  expect(mockNative.stopDiscovery).toHaveBeenCalledTimes(1);
  expect(mockNative.startDiscovery).not.toHaveBeenCalled();
  expect(useDiscoveryStore.getState().snapshot?.state).toBe('IDLE');
});
