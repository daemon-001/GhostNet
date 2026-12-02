import type { NativeConnectionsSnapshot } from './NativeGhostNet';
import { callNative, GhostNetError, nativeModule } from './ghostnet';
import { isConnectionMode } from './connectionModes';
import type { ConnectionMode } from './connectionModes';
export type {
  NativeConnectionsSnapshot as ConnectionsSnapshot,
  NativeConnectionAdapter as ConnectionAdapter,
} from './NativeGhostNet';

const states = [
  'IDLE',
  'READY',
  'STARTING',
  'DISCOVERING',
  'CONNECTING',
  'CONNECTED',
  'HOSTING',
  'JOINED',
  'ERROR',
  'DISABLED',
  'UNSUPPORTED',
  'PERMISSION_REQUIRED',
  'PERMISSION_DENIED',
  'NOT_CONFIGURED',
];
export function parseConnections(
  raw: NativeConnectionsSnapshot,
): NativeConnectionsSnapshot {
  if (
    !raw ||
    !Array.isArray(raw.adapters) ||
    (raw.role !== undefined &&
      !['SEARCHING', 'ROOT', 'HUB', 'LEAF'].includes(raw.role)) ||
    (raw.bluetoothOn !== undefined && typeof raw.bluetoothOn !== 'boolean') ||
    (raw.wifiOn !== undefined && typeof raw.wifiOn !== 'boolean') ||
    raw.adapters.length !== 6 ||
    new Set(raw.adapters.map(adapter => adapter?.mode)).size !== 6 ||
    !Array.isArray(raw.enabledModes) ||
    raw.enabledModes.some(mode => !isConnectionMode(mode) || mode === 'AUTO') ||
    !Array.isArray(raw.hotspotOffers) ||
    raw.hotspotOffers.length > 8 ||
    raw.hotspotOffers.some(id => !/^[a-f0-9]{64}$/.test(id)) ||
    raw.adapters.some(
      adapter =>
        !adapter ||
        typeof adapter.enabled !== 'boolean' ||
        !isConnectionMode(adapter.mode) ||
        adapter.mode === 'AUTO' ||
        !states.includes(adapter.state) ||
        [
          'errorCode',
          'detail',
          'inviteCode',
          'networkName',
          'networkPassword',
        ].some(
          key => typeof adapter[key as keyof typeof adapter] !== 'string',
        ) ||
        adapter.networkPassword.length > 128 ||
        adapter.networkName.length > 128 ||
        !Array.isArray(adapter.candidates) ||
        adapter.candidates.length > 32 ||
        adapter.candidates.some(id => !/^[a-f0-9]{16,64}$/.test(id)),
    )
  ) {
    throw new GhostNetError('INVALID_NATIVE_DATA', 'Invalid connection state');
  }
  return raw;
}
export const getConnectionsState = () =>
  callNative(async () =>
    parseConnections(await nativeModule().getConnectionsState()),
  );
export async function startConnection(mode: ConnectionMode) {
  return callNative(async () => {
    if (['BLE', 'BLUETOOTH_CLASSIC', 'AUTO'].includes(mode)) {
      const status = await nativeModule().getDiscoveryStatus();
      if (['PERMISSION_REQUIRED', 'PERMISSION_DENIED'].includes(status.state)) {
        const granted = await nativeModule().requestDiscoveryPermissions();
        if (
          ['PERMISSION_REQUIRED', 'PERMISSION_DENIED'].includes(granted.state)
        )
          throw new GhostNetError(
            'PERMISSION_REQUIRED',
            'Nearby access needed',
          );
      }
    }
    if (['HOTSPOT', 'WIFI_AWARE', 'WIFI_DIRECT'].includes(mode)) {
      const granted = await nativeModule().requestWifiPermissions();
      if (['PERMISSION_REQUIRED', 'PERMISSION_DENIED'].includes(granted.state))
        throw new GhostNetError(
          'PERMISSION_REQUIRED',
          'Nearby Wi-Fi access needed',
        );
    }
    return parseConnections(await nativeModule().startConnection(mode));
  });
}
/** Asks for Nearby Wi-Fi access. Denial is reported by native state, so failures are ignored here. */
export const requestWifiAccess = () =>
  callNative(async () => {
    await nativeModule().requestWifiPermissions();
  });
export const stopConnection = (mode: ConnectionMode) =>
  callNative(async () =>
    parseConnections(await nativeModule().stopConnection(mode)),
  );
export const connectClassicPeer = (token: string) =>
  callNative(async () =>
    parseConnections(await nativeModule().connectClassicPeer(token)),
  );
export const inviteToHotspot = (peer: string) =>
  callNative(async () =>
    parseConnections(await nativeModule().inviteToHotspot(peer)),
  );
export const acceptHotspotInvite = (peer: string) =>
  callNative(async () => {
    await nativeModule().requestWifiPermissions();
    return parseConnections(await nativeModule().acceptHotspotInvite(peer));
  });
export const joinHotspot = (ssid: string, password: string) =>
  callNative(async () => {
    await nativeModule().requestWifiPermissions();
    return parseConnections(await nativeModule().joinHotspot(ssid, password));
  });
export const connectWifiPeer = (token: string) =>
  callNative(async () => {
    await nativeModule().connectWifiPeer(token);
    return parseConnections(await nativeModule().getConnectionsState());
  });
export function subscribeConnections(
  listener: (snapshot: NativeConnectionsSnapshot) => void,
): () => void {
  const sub = nativeModule().onConnectionsStateChanged(raw => {
    try {
      listener(parseConnections(raw));
    } catch {
      /* Explicit refresh reports an invalid bridge. */
    }
  });
  return () => sub.remove();
}
export function connectionError(code: string): string {
  const messages: Record<string, string> = {
    PERMISSION_REQUIRED:
      'Allow Nearby Devices for this connection. You can change access in app settings.',
    NETWORK_INVITE_EXPIRED:
      'This hotspot invitation expired. Ask for a new one.',
    HOTSPOT_NOT_RUNNING: 'Create a hotspot first, then invite this person.',
    SCAN_COOLDOWN: 'Wait ten seconds between scans and try again.',
    ACTIVITY_UNAVAILABLE: 'Open GhostNet to choose this connection.',
  };
  return (
    messages[code] ??
    'This connection could not start. Check the device settings and try again.'
  );
}
