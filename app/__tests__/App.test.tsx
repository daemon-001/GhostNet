/**
 * @format
 */

import React from 'react';
import ReactTestRenderer from 'react-test-renderer';
import App from '../App';
import { useIdentityStore } from '../src/state/identityStore';

const mockNative = {
  getEngineInfo: jest.fn(),
  bridgeSelfTest: jest.fn(),
  onBridgeEvent: jest.fn(),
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

type Renderer = ReactTestRenderer.ReactTestRenderer;

function text(renderer: Renderer): string {
  return JSON.stringify(renderer.toJSON());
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
  mockNative.getEngineInfo.mockResolvedValue({
    coreVersion: '0.1.0',
    protocolVersion: 1,
  });
  useIdentityStore.setState({ snapshot: null, errorCode: null, busy: false });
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
  expect(text(renderer)).toContain('messaging are not available yet');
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
  expect(text(renderer)).toContain(READY.fingerprint);
  expect(text(renderer)).toContain('Not implemented yet');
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
  expect(text(renderer)).toContain('Unavailable (INTERNAL_ERROR)');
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
