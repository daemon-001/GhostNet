import React from 'react';
import {
  ActivityIndicator,
  StyleSheet,
  Switch,
  Text,
  View,
} from 'react-native';
import { meshError } from '../native/mesh';
import { useMeshStore } from '../state/meshStore';
import { colors } from '../theme/colors';
import { Button } from './Button';
export const meshStyles = StyleSheet.create({
  panel: {
    backgroundColor: colors.surface,
    borderWidth: 1,
    borderColor: colors.border,
    borderRadius: 24,
    padding: 20,
    gap: 16,
  },
  title: {
    color: colors.text,
    fontSize: 19,
    fontWeight: '600',
    letterSpacing: -0.4,
  },
  body: { color: colors.textMuted, fontSize: 14, lineHeight: 23 },
  label: {
    color: colors.accentText,
    fontSize: 11,
    fontWeight: '700',
    letterSpacing: 1.5,
  },
  row: { flexDirection: 'row', alignItems: 'center', gap: 12 },
  input: {
    backgroundColor: colors.background,
    color: colors.text,
    borderWidth: 1,
    borderColor: colors.textMuted,
    borderRadius: 16,
    padding: 16,
    fontSize: 16,
    minHeight: 56,
    textAlignVertical: 'top',
  },
  error: { color: colors.errorText, fontSize: 14, lineHeight: 22 },
});
export function MeshError() {
  const code = useMeshStore(s => s.errorCode ?? s.snapshot?.errorCode);
  const refresh = useMeshStore(s => s.refresh);
  const busy = useMeshStore(s => s.busy);
  return code ? (
    <View style={meshStyles.panel}>
      <Text accessibilityLiveRegion="polite" style={meshStyles.error}>
        {meshError(code)}
      </Text>
      <Button
        label="Refresh network state"
        variant="secondary"
        disabled={busy}
        onPress={refresh}
      />
    </View>
  ) : null;
}
export function MeshLoading() {
  return (
    <View style={meshStyles.row}>
      <ActivityIndicator color={colors.accentText} />
      <Text style={meshStyles.body}>Loading your local network…</Text>
    </View>
  );
}
export function SettingRow({
  label,
  detail,
  value,
  onChange,
  disabled,
}: {
  label: string;
  detail: string;
  value: boolean;
  onChange: (value: boolean) => void;
  disabled?: boolean;
}) {
  return (
    <View style={meshStyles.row}>
      <View style={styles.description}>
        <Text style={styles.settingLabel}>{label}</Text>
        <Text style={meshStyles.body}>{detail}</Text>
      </View>
      <Switch
        accessibilityLabel={label}
        value={value}
        onValueChange={onChange}
        disabled={disabled}
        trackColor={{ false: colors.border, true: colors.accent }}
        thumbColor={colors.text}
      />
    </View>
  );
}
export function messageStatus(state: string): string {
  return (
    (
      {
        QUEUED: 'Queued',
        SENT_TO_PEER: 'Sent to a nearby phone',
        RELAYED: 'Accepted by a relay',
        DELIVERED: 'Delivered',
        FAILED: 'Failed',
        EXPIRED: 'Expired',
        RECEIVED: 'Received',
      } as Record<string, string>
    )[state] ?? state
  );
}
const styles = StyleSheet.create({
  description: { flex: 1, gap: 6 },
  settingLabel: { color: colors.text, fontSize: 15, fontWeight: '600' },
});
