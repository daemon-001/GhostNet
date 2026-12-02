import { create } from 'zustand';
import {
  getDiscoveryStatus,
  requestDiscoveryPermissions,
  startDiscovery,
  stopDiscovery,
  subscribeToDiscovery,
} from '../native/discovery';
import type { DiscoverySnapshot } from '../native/discovery';
import { GhostNetError } from '../native/ghostnet';
import { requestWifiAccess } from '../native/connections';

type DiscoveryStore = {
  snapshot: DiscoverySnapshot | null;
  busy: boolean;
  errorCode: string | null;
  start: () => () => void;
  refresh: () => Promise<void>;
  toggle: () => Promise<void>;
  /** Requests missing access once, then starts the network. No user action needed. */
  autoStart: () => Promise<void>;
};

/** Permission prompts are shown once per app run. Later checks only read state. */
let askedForAccess = false;

export const useDiscoveryStore = create<DiscoveryStore>((set, get) => ({
  snapshot: null,
  busy: false,
  errorCode: null,
  start: () => {
    let unsubscribe = () => {};
    try {
      unsubscribe = subscribeToDiscovery(snapshot => set({ snapshot }));
    } catch {
      // A failed subscription is surfaced by the status request below.
    }
    get().refresh();
    return unsubscribe;
  },
  refresh: async () => {
    try {
      set({ snapshot: await getDiscoveryStatus(), errorCode: null });
    } catch (error) {
      set({
        errorCode: error instanceof GhostNetError ? error.code : 'UNKNOWN',
      });
    }
  },
  autoStart: async () => {
    if (get().busy) return;
    set({ busy: true, errorCode: null });
    try {
      let snapshot = await getDiscoveryStatus();
      const needsAccess = () =>
        ['PERMISSION_REQUIRED', 'PERMISSION_DENIED'].includes(snapshot.state);
      const blocked = snapshot.errorCode === 'PERMISSION_BLOCKED';
      if (
        needsAccess() &&
        !blocked &&
        (snapshot.state === 'PERMISSION_REQUIRED' || !askedForAccess)
      ) {
        askedForAccess = true;
        snapshot = await requestDiscoveryPermissions();
      }
      if (!needsAccess()) {
        await requestWifiAccess().catch(() => undefined);
        if (['IDLE', 'ERROR', 'DISABLED'].includes(snapshot.state)) {
          snapshot = await startDiscovery();
        }
      }
      set({ snapshot });
    } catch (error) {
      set({
        errorCode: error instanceof GhostNetError ? error.code : 'UNKNOWN',
      });
    } finally {
      set({ busy: false });
    }
  },
  toggle: async () => {
    if (get().busy) return;
    set({ busy: true, errorCode: null });
    try {
      let snapshot = await getDiscoveryStatus();
      if (snapshot.state === 'DISCOVERING') {
        snapshot = await stopDiscovery();
      } else {
        if (
          ['PERMISSION_REQUIRED', 'PERMISSION_DENIED'].includes(snapshot.state)
        ) {
          snapshot = await requestDiscoveryPermissions();
        }
        if (snapshot.state === 'IDLE' || snapshot.state === 'ERROR') {
          snapshot = await startDiscovery();
        }
      }
      set({ snapshot });
    } catch (error) {
      set({
        errorCode: error instanceof GhostNetError ? error.code : 'UNKNOWN',
      });
    } finally {
      set({ busy: false });
    }
  },
}));
