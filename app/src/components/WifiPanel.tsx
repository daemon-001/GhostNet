import React, { useEffect, useState } from 'react';
import { AppState, Linking, Text, View } from 'react-native';
import type { NativeWifiSnapshot } from '../native/NativeGhostNet';
import { callNative, GhostNetError, nativeModule } from '../native/ghostnet';
import { Button } from './Button';
import { meshStyles as s } from './MeshUI';

function parseWifi(raw: NativeWifiSnapshot): NativeWifiSnapshot {
  if (
    !raw ||
    ![
      'IDLE',
      'READY',
      'DISCOVERING',
      'CONNECTING',
      'CONNECTED',
      'DISABLED',
      'UNSUPPORTED',
      'PERMISSION_REQUIRED',
      'PERMISSION_DENIED',
      'ERROR',
    ].includes(raw.state) ||
    !Array.isArray(raw.peers) ||
    raw.peers.length > 32 ||
    raw.peers.some(p => !/^[a-f0-9]{16}$/.test(p)) ||
    !Number.isInteger(raw.remainingSeconds) ||
    raw.remainingSeconds < 0 ||
    raw.remainingSeconds > 60
  )
    throw new GhostNetError('INVALID_NATIVE_DATA', 'Invalid Wi-Fi state');
  return raw;
}
export function WifiPanel() {
  const [snapshot, setSnapshot] = useState<NativeWifiSnapshot | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  useEffect(() => {
    let mounted = true;
    let remove = () => {};
    const refresh = () =>
      callNative(async () => parseWifi(await nativeModule().getWifiState()))
        .then(value => {
          if (mounted) setSnapshot(value);
        })
        .catch(() => {
          if (mounted) setError('Wi-Fi status is unavailable.');
        });
    try {
      const subscription = nativeModule().onWifiStateChanged(value => {
        try {
          if (mounted) setSnapshot(parseWifi(value));
        } catch {
          /* Explicit refresh reports invalid data. */
        }
      });
      remove = () => subscription.remove();
    } catch {
      /* Refresh reports missing module. */
    }
    refresh();
    const app = AppState.addEventListener('change', state => {
      if (state === 'active') refresh();
    });
    return () => {
      mounted = false;
      remove();
      app.remove();
    };
  }, []);
  async function act(action: () => Promise<NativeWifiSnapshot>) {
    if (busy) return;
    setBusy(true);
    setError('');
    try {
      setSnapshot(parseWifi(await callNative(action)));
    } catch (e) {
      const code = e instanceof GhostNetError ? e.code : 'UNKNOWN';
      setError(
        code === 'SCAN_COOLDOWN'
          ? 'Wait ten seconds between scans, then try again.'
          : 'Wi-Fi could not complete that action. Check Wi-Fi and nearby-device access, then retry.',
      );
    } finally {
      setBusy(false);
    }
  }
  async function discover() {
    await act(async () => {
      let status = parseWifi(await nativeModule().getWifiState());
      if (['PERMISSION_REQUIRED', 'PERMISSION_DENIED'].includes(status.state))
        status = parseWifi(await nativeModule().requestWifiPermissions());
      if (
        !['PERMISSION_REQUIRED', 'PERMISSION_DENIED', 'UNSUPPORTED'].includes(
          status.state,
        )
      )
        status = await nativeModule().startWifiDiscovery();
      return status;
    });
  }
  const active =
    snapshot &&
    ['READY', 'DISCOVERING', 'CONNECTING', 'CONNECTED'].includes(
      snapshot.state,
    );
  return (
    <View style={s.panel}>
      <Text accessibilityRole="header" style={s.title}>
        Try Wi-Fi Direct
      </Text>
      <Text style={s.body}>
        An optional local link on supported Android 13+ phones. Allow Nearby
        Wi-Fi Devices when asked; no internet connection is needed. Phone names
        appear after identity exchange.
      </Text>
      <Text style={s.label}>
        {snapshot?.state === 'DISCOVERING'
          ? `DISCOVERING · ${snapshot.remainingSeconds}s`
          : snapshot?.state.replace(/_/g, ' ') ?? 'CHECKING WI-FI'}
      </Text>
      {snapshot?.state === 'UNSUPPORTED' ? (
        <Text style={s.body}>Wi-Fi Direct is unavailable on this device.</Text>
      ) : (
        <Button
          label={busy ? 'One moment…' : 'Find Wi-Fi phones'}
          disabled={busy || !snapshot}
          onPress={discover}
          variant="secondary"
        />
      )}
      {snapshot?.peers.map((token, index) => (
        <Button
          key={token}
          label={`Connect nearby Wi-Fi phone ${index + 1}`}
          disabled={busy}
          onPress={() => act(() => nativeModule().connectWifiPeer(token))}
          variant="secondary"
        />
      ))}
      {active ? (
        <Button
          label="Stop Wi-Fi link"
          disabled={busy}
          onPress={() => act(() => nativeModule().stopWifi())}
          variant="secondary"
        />
      ) : null}
      {snapshot?.errorCode === 'LOCATION_MODE_REQUIRED' ? (
        <>
          <Text style={s.body}>
            Android requires Location Mode to discover Wi-Fi services. GhostNet
            does not read your location.
          </Text>
          <Button
            label="Open location settings"
            variant="secondary"
            onPress={() => {
              Linking.sendIntent(
                'android.settings.LOCATION_SOURCE_SETTINGS',
              ).catch(() => setError('Open Location settings on your phone.'));
            }}
          />
        </>
      ) : null}
      {snapshot?.state === 'DISABLED' ? (
        <Button
          label="Open Wi-Fi settings"
          variant="secondary"
          onPress={() => {
            Linking.sendIntent('android.settings.WIFI_SETTINGS').catch(() =>
              setError('Open Wi-Fi settings on your phone.'),
            );
          }}
        />
      ) : null}
      {snapshot?.errorCode === 'PERMISSION_BLOCKED' ? (
        <Button
          label="Open app settings for Wi-Fi"
          variant="secondary"
          onPress={() => {
            Linking.openSettings().catch(() =>
              setError('Open GhostNet permissions in your phone’s Settings.'),
            );
          }}
        />
      ) : null}
      {error ? (
        <Text accessibilityLiveRegion="polite" style={s.error}>
          {error}
        </Text>
      ) : null}
    </View>
  );
}
