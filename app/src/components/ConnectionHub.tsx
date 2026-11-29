import React, { useState } from 'react';
import {
  Linking,
  Pressable,
  StyleSheet,
  Text,
  TextInput,
  View,
} from 'react-native';
import { useConnectionsStore } from '../state/connectionsStore';
import { useMeshStore } from '../state/meshStore';
import { connectionModes } from '../native/connectionModes';
import type { ConnectionMode } from '../native/connectionModes';
import {
  acceptHotspotInvite,
  connectClassicPeer,
  connectWifiPeer,
  connectionError,
  inviteToHotspot,
  joinHotspot,
  startConnection,
  stopConnection,
} from '../native/connections';
import { Button } from './Button';
import { Icon } from './Icon';
import { meshStyles as s } from './MeshUI';
import { colors } from '../theme/colors';

const activeStates = [
  'DISCOVERING',
  'READY',
  'CONNECTING',
  'CONNECTED',
  'STARTING',
  'HOSTING',
  'JOINED',
];
function statusLabel(state: string): string {
  const labels: Record<string, string> = {
    IDLE: 'Off',
    READY: 'Ready',
    DISCOVERING: 'Finding phones',
    CONNECTING: 'Connecting…',
    CONNECTED: 'Active',
    STARTING: 'Starting…',
    HOSTING: 'Hosting a network',
    JOINED: 'Joined network',
    ERROR: 'Needs attention',
    DISABLED: 'Turn on Wi-Fi or Bluetooth',
    UNSUPPORTED: 'Not supported on this phone',
    PERMISSION_REQUIRED: 'Allow nearby access',
    PERMISSION_DENIED: 'Nearby access denied',
    NOT_CONFIGURED: 'Add your relay',
  };
  return labels[state] ?? 'Checking…';
}
export function ConnectionHub({
  peerId,
  expanded = false,
}: {
  peerId?: string;
  expanded?: boolean;
}) {
  const snapshot = useConnectionsStore(state => state.snapshot);
  const busy = useConnectionsStore(state => state.busy);
  const errorCode = useConnectionsStore(state => state.errorCode);
  const act = useConnectionsStore(state => state.act);
  const refresh = useConnectionsStore(state => state.refresh);
  const peers = useMeshStore(state => state.snapshot?.peers ?? []);
  const [open, setOpen] = useState(expanded);
  const [detail, setDetail] = useState<ConnectionMode | null>(null);
  const [ssid, setSsid] = useState('');
  const [password, setPassword] = useState('');
  const [showPassword, setShowPassword] = useState(false);
  const [notice, setNotice] = useState('');
  const active = snapshot?.adapters.filter(adapter =>
    activeStates.includes(adapter.state),
  ).length;
  const contact = peers.find(peer => peer.id === peerId);
  return (
    <View style={styles.panel}>
      <Pressable
        accessibilityRole="button"
        accessibilityLabel="Manage connections"
        accessibilityState={{ expanded: open }}
        onPress={() => {
          setOpen(!open);
          refresh();
        }}
        style={styles.header}
      >
        <View style={styles.icon}>
          <Icon name="network" color={colors.accentText} />
        </View>
        <View style={styles.flex}>
          <Text style={styles.title}>Connections</Text>
          <Text style={styles.caption}>
            {snapshot
              ? `${active} active · choose how you connect`
              : 'Checking available connections…'}
          </Text>
        </View>
        <Text style={styles.chevron}>{open ? '−' : '+'}</Text>
      </Pressable>
      {open ? (
        <>
          <Text style={s.body}>
            Turn on a connection on both phones. A chat shows it online only
            after the phones actually connect.
          </Text>
          {(snapshot?.hotspotOffers ?? []).map(id => (
            <View key={id} style={styles.invite}>
              <Text style={s.body}>
                {peers.find(peer => peer.id === id)?.name ?? 'A contact'}{' '}
                invited you to their hotspot.
              </Text>
              <Button
                label="Join their hotspot"
                disabled={busy}
                onPress={() => act(() => acceptHotspotInvite(id))}
              />
            </View>
          ))}
          {connectionModes.map(mode => {
            const adapter = snapshot?.adapters.find(
              value => value.mode === mode.id,
            );
            const isActive = adapter?.enabled === true;
            const unsupported = adapter?.state === 'UNSUPPORTED';
            const isExpanded = detail === mode.id;
            return (
              <View key={mode.id} style={styles.mode}>
                <View style={styles.row}>
                  <Pressable
                    accessibilityRole="button"
                    accessibilityLabel={`Configure ${mode.label}`}
                    accessibilityState={{ expanded: isExpanded }}
                    onPress={() => setDetail(isExpanded ? null : mode.id)}
                    style={styles.modeInfo}
                  >
                    <View
                      style={[styles.dot, isActive ? styles.activeDot : null]}
                    />
                    <View style={styles.flex}>
                      <Text style={styles.modeName}>{mode.label}</Text>
                      <Text style={styles.caption}>
                        {statusLabel(adapter?.state ?? '')}
                      </Text>
                    </View>
                  </Pressable>
                  <Pressable
                    accessibilityRole="button"
                    accessibilityLabel={`${isActive ? 'Stop' : 'Start'} ${
                      mode.label
                    }`}
                    accessibilityState={{
                      disabled: busy || !adapter || unsupported,
                    }}
                    disabled={busy || !adapter || unsupported}
                    onPress={() => {
                      act(() =>
                        isActive
                          ? stopConnection(mode.id)
                          : startConnection(mode.id),
                      );
                    }}
                    style={({ pressed }) => [
                      styles.action,
                      unsupported || busy ? styles.disabled : null,
                      pressed ? styles.pressed : null,
                    ]}
                  >
                    <Text style={styles.actionText}>
                      {unsupported
                        ? 'Unavailable'
                        : isActive
                        ? 'Stop'
                        : 'Start'}
                    </Text>
                  </Pressable>
                </View>
                {isExpanded ? (
                  <View style={styles.details}>
                    <Text style={s.body}>{mode.description}</Text>
                    {unsupported ? (
                      <Text style={s.body}>
                        This phone does not support this mode. Other connection
                        types remain available.
                      </Text>
                    ) : null}
                    {adapter?.state === 'DISABLED' ? (
                      <Button
                        label="Open connection settings"
                        variant="secondary"
                        onPress={() =>
                          Linking.sendIntent(
                            mode.id.includes('BLUETOOTH') || mode.id === 'BLE'
                              ? 'android.settings.BLUETOOTH_SETTINGS'
                              : 'android.settings.WIFI_SETTINGS',
                          )
                        }
                      />
                    ) : null}
                    {adapter?.state === 'PERMISSION_DENIED' ||
                    adapter?.state === 'PERMISSION_REQUIRED' ? (
                      <Button
                        label="Open app permissions"
                        variant="secondary"
                        onPress={() => Linking.openSettings()}
                      />
                    ) : null}
                    {mode.id === 'HOTSPOT' ? (
                      <>
                        {adapter?.networkName ? (
                          <>
                            <Text style={styles.fieldLabel}>Network name</Text>
                            <Text selectable style={s.body}>
                              {adapter.networkName}
                            </Text>
                            {adapter.networkPassword ? (
                              <>
                                <Button
                                  label={
                                    showPassword
                                      ? 'Hide hotspot password'
                                      : 'Show hotspot password'
                                  }
                                  variant="secondary"
                                  onPress={() => setShowPassword(!showPassword)}
                                />
                                {showPassword ? (
                                  <Text selectable style={styles.code}>
                                    {adapter.networkPassword}
                                  </Text>
                                ) : null}
                              </>
                            ) : null}
                            {contact?.trust === 'TRUSTED' &&
                            adapter.state === 'HOSTING' ? (
                              <Button
                                label={`Invite ${contact.name} to hotspot`}
                                disabled={
                                  busy ||
                                  contact.connectionState !== 'CONNECTED'
                                }
                                onPress={async () => {
                                  if (
                                    await act(() => inviteToHotspot(contact.id))
                                  )
                                    setNotice(
                                      `Hotspot invitation sent to ${contact.name}.`,
                                    );
                                }}
                              />
                            ) : null}
                          </>
                        ) : null}
                        <Text style={s.body}>
                          Create a network, then invite a connected contact from
                          their chat. You can also join by network name and
                          password.
                        </Text>
                        <Text style={styles.fieldLabel}>Join a hotspot</Text>
                        <TextInput
                          accessibilityLabel="Hotspot network name"
                          value={ssid}
                          onChangeText={setSsid}
                          placeholder="Network name"
                          placeholderTextColor={colors.textMuted}
                          autoCapitalize="none"
                          autoCorrect={false}
                          maxLength={32}
                          style={styles.input}
                        />
                        <TextInput
                          accessibilityLabel="Hotspot password"
                          value={password}
                          onChangeText={setPassword}
                          placeholder="Password"
                          placeholderTextColor={colors.textMuted}
                          autoCapitalize="none"
                          autoCorrect={false}
                          secureTextEntry
                          maxLength={63}
                          style={styles.input}
                        />
                        <Button
                          label="Join hotspot"
                          disabled={busy || !ssid.trim() || password.length < 8}
                          onPress={() => act(() => joinHotspot(ssid, password))}
                        />
                      </>
                    ) : null}
                    {mode.id === 'BLUETOOTH_CLASSIC' ||
                    mode.id === 'WIFI_DIRECT'
                      ? adapter?.candidates.map((candidate, index) => (
                          <Button
                            key={candidate}
                            label={`Connect ${mode.label} phone ${index + 1}`}
                            disabled={busy}
                            variant="secondary"
                            onPress={() =>
                              act(() =>
                                mode.id === 'BLUETOOTH_CLASSIC'
                                  ? connectClassicPeer(candidate)
                                  : connectWifiPeer(candidate),
                              )
                            }
                          />
                        ))
                      : null}
                    {mode.id === 'WIFI_AWARE' ? (
                      <Text style={s.body}>
                        Availability depends on both phones and Android’s
                        current radio use. Keep this mode enabled while using
                        it.
                      </Text>
                    ) : null}
                    {mode.id === 'LOCAL_WIFI' ? (
                      <Text style={s.body}>
                        Use a Wi-Fi network that allows devices to communicate.
                        Stopping local Wi-Fi also stops a hotspot hosted here.
                      </Text>
                    ) : null}
                    {adapter?.errorCode ? (
                      <Text accessibilityLiveRegion="polite" style={s.error}>
                        {connectionError(adapter.errorCode)}
                      </Text>
                    ) : null}
                  </View>
                ) : null}
              </View>
            );
          })}
          {notice ? (
            <Text accessibilityLiveRegion="polite" style={styles.success}>
              {notice}
            </Text>
          ) : null}
          {errorCode ? (
            <Text accessibilityLiveRegion="polite" style={s.error}>
              {connectionError(errorCode)}
            </Text>
          ) : null}
          <Text style={styles.caption}>
            Auto selects a live path for each chat. A fixed choice waits for
            that connection instead of switching.
          </Text>
        </>
      ) : null}
    </View>
  );
}
const styles = StyleSheet.create({
  panel: {
    backgroundColor: colors.surface,
    borderRadius: 22,
    padding: 18,
    gap: 18,
    borderWidth: 1,
    borderColor: colors.border,
  },
  header: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: 12,
    minHeight: 48,
  },
  icon: {
    width: 44,
    height: 44,
    borderRadius: 14,
    backgroundColor: colors.accentSoft,
    alignItems: 'center',
    justifyContent: 'center',
  },
  flex: { flex: 1, gap: 4 },
  title: { color: colors.text, fontSize: 19, fontWeight: '600' },
  caption: { color: colors.textMuted, fontSize: 12, lineHeight: 18 },
  chevron: { color: colors.accentText, fontSize: 24 },
  row: { flexDirection: 'row', alignItems: 'center', gap: 12 },
  mode: {
    borderTopWidth: 1,
    borderColor: colors.border,
    paddingTop: 14,
    gap: 14,
  },
  modeInfo: {
    flex: 1,
    flexDirection: 'row',
    alignItems: 'center',
    gap: 10,
    minHeight: 48,
  },
  dot: {
    width: 7,
    height: 7,
    borderRadius: 4,
    backgroundColor: colors.textMuted,
  },
  activeDot: { backgroundColor: colors.success },
  modeName: { fontSize: 15, fontWeight: '600', color: colors.text },
  action: {
    minHeight: 44,
    minWidth: 68,
    borderRadius: 14,
    padding: 12,
    backgroundColor: colors.accentSoft,
    alignItems: 'center',
    justifyContent: 'center',
  },
  actionText: { color: colors.accentText, fontSize: 12, fontWeight: '600' },
  details: { gap: 14, paddingBottom: 8 },
  fieldLabel: { fontSize: 13, fontWeight: '600', color: colors.text },
  input: {
    minHeight: 50,
    borderWidth: 1,
    borderColor: colors.border,
    borderRadius: 14,
    padding: 14,
    color: colors.text,
    backgroundColor: colors.background,
    fontSize: 15,
  },
  code: {
    color: colors.accentText,
    fontFamily: 'monospace',
    fontSize: 20,
    letterSpacing: 1,
  },
  invite: {
    backgroundColor: colors.accentSoft,
    padding: 16,
    borderRadius: 16,
    gap: 14,
  },
  success: { color: colors.success, fontSize: 14, lineHeight: 22 },
  disabled: { opacity: 0.45 },
  pressed: { opacity: 0.7 },
});
