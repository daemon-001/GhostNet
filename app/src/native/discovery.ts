import type {
  NativeDiscoverySnapshot,
  NativeDiscoveredPeer,
} from './NativeGhostNet';
import { callNative, GhostNetError, nativeModule } from './ghostnet';

const STATES = [
  'IDLE',
  'DISCOVERING',
  'PERMISSION_REQUIRED',
  'PERMISSION_DENIED',
  'DISABLED',
  'UNSUPPORTED',
  'ERROR',
] as const;

export type DiscoveryState = (typeof STATES)[number];
export type DiscoveredPeer = Omit<NativeDiscoveredPeer, 'state'> & {
  state: 'DISCOVERED' | 'KNOWN';
};
export type DiscoverySnapshot = Omit<
  NativeDiscoverySnapshot,
  'state' | 'peers'
> & {
  state: DiscoveryState;
  peers: DiscoveredPeer[];
};

export function parseDiscovery(
  raw: NativeDiscoverySnapshot,
): DiscoverySnapshot {
  if (
    !raw ||
    !(STATES as readonly string[]).includes(raw.state) ||
    typeof raw.advertising !== 'boolean' ||
    typeof raw.canAdvertise !== 'boolean' ||
    !Number.isInteger(raw.remainingSeconds) ||
    raw.remainingSeconds < 0 ||
    raw.remainingSeconds > 60 ||
    !Array.isArray(raw.peers) ||
    raw.peers.length > 64 ||
    raw.peers.some(
      p =>
        !p ||
        !/^[a-f0-9]{16}$/.test(p.token) ||
        !Number.isInteger(p.rssi) ||
        p.rssi < -127 ||
        p.rssi > 20 ||
        !Number.isFinite(p.lastSeenElapsedMs) ||
        p.lastSeenElapsedMs < 0 ||
        !['DISCOVERED', 'KNOWN'].includes(p.state) ||
        (p.displayName !== undefined &&
          (typeof p.displayName !== 'string' ||
            Array.from(p.displayName).length > 32 ||
            /[\r\n]/.test(p.displayName) ||
            p.displayName.includes('\0'))) ||
        (p.publicId !== undefined && !/^[a-f0-9]{64}$/.test(p.publicId)),
    ) ||
    new Set(raw.peers.map(p => p.token)).size !== raw.peers.length
  ) {
    throw new GhostNetError(
      'INVALID_NATIVE_DATA',
      'Invalid discovery snapshot',
    );
  }
  return raw as DiscoverySnapshot;
}

export const getDiscoveryStatus = () =>
  callNative(async () =>
    parseDiscovery(await nativeModule().getDiscoveryStatus()),
  );
export const requestDiscoveryPermissions = () =>
  callNative(async () =>
    parseDiscovery(await nativeModule().requestDiscoveryPermissions()),
  );
export const startDiscovery = () =>
  callNative(async () => parseDiscovery(await nativeModule().startDiscovery()));
export const stopDiscovery = () =>
  callNative(async () => parseDiscovery(await nativeModule().stopDiscovery()));

export function subscribeToDiscovery(
  listener: (snapshot: DiscoverySnapshot) => void,
): () => void {
  const subscription = nativeModule().onDiscoveryStateChanged(raw => {
    try {
      listener(parseDiscovery(raw));
    } catch {
      // Discard malformed events; explicit refresh reports an invalid contract.
    }
  });
  return () => subscription.remove();
}
