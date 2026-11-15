import NativeGhostNet from './NativeGhostNet';
import type { NativeIdentitySnapshot } from './NativeGhostNet';
import { GhostNetError, callNative, nativeModule } from './ghostnet';

export const IDENTITY_STATES = [
  'LOADING',
  'UNINITIALIZED',
  'READY',
  'KEY_UNAVAILABLE',
  'ERROR',
] as const;

export type IdentityState = (typeof IDENTITY_STATES)[number];

/** Public identity data from Kotlin. Contains no private key material. */
export type IdentitySnapshot = Omit<NativeIdentitySnapshot, 'state'> & {
  state: IdentityState;
};

export const INVALID_NATIVE_DATA = 'INVALID_NATIVE_DATA';

/** Rejects anything Kotlin should never send, instead of rendering a guessed state. */
export function parseIdentitySnapshot(
  raw: NativeIdentitySnapshot,
): IdentitySnapshot {
  if (!(IDENTITY_STATES as readonly string[]).includes(raw.state)) {
    throw new GhostNetError(
      INVALID_NATIVE_DATA,
      'Unknown identity state from native',
    );
  }
  return { ...raw, state: raw.state as IdentityState };
}

export function getIdentity(): Promise<IdentitySnapshot> {
  return callNative(async () =>
    parseIdentitySnapshot(await nativeModule().getIdentity()),
  );
}

export function createIdentity(displayName: string): Promise<IdentitySnapshot> {
  return callNative(async () =>
    parseIdentitySnapshot(await nativeModule().createIdentity(displayName)),
  );
}

export function setDisplayName(displayName: string): Promise<IdentitySnapshot> {
  return callNative(async () =>
    parseIdentitySnapshot(await nativeModule().setDisplayName(displayName)),
  );
}

/** Deletes the local identity. Callers must have shown an explicit warning first. */
export function resetIdentity(): Promise<IdentitySnapshot> {
  return callNative(async () =>
    parseIdentitySnapshot(await nativeModule().resetIdentity('RESET_IDENTITY')),
  );
}

export function subscribeToIdentityState(
  listener: (snapshot: IdentitySnapshot) => void,
): () => void {
  if (!NativeGhostNet) {
    return () => {};
  }
  const subscription = nativeModule().onIdentityStateChanged(raw => {
    try {
      listener(parseIdentitySnapshot(raw));
    } catch {
      // Invalid native data is dropped; the next getIdentity() call reports the error.
    }
  });
  return () => subscription.remove();
}

/** User-facing text for identity error codes. */
export function describeIdentityError(code: string): string {
  switch (code) {
    case 'INVALID_DISPLAY_NAME':
      return 'Use 1 to 32 characters, without line breaks or invisible characters.';
    case 'IDENTITY_EXISTS':
      return 'An identity already exists on this device.';
    case 'NO_IDENTITY':
      return 'There is no identity on this device yet.';
    case 'KEYSTORE_FAILURE':
      return 'The secure key store on this device failed. Try again.';
    case 'STORAGE_FAILURE':
      return 'GhostNet could not read or write its local database. Try again.';
    case 'NATIVE_MODULE_UNAVAILABLE':
      return 'The GhostNet engine is not available in this build.';
    default:
      return `Something went wrong (${code}).`;
  }
}
