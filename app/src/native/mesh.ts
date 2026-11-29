import type { NativeMeshSnapshot } from './NativeGhostNet';
import { callNative, GhostNetError, nativeModule } from './ghostnet';
import { isConnectionMode } from './connectionModes';
import type { ConnectionMode } from './connectionModes';
export type {
  NativeMeshPeer as MeshPeer,
  NativeMeshMessage as MeshMessage,
  NativeMeshSnapshot as MeshSnapshot,
} from './NativeGhostNet';

export function parseMesh(raw: NativeMeshSnapshot): NativeMeshSnapshot {
  if (
    !raw ||
    typeof raw.loaded !== 'boolean' ||
    typeof raw.errorCode !== 'string' ||
    typeof raw.rejectionCode !== 'string' ||
    !Array.isArray(raw.peers) ||
    raw.peers.length > 128 ||
    !Array.isArray(raw.messages) ||
    raw.messages.length > 200 ||
    ['relayEnabled', 'emergencyMuted', 'backgroundEnabled'].some(
      k => typeof raw[k as keyof NativeMeshSnapshot] !== 'boolean',
    ) ||
    [
      raw.queued,
      raw.relayed,
      raw.received,
      raw.rejected,
      raw.broadcastWaitSeconds,
    ].some(n => !Number.isSafeInteger(n) || n < 0) ||
    raw.peers.some(
      p =>
        !p ||
        !/^[a-f0-9]{64}$/.test(p.id) ||
        typeof p.name !== 'string' ||
        !p.name.trim() ||
        /[\r\n]/.test(p.name) ||
        p.name.includes('\0') ||
        Array.from(p.name).length > 32 ||
        !['UNVERIFIED', 'TRUSTED', 'BLOCKED'].includes(p.trust) ||
        typeof p.connected !== 'boolean' ||
        typeof p.confirmedLocal !== 'boolean' ||
        typeof p.confirmedRemote !== 'boolean' ||
        typeof p.transport !== 'string' ||
        typeof p.fingerprint !== 'string' ||
        typeof p.comparisonCode !== 'string' ||
        !isConnectionMode(p.preference) ||
        !isConnectionMode(p.remotePreference) ||
        (p.selectedMode !== '' &&
          (!isConnectionMode(p.selectedMode) || p.selectedMode === 'AUTO')) ||
        ![
          'CONNECTED',
          'OFFLINE',
          'NEGOTIATING',
          'WAITING_FOR_MODE',
          'PREFERENCE_CONFLICT',
        ].includes(p.connectionState) ||
        typeof p.identityVerified !== 'boolean' ||
        typeof p.modeNegotiated !== 'boolean' ||
        !Array.isArray(p.connections) ||
        p.connections.length !== 6 ||
        new Set(p.connections.map(connection => connection?.mode)).size !== 6 ||
        p.connections.some(
          connection =>
            !connection ||
            !isConnectionMode(connection.mode) ||
            connection.mode === 'AUTO' ||
            typeof connection.label !== 'string' ||
            typeof connection.online !== 'boolean' ||
            typeof connection.possible !== 'boolean',
        ) ||
        (p.selectedMode !== '' &&
          !p.connections.some(
            connection =>
              connection.mode === p.selectedMode && connection.online,
          )),
    ) ||
    raw.messages.some(
      m =>
        !m ||
        !/^[a-f0-9]{32}$/.test(m.id) ||
        typeof m.peerId !== 'string' ||
        !/^[a-f0-9]{64}$/.test(m.sender) ||
        typeof m.body !== 'string' ||
        m.body.length > 2000 ||
        !Number.isSafeInteger(m.createdAt) ||
        m.createdAt < 0 ||
        typeof m.outgoing !== 'boolean' ||
        typeof m.emergency !== 'boolean' ||
        (m.connectionMode !== '' &&
          m.connectionMode !== 'INTERNET' &&
          !isConnectionMode(m.connectionMode)) ||
        ![
          'QUEUED',
          'SENT_TO_PEER',
          'RELAYED',
          'DELIVERED',
          'FAILED',
          'EXPIRED',
          'RECEIVED',
        ].includes(m.state),
    )
  ) {
    throw new GhostNetError('INVALID_NATIVE_DATA', 'Invalid mesh snapshot');
  }
  return raw;
}
export const getMeshState = () =>
  callNative(async () => parseMesh(await nativeModule().getMeshState()));
