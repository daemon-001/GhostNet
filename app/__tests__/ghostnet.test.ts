import {
  GhostNetError,
  NATIVE_MODULE_UNAVAILABLE,
  getEngineInfo,
  runBridgeSelfTest,
  subscribeToBridgeEvents,
} from '../src/native/ghostnet';

const mockNative = {
  getEngineInfo: jest.fn(),
  bridgeSelfTest: jest.fn(),
  onBridgeEvent: jest.fn(),
};
let mockModuleValue: typeof mockNative | null = mockNative;

jest.mock('../src/native/NativeGhostNet', () => ({
  __esModule: true,
  get default() {
    return mockModuleValue;
  },
}));

beforeEach(() => {
  mockModuleValue = mockNative;
  mockNative.getEngineInfo.mockReset();
  mockNative.bridgeSelfTest.mockReset();
  mockNative.onBridgeEvent.mockReset();
});

test('getEngineInfo returns the native result', async () => {
  mockNative.getEngineInfo.mockResolvedValue({
    coreVersion: '0.1.0',
    protocolVersion: 1,
  });
  await expect(getEngineInfo()).resolves.toEqual({
    coreVersion: '0.1.0',
    protocolVersion: 1,
  });
});

test('native rejection code is preserved as GhostNetError', async () => {
  mockNative.bridgeSelfTest.mockRejectedValue(
    Object.assign(new Error('Invalid self-test argument'), {
      code: 'INVALID_ARGUMENT',
    }),
  );
  const error = await runBridgeSelfTest('').catch((e: unknown) => e);
  expect(error).toBeInstanceOf(GhostNetError);
  expect((error as GhostNetError).code).toBe('INVALID_ARGUMENT');
});

test('rejection without a code maps to UNKNOWN', async () => {
  mockNative.bridgeSelfTest.mockRejectedValue(new Error('boom'));
  const error = await runBridgeSelfTest('x').catch((e: unknown) => e);
  expect((error as GhostNetError).code).toBe('UNKNOWN');
});

test('missing native module yields NATIVE_MODULE_UNAVAILABLE', async () => {
  mockModuleValue = null;
  const error = await getEngineInfo().catch((e: unknown) => e);
  expect((error as GhostNetError).code).toBe(NATIVE_MODULE_UNAVAILABLE);
});

test('subscribeToBridgeEvents removes the native subscription on unsubscribe', () => {
  const remove = jest.fn();
  mockNative.onBridgeEvent.mockReturnValue({ remove });
  const listener = jest.fn();
  const unsubscribe = subscribeToBridgeEvents(listener);
  expect(mockNative.onBridgeEvent).toHaveBeenCalledWith(listener);
  unsubscribe();
  expect(remove).toHaveBeenCalledTimes(1);
});
