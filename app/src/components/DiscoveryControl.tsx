import React, { useState } from 'react';
import { Linking, StyleSheet, Text, View } from 'react-native';
import { Button } from './Button';
import { colors } from '../theme/colors';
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
          'Allow Nearby Devices to find other GhostNet phones over Bluetooth. No location access is requested.',
      };
    case 'PERMISSION_DENIED':
      return {
        title: 'Let your ghost out',
        detail:
          'Nearby Devices access is off. Allow it to discover other GhostNet phones.',
      };
    case 'DISABLED':
      return {
        title: 'Your radio is taking a nap',
        detail: 'Turn on Bluetooth, then come back and start discovery.',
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
        detail: 'Discovery stopped. Wait a moment, then try again.',
      };
    case 'IDLE':
      return {
        title: 'Ready when you are',
        detail:
          'Enable discovery to find people nearby. Your enabled connections automatically retry when a phone returns.',
      };
    default:
      return {
        title: 'Checking your radio',
        detail: 'Reading Bluetooth availability from this device.',
      };
  }
}

export function DiscoveryControl() {
  const snapshot = useDiscoveryStore(s => s.snapshot);
  const busy = useDiscoveryStore(s => s.busy);
  const error = useDiscoveryStore(s => s.errorCode);
  const toggle = useDiscoveryStore(s => s.toggle);
  const refresh = useDiscoveryStore(s => s.refresh);
  const [settingsError, setSettingsError] = useState(false);
  const state = snapshot?.state;
  const blocked = snapshot?.errorCode === 'PERMISSION_BLOCKED';
  async function openSettings() {
    try {
      setSettingsError(false);
      if (state === 'DISABLED')
        await Linking.sendIntent('android.settings.BLUETOOTH_SETTINGS');
      else await Linking.openSettings();
    } catch {
      setSettingsError(true);
    }
  }
  const label = busy
    ? 'One moment…'
    : state === 'DISCOVERING'
    ? 'Stop discovery'
    : state === 'DISABLED'
    ? 'Open Bluetooth settings'
    : blocked
    ? 'Open app settings'
    : state === 'PERMISSION_DENIED'
    ? 'Allow nearby devices'
    : !snapshot || error
    ? 'Check radio again'
    : 'Find nearby devices';
  return (
    <View style={styles.content}>
      {state !== 'UNSUPPORTED' ? (
        <Button
          label={label}
          disabled={busy}
          variant={state === 'DISCOVERING' ? 'secondary' : 'primary'}
          onPress={() => {
            if (state === 'DISABLED' || blocked) openSettings();
            else if (!snapshot || error) refresh();
            else toggle();
          }}
        />
      ) : null}
      {snapshot?.errorCode === 'SCAN_COOLDOWN' ? (
        <Text accessibilityLiveRegion="polite" style={styles.error}>
          Give the radio ten seconds between scans, then try again.
        </Text>
      ) : null}
      {snapshot?.errorCode?.startsWith('ADVERTISE_FAILED') ? (
        <Text accessibilityLiveRegion="polite" style={styles.error}>
          You can look for phones, but this device could not make itself
          visible. Try another scan.
        </Text>
      ) : null}
      {state === 'DISCOVERING' && !snapshot?.canAdvertise ? (
        <Text style={styles.note}>
          Scan only: this radio cannot broadcast its presence.
        </Text>
      ) : null}
      {error ? (
        <Text accessibilityLiveRegion="polite" style={styles.error}>
          Could not read your radio. Tap “Check radio again” to retry.
        </Text>
      ) : null}
      {settingsError ? (
        <Text accessibilityLiveRegion="polite" style={styles.error}>
          Open your phone’s Settings to change Bluetooth or Nearby Devices
          access.
        </Text>
      ) : null}
    </View>
  );
}
const styles = StyleSheet.create({
  content: { gap: 12 },
  error: { color: colors.errorText, fontSize: 14, lineHeight: 21 },
  note: { color: colors.textMuted, fontSize: 13, lineHeight: 20 },
});
