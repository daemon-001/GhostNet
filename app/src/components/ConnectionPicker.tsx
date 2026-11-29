import React, { useState } from 'react';
import {
  Modal,
  Pressable,
  ScrollView,
  StyleSheet,
  Text,
  View,
} from 'react-native';
import { useSafeAreaInsets } from 'react-native-safe-area-context';
import { useMeshStore } from '../state/meshStore';
import { useConnectionsStore } from '../state/connectionsStore';
import { connectionModes, modeLabel } from '../native/connectionModes';
import type { ConnectionMode } from '../native/connectionModes';
import { setConnectionMode } from '../native/mesh';
import type { MeshPeer } from '../native/mesh';
import { ConnectionHub } from './ConnectionHub';
import { Button } from './Button';
import { MeshError } from './MeshUI';
import { colors } from '../theme/colors';

export function ConnectionPicker({
  peer,
  visible,
  onClose,
}: {
  peer: MeshPeer | undefined;
  visible: boolean;
  onClose: () => void;
}) {
  const busy = useMeshStore(state => state.busy);
  const act = useMeshStore(state => state.act);
  const adapters = useConnectionsStore(state => state.snapshot?.adapters);
  const [manage, setManage] = useState(false);
  const insets = useSafeAreaInsets();
  const close = () => {
    setManage(false);
    onClose();
  };
  async function select(mode: ConnectionMode) {
    if (peer && (await act(() => setConnectionMode(peer.id, mode)))) close();
  }
  return (
    <Modal
      visible={visible}
      transparent
      animationType="slide"
      onRequestClose={close}
      statusBarTranslucent
    >
      <View style={styles.overlay}>
        <Pressable
          accessibilityRole="button"
          accessibilityLabel="Dismiss connection picker"
          onPress={close}
          style={styles.backdrop}
        />
        <View
          accessibilityViewIsModal
          style={[styles.sheet, { paddingBottom: Math.max(insets.bottom, 20) }]}
        >
          <View style={styles.handle} />
          <View style={styles.heading}>
            <View style={styles.flex}>
              <Text accessibilityRole="header" style={styles.title}>
                {manage ? 'Manage connections' : 'Connection for this chat'}
              </Text>
              <Text style={styles.detail}>
                {manage
                  ? 'Enable a mode on both phones.'
                  : `Only live paths to ${
                      peer?.name ?? 'this person'
                    } are online.`}
              </Text>
            </View>
            <Pressable
              accessibilityRole="button"
              accessibilityLabel="Close connection picker"
              onPress={close}
              style={styles.close}
            >
              <Text style={styles.closeText}>×</Text>
            </Pressable>
          </View>
          <ScrollView
            keyboardShouldPersistTaps="handled"
            contentContainerStyle={styles.content}
          >
            {manage ? (
              <>
                <Button
                  label="Back to chat connection choices"
                  variant="secondary"
                  onPress={() => setManage(false)}
                />
                <ConnectionHub expanded peerId={peer?.id} />
              </>
            ) : (
              <>
                <Pressable
                  accessibilityRole="radio"
                  accessibilityLabel="Use Auto connection"
                  accessibilityState={{
                    checked: peer?.preference === 'AUTO',
                    disabled: busy,
                  }}
                  disabled={busy}
                  onPress={() => select('AUTO')}
                  style={[
                    styles.choice,
                    peer?.preference === 'AUTO' ? styles.selected : null,
                  ]}
                >
                  <View style={styles.autoIcon}>
                    <Text style={styles.autoText}>A</Text>
                  </View>
                  <View style={styles.flex}>
                    <Text style={styles.label}>Auto</Text>
                    <Text style={styles.detail}>
                      {peer?.selectedMode
                        ? `Currently ${modeLabel(peer.selectedMode)}`
                        : 'Choose the best live connection'}
                    </Text>
                  </View>
                  <View
                    style={[
                      styles.radio,
                      peer?.preference === 'AUTO' ? styles.checked : null,
                    ]}
                  />
                </Pressable>
                {connectionModes.map(mode => {
                  const online =
                    peer?.connections.some(
                      path => path.mode === mode.id && path.online,
                    ) ?? false;
                  const unsupported =
                    adapters?.find(adapter => adapter.mode === mode.id)
                      ?.state === 'UNSUPPORTED';
                  const disabled = busy || !online || !peer?.modeNegotiated;
                  const selected = peer?.preference === mode.id;
                  return (
                    <Pressable
                      key={mode.id}
                      accessibilityRole="radio"
                      accessibilityLabel={`Use ${mode.label}`}
                      accessibilityState={{ checked: selected, disabled }}
                      disabled={disabled}
                      onPress={() => select(mode.id)}
                      style={[
                        styles.choice,
                        selected ? styles.selected : null,
                        !online ? styles.offline : null,
                      ]}
                    >
                      <View
                        style={[
                          styles.statusDot,
                          online ? styles.onlineDot : null,
                        ]}
                      />
                      <View style={styles.flex}>
                        <Text style={styles.label}>{mode.label}</Text>
                        <Text style={styles.detail}>
                          {unsupported
                            ? 'Not supported on this phone'
                            : online
                            ? peer?.modeNegotiated
                              ? 'Online with this person'
                              : 'Update both apps to choose manually'
                            : 'No connection to this person yet'}
                        </Text>
                      </View>
                      <View
                        style={[styles.radio, selected ? styles.checked : null]}
                      />
                    </Pressable>
                  );
                })}
                {peer?.connectionState === 'PREFERENCE_CONFLICT' ? (
                  <Text style={styles.warning}>
                    Your choices differ. The other phone chose{' '}
                    {modeLabel(peer.remotePreference)}. Choose Auto or agree on
                    the same mode.
                  </Text>
                ) : null}
                <Text style={styles.note}>
                  A fixed mode uses that direct connection only. Messages wait
                  if it disconnects. Auto can switch connections and use relays.
                </Text>
                <MeshError />
                <Button
                  label="Manage available connections"
                  variant="secondary"
                  onPress={() => setManage(true)}
                />
              </>
            )}
          </ScrollView>
        </View>
      </View>
    </Modal>
  );
}
const styles = StyleSheet.create({
  overlay: {
    flex: 1,
    justifyContent: 'flex-end',
    backgroundColor: '#00000088',
  },
  backdrop: { position: 'absolute', top: 0, right: 0, bottom: 0, left: 0 },
  sheet: {
    maxHeight: '90%',
    backgroundColor: colors.background,
    borderTopLeftRadius: 28,
    borderTopRightRadius: 28,
    borderWidth: 1,
    borderColor: colors.border,
  },
  handle: {
    width: 36,
    height: 4,
    borderRadius: 2,
    backgroundColor: colors.border,
    alignSelf: 'center',
    marginTop: 12,
    marginBottom: 20,
  },
  heading: {
    paddingHorizontal: 22,
    paddingBottom: 18,
    flexDirection: 'row',
    alignItems: 'center',
    gap: 10,
  },
  flex: { flex: 1, gap: 4 },
  title: {
    fontSize: 22,
    lineHeight: 29,
    fontWeight: '600',
    color: colors.text,
  },
  detail: { fontSize: 12, lineHeight: 19, color: colors.textMuted },
  close: {
    width: 44,
    height: 44,
    alignItems: 'center',
    justifyContent: 'center',
  },
  closeText: { fontSize: 28, color: colors.textMuted },
  content: { paddingHorizontal: 18, gap: 8, paddingBottom: 12 },
  choice: {
    minHeight: 72,
    borderRadius: 18,
    borderWidth: 1,
    borderColor: 'transparent',
    padding: 14,
    flexDirection: 'row',
    alignItems: 'center',
    gap: 14,
  },
  selected: { backgroundColor: colors.accentSoft, borderColor: colors.accent },
  offline: { opacity: 0.6 },
  label: { fontSize: 15, fontWeight: '600', color: colors.text },
  autoIcon: {
    width: 28,
    height: 28,
    borderRadius: 10,
    backgroundColor: colors.accent,
    justifyContent: 'center',
    alignItems: 'center',
  },
  autoText: { fontSize: 14, fontWeight: '700', color: colors.onAccent },
  statusDot: {
    width: 8,
    height: 8,
    marginHorizontal: 10,
    borderRadius: 4,
    backgroundColor: colors.textMuted,
  },
  onlineDot: { backgroundColor: colors.success },
  radio: {
    width: 20,
    height: 20,
    borderWidth: 1.5,
    borderColor: colors.textMuted,
    borderRadius: 10,
  },
  checked: { borderWidth: 6, borderColor: colors.accentText },
  note: { fontSize: 13, lineHeight: 21, color: colors.textMuted, padding: 12 },
  warning: {
    color: colors.emergency,
    fontSize: 13,
    lineHeight: 21,
    padding: 12,
  },
});
