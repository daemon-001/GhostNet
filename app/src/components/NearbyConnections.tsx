import React, { useState } from 'react';
import { Pressable, StyleSheet, Text, View } from 'react-native';
import { connectionModes } from '../native/connectionModes';
import type { ConnectionMode } from '../native/connectionModes';
import {
  startConnection,
  stopConnection,
  connectionError,
} from '../native/connections';
import { useConnectionsStore } from '../state/connectionsStore';
import { colors } from '../theme/colors';
import { ConnectionHub } from './ConnectionHub';

export function NearbyConnections() {
  const snapshot = useConnectionsStore(state => state.snapshot);
  const busy = useConnectionsStore(state => state.busy);
  const error = useConnectionsStore(state => state.errorCode);
  const act = useConnectionsStore(state => state.act);
  const [pending, setPending] = useState<ConnectionMode | null>(null);
  const [advanced, setAdvanced] = useState(false);
  return (
    <View style={styles.panel}>
      <View style={styles.heading}>
        <View style={styles.flex}>
          <Text style={styles.title}>Connect your way.</Text>
          <Text style={styles.detail}>
            Auto keeps the best shared path. Enabled modes reconnect when you
            return.
          </Text>
        </View>
      </View>
      <View style={styles.grid}>
        {connectionModes.map(mode => {
          const adapter = snapshot?.adapters.find(
            item => item.mode === mode.id,
          );
          const enabled = adapter?.enabled === true;
          const unsupported = adapter?.state === 'UNSUPPORTED';
          const waiting = adapter?.state === 'DISABLED';
          return (
            <Pressable
              key={mode.id}
              accessibilityRole="switch"
              accessibilityLabel={`Enable ${mode.label}`}
              accessibilityState={{
                checked: enabled,
                disabled: busy || !adapter || unsupported,
              }}
              disabled={busy || !adapter || unsupported}
              onPress={async () => {
                setPending(mode.id);
                await act(() =>
                  enabled ? stopConnection(mode.id) : startConnection(mode.id),
                );
                setPending(null);
              }}
              style={({ pressed }) => [
                styles.mode,
                enabled ? styles.enabled : null,
                unsupported ? styles.unsupported : null,
                pressed ? styles.pressed : null,
              ]}
            >
              <View style={[styles.dot, enabled ? styles.onDot : null]} />
              <Text style={styles.label}>{mode.label}</Text>
              <Text style={styles.status}>
                {pending === mode.id
                  ? 'One moment…'
                  : unsupported
                  ? 'Unavailable'
                  : enabled && waiting
                  ? 'Waiting for radio'
                  : enabled
                  ? 'On · auto reconnect'
                  : 'Off'}
              </Text>
            </Pressable>
          );
        })}
      </View>
      {error ? (
        <Text accessibilityLiveRegion="polite" style={styles.error}>
          {connectionError(error)}
        </Text>
      ) : null}
      <Pressable
        accessibilityRole="button"
        accessibilityLabel="Nearby connection settings"
        accessibilityState={{ expanded: advanced }}
        onPress={() => setAdvanced(!advanced)}
        style={styles.settings}
      >
        <Text style={styles.settingsText}>
          {advanced
            ? 'Hide connection settings'
            : 'Hotspot, pairing & connection settings'}
        </Text>
        <Text style={styles.settingsText}>{advanced ? '−' : '+'}</Text>
      </Pressable>
      {advanced ? <ConnectionHub expanded /> : null}
    </View>
  );
}

const styles = StyleSheet.create({
  panel: { gap: 16 },
  heading: { flexDirection: 'row', alignItems: 'center', gap: 12 },
  flex: { flex: 1, gap: 6 },
  title: { color: colors.text, fontSize: 19, fontWeight: '600' },
  detail: { color: colors.textMuted, fontSize: 13, lineHeight: 20 },
  grid: { flexDirection: 'row', flexWrap: 'wrap', gap: 8 },
  mode: {
    width: '31%',
    flexGrow: 1,
    minHeight: 100,
    borderRadius: 18,
    padding: 12,
    gap: 8,
    borderWidth: 1,
    borderColor: colors.border,
    backgroundColor: colors.surface,
  },
  enabled: { borderColor: colors.accent, backgroundColor: colors.accentSoft },
  dot: {
    width: 7,
    height: 7,
    borderRadius: 4,
    backgroundColor: colors.textMuted,
  },
  onDot: { backgroundColor: colors.success },
  label: {
    color: colors.text,
    fontSize: 13,
    lineHeight: 19,
    fontWeight: '600',
  },
  status: { color: colors.textMuted, fontSize: 11, lineHeight: 16 },
  unsupported: { opacity: 0.5 },
  pressed: { opacity: 0.7 },
  settings: {
    minHeight: 44,
    flexDirection: 'row',
    gap: 12,
    alignItems: 'center',
    justifyContent: 'space-between',
  },
  settingsText: {
    color: colors.accentText,
    fontSize: 13,
    lineHeight: 20,
    fontWeight: '500',
    flexShrink: 1,
  },
  error: { color: colors.errorText, fontSize: 13, lineHeight: 20 },
});
