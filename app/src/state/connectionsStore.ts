import { create } from 'zustand';
import {
  getConnectionsState,
  subscribeConnections,
} from '../native/connections';
import type { ConnectionsSnapshot } from '../native/connections';
import { GhostNetError } from '../native/ghostnet';
type Store = {
  snapshot: ConnectionsSnapshot | null;
  busy: boolean;
  errorCode: string | null;
  start: () => () => void;
  refresh: () => Promise<void>;
  act: (action: () => Promise<ConnectionsSnapshot>) => Promise<boolean>;
};
export const useConnectionsStore = create<Store>((set, get) => ({
  snapshot: null,
  busy: false,
  errorCode: null,
  start: () => {
    let remove = () => {};
    try {
      remove = subscribeConnections(snapshot => set({ snapshot }));
    } catch {
      /* Refresh reports availability. */
    }
    get().refresh();
    return remove;
  },
  refresh: async () => {
    try {
      set({ snapshot: await getConnectionsState(), errorCode: null });
    } catch (error) {
      set({
        errorCode: error instanceof GhostNetError ? error.code : 'UNKNOWN',
      });
    }
  },
  act: async action => {
    if (get().busy) return false;
    set({ busy: true, errorCode: null });
    try {
      set({ snapshot: await action() });
      return true;
    } catch (error) {
      set({
        errorCode: error instanceof GhostNetError ? error.code : 'UNKNOWN',
      });
      return false;
    } finally {
      set({ busy: false });
    }
  },
}));
