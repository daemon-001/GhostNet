import React, { useState } from 'react';
import { FadeIn, PressableScale, stagger } from '../components/Motion';
import { StyleSheet, Text, View } from 'react-native';
import { Button } from '../components/Button';
import {
  DiscoveryControl,
  discoveryCopy,
} from '../components/DiscoveryControl';
import { GhostMark } from '../components/GhostMark';
import { MeshError, meshStyles as s } from '../components/MeshUI';
import { PageHeading, Tag } from '../components/ScreenUI';
import { useDiscoveryStore } from '../state/discoveryStore';
import { useMeshStore } from '../state/meshStore';
import { colors } from '../theme/colors';
import type { MeshPeer } from '../native/mesh';
import { connectContact } from '../native/mesh';
import { ConnectionHub } from '../components/ConnectionHub';
import { NearbyConnections } from '../components/NearbyConnections';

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
  const [selected, setSelected] = useState<string | null>(null);
  const active = snapshot?.state === 'DISCOVERING';
  const rows: {
    key: string;
    peer: MeshPeer | undefined;
    name: string;
    rssi: number | undefined;
    seen: boolean;
  }[] = (snapshot?.peers ?? []).map(sighting => ({
    key: sighting.token,
    peer: mesh?.peers.find(p => p.id === sighting.publicId),
    name:
      mesh?.peers.find(p => p.id === sighting.publicId)?.name ??
      sighting.displayName ??
      'Nearby phone',
    rssi: sighting.rssi,
    seen: sighting.state === 'DISCOVERED',
  }));
  for (const peer of mesh?.peers.filter(p => p.connected) ?? []) {
    if (!rows.some(row => row.peer?.id === peer.id))
      rows.push({
        key: peer.id,
        peer,
        name: peer.name,
        rssi: undefined as number | undefined,
        seen: false,
      });
  }
  return (
    <>
      <PageHeading
        eyebrow="PEOPLE, NOT SERVERS"
        title="Who’s out there?"
        detail="Find a person, send a request, and connect. Their chosen name appears when your phones meet."
      />
      <View style={styles.header}>
        <Tag
          label={
            active
              ? `SCANNING · ${snapshot?.remainingSeconds}s`
              : 'DISCOVERY OFF'
          }
          live={active}
        />
        <Text style={s.body}>
          {mesh ? mesh.peers.filter(p => p.connected).length : '—'} connected
        </Text>
      </View>
      <NearbyConnections />
      {rows.length ? (
        rows.map((row, index) => (
          <FadeIn key={row.key} delay={stagger(index)}>
            <View style={s.panel}>
              <PressableScale
                accessibilityRole="button"
                accessibilityLabel={`Inspect ${row.name}`}
                accessibilityState={{ expanded: selected === row.key }}
                onPress={() =>
                  setSelected(selected === row.key ? null : row.key)
                }
                style={({ pressed }) => [
                  styles.peerRow,
                  pressed ? styles.pressed : null,
                ]}
              >
                <View style={styles.avatar}>
                  <GhostMark size={36} dim />
                </View>
                <View style={styles.nameColumn}>
                  <Text style={s.title}>{row.name}</Text>
                  <Text style={s.body}>
                    {row.peer?.connected
                      ? row.peer.trust === 'TRUSTED'
                        ? 'Connected · saved contact'
                        : row.peer.confirmedRemote && !row.peer.confirmedLocal
                        ? 'Connection request received'
                        : row.peer.confirmedLocal
                        ? 'Waiting for their acceptance'
                        : 'Ready to connect'
                      : row.name === 'Nearby phone'
                      ? 'Learning their name…'
                      : row.seen
                      ? 'Discovered · not connected'
                      : 'Known · no recent sighting'}
                  </Text>
                </View>
                {row.rssi !== undefined ? (
                  <Text style={styles.signal}>{row.rssi} dBm</Text>
                ) : null}
              </PressableScale>
              {row.peer ? (
                <View style={styles.paths}>
                  {row.peer.connections
                    .filter(path => path.online || path.possible)
                    .map(path => (
                      <View
                        key={path.mode}
                        style={[
                          styles.path,
                          path.online ? styles.livePath : null,
                        ]}
                      >
                        <Text style={styles.pathText}>
                          {path.label} · {path.online ? 'Live' : 'Searching'}
                        </Text>
                      </View>
                    ))}
                  {row.peer.connected &&
                  !row.peer.connections.some(
                    path => path.possible || path.online,
                  ) ? (
                    <Text style={s.body}>Learning shared connections…</Text>
                  ) : null}
                </View>
              ) : null}
              {row.peer?.connected ? (
                <Button
                  label={
                    row.peer.trust === 'TRUSTED'
                      ? `Message ${row.name}`
                      : row.peer.confirmedRemote && !row.peer.confirmedLocal
                      ? `Accept ${row.name}`
                      : `Connect with ${row.name}`
                  }
                  disabled={busy}
                  onPress={async () => {
                    if (row.peer) {
                      if (row.peer.trust === 'TRUSTED') onChat(row.peer.id);
                      else if (
                        await act(() => connectContact(row.peer!.id, true))
                      )
                        onPair(row.peer.id);
                    }
                  }}
                  variant={
                    row.peer.trust === 'TRUSTED' ? 'primary' : 'secondary'
                  }
                />
              ) : row.name === 'Nearby phone' ? (
                <Text style={s.body}>
                  Keep the latest GhostNet open on both phones to exchange
                  names.
                </Text>
              ) : null}
              {selected === row.key ? (
                <>
                  <Text style={s.body}>
                    A name is chosen by the other person. Accept people you
                    recognize. You can compare identity details for extra
                    assurance.
                  </Text>
                  {row.peer ? (
                    <Text selectable style={styles.fingerprint}>
                      {row.peer.fingerprint}
                    </Text>
                  ) : null}
                  <Text style={s.body}>
                    Signal strength is a radio reading, not a distance.
                  </Text>
                  {row.peer ? (
                    <ConnectionHub peerId={row.peer.id} expanded />
                  ) : null}
                </>
              ) : null}
            </View>
          </FadeIn>
        ))
      ) : (
        <View style={[s.panel, styles.empty]}>
          <GhostMark size={78} dim />
          <Text style={s.title}>
            {active
              ? 'Quiet in the ghosthood'
              : 'Your people are one scan away'}
          </Text>
          <Text style={styles.emptyText}>
            {active
              ? 'Open discovery on another Android phone nearby. Its chosen name will appear after the phones connect.'
              : discoveryCopy(snapshot?.state).detail}
          </Text>
        </View>
      )}
      {!active && snapshot?.state !== 'IDLE' ? (
        <Text accessibilityLiveRegion="polite" style={s.body}>
          {discoveryCopy(snapshot?.state).title}
        </Text>
      ) : null}
      <DiscoveryControl />
      <MeshError />
      <Text style={s.body}>
        Your name is exchanged with nearby GhostNet phones during connection.
        The public Bluetooth broadcast carries a random alias.
      </Text>
    </>
  );
}
const styles = StyleSheet.create({
  paths: { flexDirection: 'row', flexWrap: 'wrap', gap: 8 },
  path: {
    borderWidth: 1,
    borderColor: colors.border,
    borderRadius: 10,
    paddingHorizontal: 10,
    paddingVertical: 7,
  },
  livePath: { backgroundColor: colors.accentSoft, borderColor: colors.accent },
  pathText: { color: colors.text, fontSize: 12, lineHeight: 18 },
  header: {
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'space-between',
    flexWrap: 'wrap',
    gap: 12,
  },
  peerRow: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: 12,
    minHeight: 64,
  },
  avatar: {
    width: 48,
    height: 48,
    backgroundColor: colors.accentSoft,
    borderRadius: 16,
    alignItems: 'center',
    justifyContent: 'center',
  },
  nameColumn: { flex: 1, gap: 6 },
  signal: { color: colors.accentText, fontSize: 11 },
  pressed: { opacity: 0.65 },
  fingerprint: {
    fontFamily: 'monospace',
    color: colors.accentText,
    fontSize: 15,
    lineHeight: 25,
  },
  empty: { alignItems: 'center', gap: 24, paddingVertical: 40 },
  emptyText: {
    color: colors.textMuted,
    fontSize: 14,
    lineHeight: 23,
    textAlign: 'center',
  },
});
