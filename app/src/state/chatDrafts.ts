import { create } from 'zustand';
/** Presentation-only drafts, in memory. No message text is written to JS storage. */
export const useChatDrafts = create<{
  drafts: Record<string, string>;
  setDraft: (peer: string, text: string) => void;
  clear: () => void;
}>(set => ({
  drafts: {},
  setDraft: (peer, text) =>
    set(state => {
      const drafts = { ...state.drafts };
      if (text) drafts[peer] = text;
      else delete drafts[peer];
      while (Object.keys(drafts).length > 32)
        delete drafts[Object.keys(drafts)[0]];
      return { drafts };
    }),
  clear: () => set({ drafts: {} }),
}));
