import React from 'react';
import { Linking, StyleSheet, Text, View } from 'react-native';
import { Button } from './Button';
import { colors } from '../theme/colors';
import { useConnectionsStore } from '../state/connectionsStore';
import { useDiscoveryStore } from '../state/discoveryStore';

export function discoveryCopy(state?: string): {
  title: string;
  detail: string;
} {
  switch (state) {
    case 'DISCOVERING':
      return {
        title: 'Listening for ghosts',
        detail:
          'Keep GhostNet open on both phones. Nearby sightings will appear here.',
      };
    case 'PERMISSION_REQUIRED':
      return {
        title: 'A little permission to haunt',
        detail:
          'Allow Nearby Devices to find other GhostNet phones. No location access is requested.',
      };
    case 'PERMISSION_DENIED':
      return {
        title: 'Let your ghost out',
        detail:
          'Nearby Devices access is off. Allow it in app settings to discover other GhostNet phones.',
      };
    case 'DISABLED':
      return {
        title: 'Bluetooth is off',
        detail:
          'GhostNet asks Android to turn it back on. Approve the prompt and nearby phones will appear.',
      };
    case 'UNSUPPORTED':
      return {
        title: 'No Bluetooth LE radio found',
        detail:
          'Try GhostNet on an Android phone with Bluetooth LE. Your identity still works here.',
      };
    case 'ERROR':
      return {
        title: 'A bump in the airwaves',
        detail: 'Discovery paused. GhostNet will try again on its own.',
      };
    case 'IDLE':
      return {
        title: 'Getting ready',
        detail:
          'GhostNet finds nearby phones and builds a local network by itself.',
      };
    default:
      return {
        title: 'Checking your radios',
        detail: 'Reading Bluetooth and Wi-Fi availability from this device.',
      };
  }
}

const roles: Record<string, string> = {
  SEARCHING: 'Looking for people',
  ROOT: 'Hosting a network',
  HUB: 'Extending the network',
  LEAF: 'Joined a network',
};

function radioLabel(on: boolean | undefined): string {
  if (on === undefined) return 'Checking';
  return on ? 'On' : 'Off, asking Android to turn it on';
}

/**
 * Read-only view of what native code is doing. There is deliberately no radio or mode switch:
 * GhostNet enables and repairs its own connections. The only action offered is opening app
 * settings when Android permanently blocked Nearby access, because only the user can undo that.
 */
export function NetworkStatus() {
  const discovery = useDiscoveryStore(state => state.snapshot);
  const connections = useConnectionsStore(state => state.snapshot);
  const blocked = discovery?.errorCode === 'PERMISSION_BLOCKED';
  const bluetoothOn =
    connections?.bluetoothOn ??
    (discovery ? discovery.state !== 'DISABLED' : undefined);
  const hasRole = connections?.role !== undefined;
  return (
    <View style={styles.content}>
      <View
        accessible
        accessibilityLabel={`Bluetooth: ${radioLabel(bluetoothOn)}`}
      >
        <StatusRow label="Bluetooth" value={radioLabel(bluetoothOn)} />
      </View>
      <View
        accessible
        accessibilityLabel={`Wi-Fi: ${radioLabel(connections?.wifiOn)}`}
      >
        <StatusRow label="Wi-Fi" value={radioLabel(connections?.wifiOn)} />
      </View>
      {hasRole ? (
        <StatusRow
          label="Network role"
          value={roles[connections?.role ?? 'SEARCHING']}
        />
      ) : null}
      {blocked ? (
        <>
          <Text accessibilityLiveRegion="polite" style={styles.error}>
            Nearby Devices access is blocked. Only you can change this in app
            settings.
          </Text>
          <Button
            label="Open app settings"
            variant="secondary"
            onPress={() => {
              Linking.openSettings().catch(() => undefined);
            }}
          />
        </>
      ) : null}
      {discovery?.errorCode?.startsWith('ADVERTISE_FAILED') ? (
        <Text accessibilityLiveRegion="polite" style={styles.note}>
          This phone can look for others but could not make itself visible. It
          will try again.
        </Text>
      ) : null}
      {discovery?.state === 'DISCOVERING' && !discovery.canAdvertise ? (
        <Text style={styles.note}>
          Scan only: this radio cannot broadcast its presence.
        </Text>
      ) : null}
    </View>
  );
}

function StatusRow({ label, value }: { label: string; value: string }) {
  return (
    <View style={styles.row}>
      <Text style={styles.label}>{label}</Text>
      <Text style={styles.value}>{value}</Text>
    </View>
  );
}

const styles = StyleSheet.create({
  content: { gap: 10 },
  row: {
    flexDirection: 'row',
    justifyContent: 'space-between',
    alignItems: 'center',
    gap: 12,
  },
  label: { color: colors.textMuted, fontSize: 13 },
  value: {
    color: colors.text,
    fontSize: 13,
    fontWeight: '600',
    flexShrink: 1,
    textAlign: 'right',
  },
  error: { color: colors.errorText, fontSize: 14, lineHeight: 21 },
  note: { color: colors.textMuted, fontSize: 13, lineHeight: 20 },
});
