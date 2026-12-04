import type { CodegenTypes, TurboModule } from 'react-native';
import { TurboModuleRegistry } from 'react-native';

/**
 * Codegen spec for the GhostNet native module. Kotlin implements this contract.
 * Do not import this file from screens; use the typed wrapper in `ghostnet.ts`.
 */
export type EngineInfo = {
  coreVersion: string;
  protocolVersion: number;
};

export type SelfTestResult = {
  nonce: string;
  coreVersion: string;
};

export type BridgeEvent = {
  type: string;
  nonce: string;
};

/**
 * Public identity data only. `state` is one of LOADING, UNINITIALIZED, READY, KEY_UNAVAILABLE,
 * ERROR; the wrapper validates it. Private keys never cross the bridge.
 */
export type NativeIdentitySnapshot = {
  state: string;
  deviceId?: string;
  displayName?: string;
  publicIdentityB64?: string;
  publicIdHex?: string;
  fingerprint?: string;
  identityVersion?: number;
  createdAtEpochMs?: number;
  errorCode?: string;
};

export type NativeDiscoveredPeer = {
  token: string;
  rssi: number;
  lastSeenElapsedMs: number;
  state: string;
  displayName?: string;
  publicId?: string;
};

export type NativeDiscoverySnapshot = {
  state: string;
  advertising: boolean;
  canAdvertise: boolean;
  peers: NativeDiscoveredPeer[];
  remainingSeconds: number;
  errorCode?: string;
};

export type NativeMeshPeer = {
  id: string;
  name: string;
  fingerprint: string;
  trust: string;
  connected: boolean;
  transport: string;
  comparisonCode: string;
  confirmedLocal: boolean;
  confirmedRemote: boolean;
  connections: NativePeerConnection[];
  preference: string;
  remotePreference: string;
  selectedMode: string;
  connectionState: string;
  identityVerified: boolean;
  modeNegotiated: boolean;
};
export type NativePeerConnection = {
  mode: string;
  label: string;
  online: boolean;
  possible: boolean;
};
export type NativeConnectionAdapter = {
  mode: string;
  enabled: boolean;
  state: string;
  errorCode: string;
  detail: string;
  inviteCode: string;
  networkName: string;
  networkPassword: string;
  candidates: string[];
};
export type NativeConnectionsSnapshot = {
  adapters: NativeConnectionAdapter[];
  hotspotOffers: string[];
  enabledModes: string[];
  /** SEARCHING, ROOT, HUB or LEAF. Chosen by native code, never by the UI. */
  role?: string;
  bluetoothOn?: boolean;
  wifiOn?: boolean;
};

export type NativeWifiSnapshot = {
  state: string;
  peers: string[];
  errorCode: string;
  remainingSeconds: number;
};
export type NativeMeshMessage = {
  id: string;
  peerId: string;
  sender: string;
  body: string;
  createdAt: number;
  outgoing: boolean;
  state: string;
  emergency: boolean;
  connectionMode: string;
};
export type NativeMeshSnapshot = {
  loaded: boolean;
  peers: NativeMeshPeer[];
  messages: NativeMeshMessage[];
  relayEnabled: boolean;
  emergencyMuted: boolean;
  backgroundEnabled: boolean;
  queued: number;
  relayed: number;
  received: number;
  rejected: number;
  rejectionCode: string;
  broadcastWaitSeconds: number;
  errorCode: string;
};
export type NativeMessagePage = {
  messages: NativeMeshMessage[];
  nextCursor: string;
};

export interface Spec extends TurboModule {
  getEngineInfo(): Promise<EngineInfo>;
  /** Rejects with code INVALID_ARGUMENT when nonce is empty or longer than 64 chars. */
  bridgeSelfTest(nonce: string): Promise<SelfTestResult>;
  readonly onBridgeEvent: CodegenTypes.EventEmitter<BridgeEvent>;

  /** Loads the persisted identity if needed. Never creates keys. */
  getIdentity(): Promise<NativeIdentitySnapshot>;
  /** Rejects: IDENTITY_EXISTS, INVALID_DISPLAY_NAME, KEYSTORE_FAILURE, STORAGE_FAILURE. */
  createIdentity(displayName: string): Promise<NativeIdentitySnapshot>;
  /** Rejects: NO_IDENTITY, INVALID_DISPLAY_NAME, STORAGE_FAILURE. */
  setDisplayName(displayName: string): Promise<NativeIdentitySnapshot>;
  /** `confirm` must be exactly "RESET_IDENTITY", otherwise rejects with INVALID_ARGUMENT. */
  resetIdentity(confirm: string): Promise<NativeIdentitySnapshot>;
  readonly onIdentityStateChanged: CodegenTypes.EventEmitter<NativeIdentitySnapshot>;

  getDiscoveryStatus(): Promise<NativeDiscoverySnapshot>;
  requestDiscoveryPermissions(): Promise<NativeDiscoverySnapshot>;
  startDiscovery(): Promise<NativeDiscoverySnapshot>;
  stopDiscovery(): Promise<NativeDiscoverySnapshot>;
  readonly onDiscoveryStateChanged: CodegenTypes.EventEmitter<NativeDiscoverySnapshot>;
  getMeshState(): Promise<NativeMeshSnapshot>;
  getMessages(peerId: string, cursor: string): Promise<NativeMessagePage>;
  sendMessage(peerId: string, text: string): Promise<NativeMeshSnapshot>;
  resendMessage(messageId: string): Promise<NativeMeshSnapshot>;
  confirmPeer(
    peerId: string,
    comparisonCode: string,
    accept: boolean,
  ): Promise<NativeMeshSnapshot>;
  sendEmergency(text: string): Promise<NativeMeshSnapshot>;
  configureMesh(
    relay: boolean,
    mute: boolean,
    background: boolean,
  ): Promise<NativeMeshSnapshot>;
  getDiagnostics(): Promise<string>;
  /**
   * Tells native code which screen is open: `messages`, `peer:<id>`, `broadcast` or empty.
   * Alerts for that screen are not shown as notifications while GhostNet is open.
   */
  setViewing(target: string): void;
  readonly onMeshStateChanged: CodegenTypes.EventEmitter<NativeMeshSnapshot>;
  connectContact(peerId: string, accept: boolean): Promise<NativeMeshSnapshot>;
  setConnectionMode(peerId: string, mode: string): Promise<NativeMeshSnapshot>;
  getConnectionsState(): Promise<NativeConnectionsSnapshot>;
  startConnection(mode: string): Promise<NativeConnectionsSnapshot>;
  stopConnection(mode: string): Promise<NativeConnectionsSnapshot>;
  connectClassicPeer(token: string): Promise<NativeConnectionsSnapshot>;
  inviteToHotspot(peerId: string): Promise<NativeConnectionsSnapshot>;
  acceptHotspotInvite(peerId: string): Promise<NativeConnectionsSnapshot>;
  joinHotspot(
    ssid: string,
    password: string,
  ): Promise<NativeConnectionsSnapshot>;
  readonly onConnectionsStateChanged: CodegenTypes.EventEmitter<NativeConnectionsSnapshot>;
  getWifiState(): Promise<NativeWifiSnapshot>;
  requestWifiPermissions(): Promise<NativeWifiSnapshot>;
  startWifiDiscovery(): Promise<NativeWifiSnapshot>;
  connectWifiPeer(token: string): Promise<NativeWifiSnapshot>;
  stopWifi(): Promise<NativeWifiSnapshot>;
  readonly onWifiStateChanged: CodegenTypes.EventEmitter<NativeWifiSnapshot>;
}

export default TurboModuleRegistry.get<Spec>('GhostNet');
