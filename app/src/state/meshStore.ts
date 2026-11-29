import { create } from 'zustand';
import { getMeshState, subscribeToMesh } from '../native/mesh';
import type { MeshSnapshot } from '../native/mesh';
import { GhostNetError } from '../native/ghostnet';
type Store = {
  snapshot: MeshSnapshot | null;
  busy: boolean;
  errorCode: string | null;
  start: () => () => void;
  refresh: () => Promise<void>;
  act: (action: () => Promise<MeshSnapshot>) => Promise<boolean>;
  clearError: () => void;
};
export const useMeshStore = create<Store>((set, get) => ({
  snapshot: null,
  busy: false,
  errorCode: null,
  start: () => {
    let unsubscribe = () => {};
    try {
      unsubscribe = subscribeToMesh(snapshot =>
        set({ snapshot: snapshot.loaded ? snapshot : null }),
      );
    } catch {
      /* Status request reports unavailable native code. */
    }
    get().refresh();
    return unsubscribe;
  },
  refresh: async () => {
    try {
      set({ snapshot: await getMeshState(), errorCode: null });
    } catch (e) {
      set({ errorCode: e instanceof GhostNetError ? e.code : 'UNKNOWN' });
    }
  },
  act: async action => {
    if (get().busy) return false;
    set({ busy: true, errorCode: null });
    try {
      set({ snapshot: await action() });
      return true;
    } catch (e) {
      set({ errorCode: e instanceof GhostNetError ? e.code : 'UNKNOWN' });
      return false;
    } finally {
      set({ busy: false });
    }
  },
  clearError: () => set({ errorCode: null }),
}));
