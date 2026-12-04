import React, { useCallback, useEffect, useState } from 'react';
import { AppState, PermissionsAndroid, Platform, Text } from 'react-native';
import { configureMesh } from '../native/mesh';
import { openAppSettings } from '../native/systemSettings';
import { useMeshStore } from '../state/meshStore';
import { Button } from './Button';
import { meshStyles as s } from './MeshUI';

const PERMISSION = 'android.permission.POST_NOTIFICATIONS' as const;
type Access = 'unknown' | 'granted' | 'ask' | 'blocked';

async function readAccess(): Promise<Access> {
  if (Platform.OS !== 'android') return 'granted';
  try {
    return (await PermissionsAndroid.check(PERMISSION)) ? 'granted' : 'ask';
  } catch {
    return 'unknown';
  }
}

/**
 * Notifications are requested only when the user asks for them here, with the reason stated
 * first. Android 13+ shows the system prompt; older versions need no permission. The alerts
 * themselves are posted by native code and never include private message text.
 */
export function AlertsPermission() {
  const [access, setAccess] = useState<Access>('unknown');
  const mesh = useMeshStore(state => state.snapshot);
  const act = useMeshStore(state => state.act);
  const busy = useMeshStore(state => state.busy);
  const refresh = useCallback(() => {
    readAccess().then(setAccess);
  }, []);
  useEffect(() => {
    refresh();
    const listener = AppState.addEventListener('change', state => {
      if (state === 'active') refresh();
    });
    return () => listener.remove();
  }, [refresh]);
  async function turnOn() {
    try {
      const result = await PermissionsAndroid.request(PERMISSION);
      setAccess(
        result === PermissionsAndroid.RESULTS.GRANTED
          ? 'granted'
          : result === PermissionsAndroid.RESULTS.NEVER_ASK_AGAIN
          ? 'blocked'
          : 'ask',
      );
    } catch {
      setAccess('unknown');
    }
  }
  if (access === 'unknown') return null;
  return (
    <>
      <Text accessibilityRole="header" style={s.title}>
        Alerts
      </Text>
      <Text accessibilityLiveRegion="polite" style={s.body}>
        {access === 'granted'
          ? mesh?.backgroundEnabled
            ? 'Alerts are on. You get a notification for connection requests, new messages and nearby broadcasts while GhostNet is in the background. Message text is never shown in a notification.'
            : 'Alerts are on, but nearby connections pause when GhostNet leaves the screen, so nothing can arrive in the background. Keep connections in background to be notified. Message text is never shown in a notification.'
          : access === 'blocked'
          ? 'Notifications are blocked. Only you can allow them in app settings.'
          : 'Get a notification for connection requests, new messages and nearby broadcasts while GhostNet is in the background. Message text is never shown in a notification.'}
      </Text>
      {access === 'ask' ? (
        <Button label="Turn on alerts" onPress={turnOn} />
      ) : null}
      {access === 'granted' && mesh && !mesh.backgroundEnabled ? (
        <Button
          label="Keep connections in background"
          disabled={busy}
          onPress={() =>
            act(() =>
              configureMesh(mesh.relayEnabled, mesh.emergencyMuted, true),
            )
          }
        />
      ) : null}
      {access === 'blocked' ? (
        <Button
          label="Open app settings"
          variant="secondary"
          onPress={openAppSettings}
        />
      ) : null}
    </>
  );
}
