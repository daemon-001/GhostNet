import type { MeshMessage, MeshSnapshot } from './mesh';

/**
 * `#` plus the first 4 characters of the sender's identity fingerprint. The fingerprint is the
 * first 16 bytes of the public ID, so these are the first 4 hex characters of the ID.
 * Sixteen bits are a hint for telling people apart, never proof of who someone is.
 */
export function senderTag(senderId: string): string {
  return '#' + senderId.slice(0, 4).toUpperCase();
}

export const UNKNOWN_SENDER = 'Unknown ghost';

/** Name shown for a broadcast sender. Only names native code already reported are used. */
export function senderName(
  snapshot: MeshSnapshot | null,
  message: MeshMessage,
  ownName?: string,
): string {
  if (message.outgoing) return ownName ? `${ownName} (You)` : 'You';
  return (
    snapshot?.peers.find(peer => peer.id === message.sender)?.name ??
    UNKNOWN_SENDER
  );
}

/** Broadcasts in reading order: oldest first, newest last. Ties keep a stable order. */
export function broadcastFeed(snapshot: MeshSnapshot | null): MeshMessage[] {
  return (snapshot?.messages ?? [])
    .filter(message => message.emergency)
    .slice()
    .sort((a, b) => a.createdAt - b.createdAt || a.id.localeCompare(b.id));
}
