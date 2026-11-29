import { connectionModes } from '../src/native/connectionModes';
import type { NativeConnectionsSnapshot } from '../src/native/NativeGhostNet';
export const BLE_CONNECTION = {
  connections: connectionModes.map(mode => ({
    mode: mode.id,
    label: mode.label,
    online: mode.id === 'BLE',
    possible: mode.id === 'BLE',
  })),
  preference: 'AUTO',
  remotePreference: 'AUTO',
  selectedMode: 'BLE',
  connectionState: 'CONNECTED',
  identityVerified: false,
  modeNegotiated: true,
};
export const IDLE_CONNECTIONS: NativeConnectionsSnapshot = {
  adapters: connectionModes.map(mode => ({
    mode: mode.id,
    state: 'IDLE',
    enabled: false,
    errorCode: '',
    detail: '',
    inviteCode: '',
    networkName: '',
    networkPassword: '',
    candidates: [],
  })),
  hotspotOffers: [],
  enabledModes: [],
};
