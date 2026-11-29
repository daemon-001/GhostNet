import React from 'react';
import { Pressable, StyleSheet, Text, View } from 'react-native';
import {
  DiscoveryControl,
  discoveryCopy,
} from '../components/DiscoveryControl';
import { Icon } from '../components/Icon';
import { Radar } from '../components/Radar';
import { PageHeading, SectionHeading, Tag } from '../components/ScreenUI';
import { useDiscoveryStore } from '../state/discoveryStore';
import { colors } from '../theme/colors';

export function NetworkScreen({
  onNearby,
  onIdentity,
  onEmergency,
}: {
  onNearby: () => void;
  onIdentity: () => void;
  onEmergency: () => void;
}) {
  const snapshot = useDiscoveryStore(s => s.snapshot);
  const active = snapshot?.state === 'DISCOVERING';
  const copy = discoveryCopy(snapshot?.state);
  const count = snapshot?.peers.filter(p => p.state === 'DISCOVERED').length;
  const status = !snapshot
    ? 'CHECKING'
    : snapshot.state === 'DISABLED'
    ? 'BLUETOOTH OFF'
    : snapshot.state === 'UNSUPPORTED'
    ? 'NO RADIO'
    : snapshot.state.startsWith('PERMISSION')
    ? 'ACCESS NEEDED'
    : snapshot.state === 'ERROR'
    ? 'RADIO ERROR'
    : 'STANDBY';
  return (
    <>
      <PageHeading
        eyebrow="CONNECTION, WITHOUT THE CLOUD"
        title={'Go off-grid.\nStay in reach.'}
        detail="Your people. No internet required."
      />
      <View style={styles.networkCard}>
        <View style={styles.cardHeader}>
          <Text style={styles.cardLabel}>YOUR LOCAL NETWORK</Text>
          <Tag
            label={
              active ? `${snapshot?.remainingSeconds}s · SCANNING` : status
            }
            live={active}
          />
        </View>
        <Radar active={active} compact />
        <View style={styles.status}>
          <Text accessibilityRole="header" style={styles.statusTitle}>
            {copy.title}
          </Text>
          <Text style={styles.statusDetail}>{copy.detail}</Text>
        </View>
        <DiscoveryControl />
        <View style={styles.metrics}>
          <View style={styles.metric}>
            <Text style={styles.metricValue}>{count ?? '—'}</Text>
            <Text style={styles.metricLabel}>Discovered nearby</Text>
          </View>
          <View style={styles.metricDivider} />
          <View style={styles.metric}>
            <Text style={styles.metricValue}>
              {snapshot ? (snapshot.advertising ? 'Visible' : 'Hidden') : '—'}
            </Text>
            <Text style={styles.metricLabel}>Your radio presence</Text>
          </View>
        </View>
        <Text style={styles.caption}>
          No internet. No account. Just nearby phones.
        </Text>
      </View>
      <SectionHeading title="Make a connection" aside="START HERE" />
      <Pressable
        accessibilityRole="button"
        accessibilityLabel="Open nearby broadcasts"
        onPress={onEmergency}
        style={({ pressed }) => [
          styles.action,
          pressed ? styles.pressed : null,
        ]}
      >
        <Icon name="message" color={colors.emergency} />
        <View style={styles.actionText}>
          <Text style={styles.actionTitle}>Nearby broadcasts</Text>
          <Text style={styles.actionDetail}>
            Public reports with a limited local reach
          </Text>
        </View>
        <Icon name="arrow" />
      </Pressable>
      <Pressable
        accessibilityRole="button"
        accessibilityLabel="Explore nearby devices"
        onPress={onNearby}
        style={({ pressed }) => [
          styles.action,
          pressed ? styles.pressed : null,
        ]}
      >
        <View style={styles.actionIcon}>
          <Icon name="nearby" color={colors.accentText} />
        </View>
        <View style={styles.actionText}>
          <Text style={styles.actionTitle}>Find your people</Text>
          <Text style={styles.actionDetail}>
            See real GhostNet broadcasts around you
          </Text>
        </View>
        <Icon name="arrow" />
      </Pressable>
      <Pressable
        accessibilityRole="button"
        accessibilityLabel="View your identity"
        onPress={onIdentity}
        style={({ pressed }) => [
          styles.identityNote,
          pressed ? styles.pressed : null,
        ]}
      >
        <Icon name="shield" color={colors.accentText} />
        <View style={styles.actionText}>
          <Text style={styles.noteTitle}>
            Your identity stays on this phone
          </Text>
          <Text style={styles.noteDetail}>
            No phone number, email, or cloud account.
          </Text>
        </View>
      </Pressable>
    </>
  );
}
const styles = StyleSheet.create({
  networkCard: {
    backgroundColor: colors.surface,
    borderColor: colors.border,
    borderWidth: 1,
    borderRadius: 24,
    padding: 20,
    gap: 16,
    overflow: 'hidden',
  },
  cardHeader: {
    flexDirection: 'row',
    justifyContent: 'space-between',
    alignItems: 'center',
    gap: 8,
    flexWrap: 'wrap',
  },
  cardLabel: {
    color: colors.textMuted,
    fontSize: 10,
    fontWeight: '600',
    letterSpacing: 1.5,
  },
  status: { alignItems: 'center', gap: 8 },
  statusTitle: {
    color: colors.text,
    fontSize: 21,
    fontWeight: '600',
    textAlign: 'center',
    letterSpacing: -0.4,
  },
  statusDetail: {
    color: colors.textMuted,
    textAlign: 'center',
    fontSize: 14,
    lineHeight: 21,
    maxWidth: 340,
  },
  metrics: {
    flexDirection: 'row',
    paddingVertical: 16,
    borderTopWidth: 1,
    borderBottomWidth: 1,
    borderColor: colors.border,
    gap: 16,
  },
  metric: { flex: 1, alignItems: 'center', gap: 5 },
  metricValue: {
    color: colors.text,
    fontSize: 24,
    fontWeight: '600',
    letterSpacing: -0.7,
  },
  metricLabel: { color: colors.textMuted, fontSize: 11, textAlign: 'center' },
  metricDivider: { width: 1, backgroundColor: colors.border },
  caption: {
    color: colors.textMuted,
    fontSize: 11,
    textAlign: 'center',
    marginTop: -8,
  },
  action: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: 14,
    padding: 16,
    backgroundColor: colors.surface,
    borderWidth: 1,
    borderColor: colors.border,
    borderRadius: 18,
    minHeight: 88,
  },
  actionIcon: {
    width: 46,
    height: 46,
    alignItems: 'center',
    justifyContent: 'center',
    backgroundColor: colors.accentSoft,
    borderRadius: 14,
  },
  actionText: { flex: 1, gap: 5 },
  actionTitle: { color: colors.text, fontSize: 16, fontWeight: '600' },
  actionDetail: { color: colors.textMuted, fontSize: 12, lineHeight: 19 },
  identityNote: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: 12,
    paddingVertical: 12,
    minHeight: 64,
  },
  noteTitle: { color: colors.text, fontSize: 13, fontWeight: '500' },
  noteDetail: { color: colors.textMuted, fontSize: 12, lineHeight: 18 },
  pressed: { opacity: 0.65 },
});
