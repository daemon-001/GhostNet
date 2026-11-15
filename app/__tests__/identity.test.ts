import {
  INVALID_NATIVE_DATA,
  createIdentity,
  describeIdentityError,
  parseIdentitySnapshot,
  resetIdentity,
  subscribeToIdentityState,
} from '../src/native/identity';
import { GhostNetError } from '../src/native/ghostnet';

const mockNative = {
  getIdentity: jest.fn(),
  createIdentity: jest.fn(),
  setDisplayName: jest.fn(),
  resetIdentity: jest.fn(),
  onIdentityStateChanged: jest.fn(),
};

jest.mock('../src/native/NativeGhostNet', () => ({
  __esModule: true,
  get default() {
    return mockNative;
  },
}));

beforeEach(() => {
  Object.values(mockNative).forEach(fn => fn.mockReset());
});

test('parseIdentitySnapshot accepts known states', () => {
  expect(parseIdentitySnapshot({ state: 'READY', fingerprint: 'AB' })).toEqual({
    state: 'READY',
    fingerprint: 'AB',
  });
});

test('parseIdentitySnapshot rejects unknown states instead of guessing', () => {
  expect(() => parseIdentitySnapshot({ state: 'CONNECTED' })).toThrow(
    GhostNetError,
  );
  try {
    parseIdentitySnapshot({ state: '' });
  } catch (e) {
    expect((e as GhostNetError).code).toBe(INVALID_NATIVE_DATA);
  }
});

test('createIdentity preserves native error code', async () => {
  mockNative.createIdentity.mockRejectedValue(
    Object.assign(new Error('x'), { code: 'INVALID_DISPLAY_NAME' }),
  );
  const error = await createIdentity(' ').catch((e: unknown) => e);
  expect((error as GhostNetError).code).toBe('INVALID_DISPLAY_NAME');
});

test('resetIdentity sends the explicit confirmation token', async () => {
  mockNative.resetIdentity.mockResolvedValue({ state: 'UNINITIALIZED' });
  await expect(resetIdentity()).resolves.toEqual({ state: 'UNINITIALIZED' });
  expect(mockNative.resetIdentity).toHaveBeenCalledWith('RESET_IDENTITY');
});

test('identity events are parsed, and invalid ones are dropped', () => {
  let nativeListener: (raw: { state: string }) => void = () => {};
  const remove = jest.fn();
  mockNative.onIdentityStateChanged.mockImplementation(listener => {
    nativeListener = listener;
    return { remove };
  });
  const listener = jest.fn();
  const unsubscribe = subscribeToIdentityState(listener);
  nativeListener({ state: 'READY' });
  nativeListener({ state: 'BOGUS' });
  expect(listener).toHaveBeenCalledTimes(1);
  expect(listener).toHaveBeenCalledWith({ state: 'READY' });
  unsubscribe();
  expect(remove).toHaveBeenCalled();
});

test('every native identity error code has user-facing text', () => {
  for (const code of [
    'INVALID_DISPLAY_NAME',
    'IDENTITY_EXISTS',
    'NO_IDENTITY',
    'KEYSTORE_FAILURE',
    'STORAGE_FAILURE',
  ]) {
    expect(describeIdentityError(code)).not.toContain(code);
  }
});
