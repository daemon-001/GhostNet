import React from 'react';
import { Text, View } from 'react-native';
import { MeshError, MeshLoading, SettingRow, meshStyles as s } from './MeshUI';
import { configureMesh } from '../native/mesh';
import { useMeshStore } from '../state/meshStore';
import { AlertsPermission } from './AlertsPermission';
export function NetworkControls() {
  const snapshot = useMeshStore(state => state.snapshot);
  const busy = useMeshStore(state => state.busy);
  const act = useMeshStore(state => state.act);
  if (!snapshot)
    return (
      <>
        <MeshLoading />
        <MeshError />
      </>
    );
  return (
    <View style={s.panel}>
      <Text accessibilityRole="header" style={s.title}>
        Network controls
      </Text>
      <SettingRow
        label="Relay encrypted packets"
        detail="Help carry messages. Private message contents stay encrypted for their recipient."
        value={snapshot.relayEnabled}
        disabled={busy}
        onChange={value =>
          act(() =>
            configureMesh(
              value,
              snapshot.emergencyMuted,
              snapshot.backgroundEnabled,
            ),
          )
        }
      />
      <SettingRow
        label="Mute nearby broadcasts"
        detail="Hide public reports and stop forwarding them."
        value={snapshot.emergencyMuted}
        disabled={busy}
        onChange={value =>
          act(() =>
            configureMesh(
              snapshot.relayEnabled,
              value,
              snapshot.backgroundEnabled,
            ),
          )
        }
      />
      <SettingRow
        label="Keep connections in background"
        detail="Keep active links working when you leave. Android shows a background activity indicator; battery limits still apply."
        value={snapshot.backgroundEnabled}
        disabled={busy}
        onChange={value =>
          act(() =>
            configureMesh(
              snapshot.relayEnabled,
              snapshot.emergencyMuted,
              value,
            ),
          )
        }
      />
      <AlertsPermission />
      <MeshError />
    </View>
  );
}
