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
};

export type NativeDiscoverySnapshot = {
  state: string;
  advertising: boolean;
  canAdvertise: boolean;
  peers: NativeDiscoveredPeer[];
  remainingSeconds: number;
  errorCode?: string;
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
}

export default TurboModuleRegistry.get<Spec>('GhostNet');
