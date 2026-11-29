import {
  getMessages,
  parseMesh,
  subscribeToMesh,
  utf8Length,
} from '../src/native/mesh';
import type { NativeMeshSnapshot } from '../src/native/NativeGhostNet';
import { useMeshStore } from '../src/state/meshStore';
import { GhostNetError } from '../src/native/ghostnet';
import { BLE_CONNECTION } from '../test-utils/connectionFixtures';

const mockNative = {
  getMeshState: jest.fn(),
  getMessages: jest.fn(),
  onMeshStateChanged: jest.fn(),
};
jest.mock('../src/native/NativeGhostNet', () => ({
  __esModule: true,
  get default() {
    return mockNative;
  },
}));
const EMPTY: NativeMeshSnapshot = {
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
};
beforeEach(() => {
  Object.values(mockNative).forEach(fn => fn.mockReset());
  useMeshStore.setState({ snapshot: null, busy: false, errorCode: null });
});
test.each([
  { loaded: 'true' },
  { queued: -1 },
  { received: Infinity },
  { backgroundEnabled: 1 },
  { peers: Array(129).fill({}) },
  {
    messages: [
      {
        id: 'a'.repeat(32),
        peerId: 'b'.repeat(64),
        sender: 'c'.repeat(64),
        body: 'hello',
        createdAt: -1,
        outgoing: false,
        state: 'RECEIVED',
        emergency: false,
      },
    ],
  },
])('rejects malformed mesh data %j', change => {
  expect(() =>
    parseMesh({ ...EMPTY, ...change } as NativeMeshSnapshot),
  ).toThrow('Invalid mesh snapshot');
});
test('keeps a chosen Unicode name and genuine pending message state', () => {
  const raw = {
    ...EMPTY,
    peers: [
      {
        ...BLE_CONNECTION,
        id: 'a'.repeat(64),
        name: 'Asha 🌙',
        fingerprint: 'AAAA',
        trust: 'UNVERIFIED',
        connected: true,
        transport: 'Bluetooth LE',
        comparisonCode: 'AAAA',
        confirmedLocal: false,
        confirmedRemote: false,
      },
    ],
  };
  expect(parseMesh(raw).peers[0].name).toBe('Asha 🌙');
  expect(() =>
    parseMesh({ ...raw, peers: [{ ...raw.peers[0], name: 'Asha\0' }] }),
  ).toThrow('Invalid mesh snapshot');
});
test('counts actual UTF-8 bytes including supplementary Unicode', () => {
  expect(utf8Length('hello')).toBe(5);
  expect(utf8Length('éह👻')).toBe(9);
  expect(utf8Length('👻'.repeat(250))).toBe(1000);
});
test('validates older history pages before rendering them', async () => {
  mockNative.getMessages.mockResolvedValue({
    messages: Array(101).fill({}),
    nextCursor: '',
  });
  await expect(getMessages('a'.repeat(64))).rejects.toMatchObject({
    code: 'INVALID_NATIVE_DATA',
  });
});
test('discards invalid events and removes the native listener', () => {
  let emit!: (raw: NativeMeshSnapshot) => void;
  const remove = jest.fn();
  mockNative.onMeshStateChanged.mockImplementation(listener => {
    emit = listener;
    return { remove };
  });
  const listener = jest.fn();
  const stop = subscribeToMesh(listener);
  emit({ ...EMPTY, queued: -1 });
  expect(listener).not.toHaveBeenCalled();
  emit(EMPTY);
  expect(listener).toHaveBeenCalledWith(EMPTY);
  stop();
  expect(remove).toHaveBeenCalledTimes(1);
});
test('repeated send actions execute once and preserve native errors', async () => {
  let reject!: (error: unknown) => void;
  const action = jest.fn(
    () =>
      new Promise<NativeMeshSnapshot>((_, r) => {
        reject = r;
      }),
  );
  const first = useMeshStore.getState().act(action);
  expect(await useMeshStore.getState().act(action)).toBe(false);
  reject(new GhostNetError('QUEUE_FULL', 'queue full'));
  expect(await first).toBe(false);
  expect(action).toHaveBeenCalledTimes(1);
  expect(useMeshStore.getState().errorCode).toBe('QUEUE_FULL');
  expect(useMeshStore.getState().busy).toBe(false);
});
