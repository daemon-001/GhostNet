import React, { useState } from 'react';
import { Pressable, StyleSheet, Text, View } from 'react-native';
import {
  DiscoveryControl,
  discoveryCopy,
} from '../components/DiscoveryControl';
import { GhostMark } from '../components/GhostMark';
import { Icon } from '../components/Icon';
import { PageHeading, Tag } from '../components/ScreenUI';
import { useDiscoveryStore } from '../state/discoveryStore';
import { colors } from '../theme/colors';

export function NearbyScreen() {
  const snapshot = useDiscoveryStore(s => s.snapshot);
  const [selected, setSelected] = useState<string | null>(null);
  const copy = discoveryCopy(snapshot?.state);
  const active = snapshot?.state === 'DISCOVERING';
  const peers = snapshot?.peers ?? [];
  return (
    <>
      <PageHeading
        eyebrow="PEOPLE, NOT SERVERS"
        title="Who’s out there?"
        detail="Find other GhostNet phones over Bluetooth. A sighting is the first hello, not a verified connection."
      />
      <View style={styles.scanHeader}>
        <Tag
          label={
            active
              ? `SCANNING · ${snapshot?.remainingSeconds}s`
              : 'DISCOVERY OFF'
          }
          live={active}
        />
        <Text style={styles.count}>
          {snapshot ? peers.filter(p => p.state === 'DISCOVERED').length : '—'}{' '}
          discovered
        </Text>
      </View>
      {peers.length ? (
        <View style={styles.list}>
          {peers.map(peer => (
            <Pressable
              key={peer.token}
              accessibilityRole="button"
              accessibilityLabel={`Inspect Ghost ${peer.token.slice(0, 6)}`}
              accessibilityState={{ expanded: selected === peer.token }}
              onPress={() =>
                setSelected(selected === peer.token ? null : peer.token)
              }
              style={({ pressed }) => [
                styles.peer,
                pressed ? styles.pressed : null,
              ]}
            >
              <View style={styles.peerRow}>
                <View style={styles.avatar}>
                  <GhostMark size={34} dim />
                </View>
                <View style={styles.peerName}>
                  <Text style={styles.name}>
                    Ghost {peer.token.slice(0, 6)}
                  </Text>
                  <Text style={styles.meta}>
                    {peer.state === 'DISCOVERED'
                      ? 'Discovered · identity unverified'
                      : 'Known · no recent sighting'}
                  </Text>
                </View>
                <Text style={styles.rssi}>{peer.rssi} dBm</Text>
              </View>
              {selected === peer.token ? (
                <View style={styles.expanded}>
                  <Text selectable style={styles.token}>
                    Session alias: {peer.token}
                  </Text>
                  <Text style={styles.meta}>
                    Signal strength doesn’t tell you how far away someone is.
                    This sighting is unverified. Connecting, secure pairing, and
                    messaging are coming in a future build.
                  </Text>
                </View>
              ) : null}
            </Pressable>
          ))}
        </View>
      ) : (
        <View style={styles.empty}>
          <View style={styles.emptyGhost}>
            <GhostMark size={72} dim />
          </View>
          <Text accessibilityRole="header" style={styles.emptyTitle}>
            {active
              ? 'Quiet in the ghosthood'
              : 'Your people are one scan away'}
          </Text>
          <Text style={styles.detail}>
            {active
              ? 'No GhostNet broadcasts spotted yet. Open discovery on a second Android phone and keep it nearby.'
              : copy.detail}
          </Text>
        </View>
      )}
      {!active && snapshot?.state !== 'IDLE' ? (
        <Text accessibilityLiveRegion="polite" style={styles.state}>
          {copy.title}
        </Text>
      ) : null}
      <DiscoveryControl />
      <View style={styles.tip}>
        <Icon name="shield" color={colors.accentText} />
        <Text style={styles.tipText}>
          Only GhostNet broadcasts appear here. Each scan uses a fresh random
          alias; your name and identity keys are never broadcast.
        </Text>
      </View>
      <Text style={styles.footnote}>
        Discovery is experimental and works while GhostNet is open. Range
        depends on your surroundings.
      </Text>
    </>
  );
}
const styles = StyleSheet.create({
  scanHeader: {
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'space-between',
    gap: 12,
    flexWrap: 'wrap',
  },
  count: { color: colors.textMuted, fontSize: 12 },
  list: { gap: 12 },
  peer: {
    backgroundColor: colors.surface,
    borderWidth: 1,
    borderColor: colors.border,
    borderRadius: 20,
    padding: 16,
    gap: 16,
  },
  peerRow: { flexDirection: 'row', alignItems: 'center', gap: 12 },
  avatar: {
    width: 48,
    height: 48,
    backgroundColor: colors.accentSoft,
    borderRadius: 16,
    alignItems: 'center',
    justifyContent: 'center',
  },
  peerName: { flex: 1, gap: 6 },
  name: { color: colors.text, fontSize: 16, fontWeight: '600' },
  meta: { color: colors.textMuted, fontSize: 12, lineHeight: 20 },
  rssi: { color: colors.accentText, fontSize: 12 },
  expanded: {
    borderTopWidth: 1,
    borderColor: colors.border,
    paddingTop: 16,
    gap: 10,
  },
  token: { color: colors.text, fontFamily: 'monospace', fontSize: 12 },
  pressed: { opacity: 0.7 },
  empty: {
    backgroundColor: colors.surface,
    borderWidth: 1,
    borderColor: colors.border,
    borderRadius: 24,
    padding: 28,
    paddingVertical: 40,
    alignItems: 'center',
    gap: 16,
  },
  emptyGhost: {
    backgroundColor: colors.accentSoft,
    width: 112,
    height: 112,
    borderRadius: 56,
    alignItems: 'center',
    justifyContent: 'center',
    marginBottom: 8,
  },
  emptyTitle: {
    color: colors.text,
    fontSize: 21,
    fontWeight: '600',
    textAlign: 'center',
    letterSpacing: -0.5,
  },
  detail: {
    color: colors.textMuted,
    fontSize: 14,
    lineHeight: 23,
    textAlign: 'center',
  },
  state: { color: colors.accentText, fontSize: 15 },
  tip: {
    flexDirection: 'row',
    alignItems: 'flex-start',
    gap: 12,
    padding: 16,
    borderRadius: 16,
    backgroundColor: colors.accentSoft,
  },
  tipText: { flex: 1, color: colors.textMuted, fontSize: 13, lineHeight: 21 },
  footnote: { color: colors.textMuted, fontSize: 12, lineHeight: 19 },
});