export const getMessages = (peerId: string, cursor = '') =>
  callNative(async () => {
    const page = await nativeModule().getMessages(peerId, cursor);
    if (
      !page ||
      typeof page.nextCursor !== 'string' ||
      !Array.isArray(page.messages) ||
      page.messages.length > 100
    )
      throw new GhostNetError('INVALID_NATIVE_DATA', 'Invalid history page');
    parseMesh({
      loaded: true,
      peers: [],
      messages: page.messages,
      relayEnabled: false,
      emergencyMuted: false,
      backgroundEnabled: false,
      queued: 0,
      relayed: 0,
      received: 0,
      rejected: 0,
      rejectionCode: '',
      broadcastWaitSeconds: 0,
      errorCode: '',
    });
    return page;
  });
export const sendMessage = (peer: string, text: string) =>
  callNative(async () =>
    parseMesh(await nativeModule().sendMessage(peer, text)),
  );
export const resendMessage = (id: string) =>
  callNative(async () => parseMesh(await nativeModule().resendMessage(id)));
export const confirmPeer = (peer: string, code: string, accept: boolean) =>
  callNative(async () =>
    parseMesh(await nativeModule().confirmPeer(peer, code, accept)),
  );
export const sendEmergency = (text: string) =>
  callNative(async () => parseMesh(await nativeModule().sendEmergency(text)));
export const connectContact = (peer: string, accept: boolean) =>
  callNative(async () =>
    parseMesh(await nativeModule().connectContact(peer, accept)),
  );
export const setConnectionMode = (peer: string, mode: ConnectionMode) =>
  callNative(async () =>
    parseMesh(await nativeModule().setConnectionMode(peer, mode)),
  );
export const configureMesh = (
  relay: boolean,
  mute: boolean,
  background: boolean,
) =>
  callNative(async () =>
    parseMesh(await nativeModule().configureMesh(relay, mute, background)),
  );
export const getDiagnostics = () =>
  callNative(() => nativeModule().getDiagnostics());
export function subscribeToMesh(
  listener: (snapshot: NativeMeshSnapshot) => void,
): () => void {
  const subscription = nativeModule().onMeshStateChanged(raw => {
    try {
      listener(parseMesh(raw));
    } catch {
      /* Explicit refresh reports invalid data. */
    }
  });
  return () => subscription.remove();
}
export function meshError(code: string): string {
  const descriptions: Record<string, string> = {
    PEER_NOT_TRUSTED:
      'Compare and confirm this person’s pairing code on both phones before messaging.',
    PEER_DISCONNECTED:
      'This phone is no longer connected. Start discovery on both phones and try again.',
    COMPARISON_CHANGED:
      'The connection changed. Compare the new pairing code on both phones.',
    PAIRING_QR_MISMATCH:
      'This QR belongs to another phone or an earlier connection. Ask for a fresh QR.',
    PAIRING_QR_ALREADY_USED:
      'That QR has already been checked. Compare the pairing code to continue.',
    INVALID_PAIRING_QR: 'This isn’t a valid GhostNet pairing QR.',
    SCAN_CANCELLED:
      'No QR scanned. You can still compare the code on both phones.',
    CAMERA_UNAVAILABLE:
      'The camera could not open. Allow camera access or compare the code manually.',
    MESSAGE_TOO_LONG: 'Use a non-empty message of at most 1,000 UTF-8 bytes.',
    BROADCAST_TOO_LONG: 'Use a non-empty broadcast of at most 280 UTF-8 bytes.',
    BROADCAST_RATE_LIMITED:
      'Please wait before sending another nearby broadcast.',
    PERMISSION_REQUIRED:
      'Start a connection and allow its required access before enabling background mode.',
    QUEUE_FULL:
      'The local queue is full. Wait for pending packets to expire or be delivered.',
    CONVERSATION_FULL: 'This conversation already has 100 pending messages.',
    STORAGE_FAILURE:
      'Local storage could not be read. Your history has not been reset. Try again.',
    APP_BACKGROUNDED: 'Reopen GhostNet to start nearby discovery.',
    WIFI_DISCOVERY_STOPPED:
      'Discovery was stopped. Start a new scan to connect.',
    KEY_UNAVAILABLE:
      'Your identity keys are unavailable. Open Identity to review your options.',
    CONNECTION_UNAVAILABLE:
      'That connection is not online with this person. Enable it on both phones first.',
    INVALID_CONNECTION_MODE: 'This connection is not supported by the app.',
  };
  return (
    descriptions[code] ??
    'GhostNet could not complete that action. Check your connection and try again.'
  );
}
export function utf8Length(text: string): number {
  return Array.from(text).reduce((length, c) => {
    const point = c.codePointAt(0) ?? 0;
    return (
      length +
      (point <= 0x7f ? 1 : point <= 0x7ff ? 2 : point <= 0xffff ? 3 : 4)
    );
  }, 0);
}
