import React from 'react';
import { StyleSheet, Text, View } from 'react-native';
import { Button } from '../components/Button';
import { GhostMark } from '../components/GhostMark';
import { MeshError, meshStyles as s } from '../components/MeshUI';
import { FadeIn, stagger } from '../components/Motion';
import { discoveryCopy } from '../components/NetworkStatus';
import { useDiscoveryStore } from '../state/discoveryStore';
import { useMeshStore } from '../state/meshStore';
import { colors } from '../theme/colors';
import type { MeshPeer } from '../native/mesh';
import { connectContact } from '../native/mesh';

type Person = { key: string; name: string; peer: MeshPeer | undefined };

function statusLine(peer: MeshPeer | undefined): string {
  if (!peer?.connected) return 'Not connected';
  if (peer.trust === 'TRUSTED') {
    const path = peer.connections.find(item => item.online);
    return path ? `Connected · ${path.label}` : 'Connected';
  }
  if (peer.confirmedRemote && !peer.confirmedLocal) return 'Wants to connect';
  if (peer.confirmedLocal) return 'Waiting for their acceptance';
  return 'Ready to connect';
}

export function NearbyScreen({
  onPair,
  onChat,
}: {
  onPair: (id: string) => void;
  onChat: (id: string) => void;
}) {
  const snapshot = useDiscoveryStore(state => state.snapshot);
  const mesh = useMeshStore(state => state.snapshot);
  const act = useMeshStore(state => state.act);
  const busy = useMeshStore(state => state.busy);
  const people: Person[] = [];
  let unnamed = 0;
  for (const sighting of snapshot?.peers ?? []) {
    const peer = mesh?.peers.find(p => p.id === sighting.publicId);
    const name = peer?.name ?? sighting.displayName;
    if (!name) unnamed += 1;
    else if (!people.some(person => person.peer?.id === peer?.id && peer))
      people.push({ key: sighting.token, name, peer });
  }
  for (const peer of mesh?.peers.filter(p => p.connected) ?? []) {
    if (!people.some(person => person.peer?.id === peer.id))
      people.push({ key: peer.id, name: peer.name, peer });
  }
  return (
    <>
      {people.length ? (
        people.map((person, index) => (
          <FadeIn key={person.key} delay={stagger(index)}>
            <View style={s.panel}>
              <View style={styles.row}>
                <View style={styles.avatar}>
                  <GhostMark size={32} dim />
                </View>
                <View style={styles.text}>
                  <Text numberOfLines={1} style={s.title}>
                    {person.name}
                  </Text>
                  <Text style={s.body}>{statusLine(person.peer)}</Text>
                </View>
              </View>
              {person.peer?.connected ? (
                <Button
                  label={
                    person.peer.trust === 'TRUSTED'
                      ? `Message ${person.name}`
                      : person.peer.confirmedRemote &&
                        !person.peer.confirmedLocal
                      ? `Accept ${person.name}`
                      : `Connect with ${person.name}`
                  }
                  disabled={busy}
                  onPress={async () => {
                    const peer = person.peer;
                    if (!peer) return;
                    if (peer.trust === 'TRUSTED') onChat(peer.id);
                    else if (await act(() => connectContact(peer.id, true)))
                      onPair(peer.id);
                  }}
                  variant={
                    person.peer.trust === 'TRUSTED' ? 'primary' : 'secondary'
                  }
                />
              ) : null}
            </View>
          </FadeIn>
        ))
      ) : (
        <View style={[s.panel, styles.empty]}>
          <GhostMark size={72} dim />
          <Text style={s.title}>
            {snapshot?.state === 'DISCOVERING'
              ? 'Quiet in the ghosthood'
              : discoveryCopy(snapshot?.state).title}
          </Text>
          <Text style={styles.emptyText}>
            {snapshot?.state === 'DISCOVERING'
              ? 'Open GhostNet on another phone nearby. Its name appears here.'
              : discoveryCopy(snapshot?.state).detail}
          </Text>
        </View>
      )}
      {unnamed ? (
        <Text accessibilityLiveRegion="polite" style={styles.more}>
          {unnamed === 1
            ? 'Finding the name of 1 more phone…'
            : `Finding the names of ${unnamed} more phones…`}
        </Text>
      ) : null}
      <MeshError />
    </>
  );
}
const styles = StyleSheet.create({
  row: { flexDirection: 'row', alignItems: 'center', gap: 14 },
  avatar: {
    width: 48,
    height: 48,
    backgroundColor: colors.accentSoft,
    borderRadius: 16,
    alignItems: 'center',
    justifyContent: 'center',
  },
  text: { flex: 1, gap: 4 },
  more: { color: colors.textMuted, fontSize: 13, textAlign: 'center' },
  empty: { alignItems: 'center', gap: 16, paddingVertical: 40 },
  emptyText: {
    color: colors.textMuted,
    fontSize: 14,
    lineHeight: 22,
    textAlign: 'center',
  },
});
