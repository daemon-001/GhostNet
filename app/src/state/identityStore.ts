import { create } from 'zustand';
import {
  createIdentity,
  getIdentity,
  resetIdentity,
  setDisplayName,
  subscribeToIdentityState,
} from '../native/identity';
import type { IdentitySnapshot } from '../native/identity';
import { GhostNetError } from '../native/ghostnet';

/**
 * UI state for identity. The snapshot always comes from Kotlin (call result or event);
 * this store never invents identity state.
 */
type IdentityStore = {
  snapshot: IdentitySnapshot | null;
  /** Error code of the last failed load or action, for display only. */
  errorCode: string | null;
  busy: boolean;
  start: () => () => void;
  refresh: () => Promise<void>;
  create: (displayName: string) => Promise<void>;
  reset: () => Promise<void>;
  rename: (displayName: string) => Promise<void>;
  clearError: () => void;
};

function codeOf(error: unknown): string {
  return error instanceof GhostNetError ? error.code : 'UNKNOWN';
}

export const useIdentityStore = create<IdentityStore>((set, get) => {
  async function act(operation: () => Promise<IdentitySnapshot>) {
    if (get().busy) {
      return;
    }
    set({ busy: true, errorCode: null });
    try {
      set({ snapshot: await operation() });
    } catch (error) {
      set({ errorCode: codeOf(error) });
    } finally {
      set({ busy: false });
    }
  }

  return {
    snapshot: null,
    errorCode: null,
    busy: false,
    start: () => {
      const unsubscribe = subscribeToIdentityState(snapshot =>
        set({ snapshot }),
      );
      get().refresh();
      return unsubscribe;
    },
    refresh: async () => {
      try {
        set({ snapshot: await getIdentity(), errorCode: null });
      } catch (error) {
        set({ errorCode: codeOf(error) });
      }
    },
    create: displayName => act(() => createIdentity(displayName)),
    reset: () => act(() => resetIdentity()),
    rename: displayName => act(() => setDisplayName(displayName)),
    clearError: () => set({ errorCode: null }),
  };
});
