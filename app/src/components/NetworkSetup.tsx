import React, { useState } from 'react';
import {
  ActivityIndicator,
  Modal,
  Pressable,
  ScrollView,
  StyleSheet,
  Text,
  View,
} from 'react-native';
import { useSafeAreaInsets } from 'react-native-safe-area-context';
import {
  acceptHotspotInvite,
  connectionError,
  inviteToHotspot,
} from '../native/connections';
import type { MeshPeer } from '../native/mesh';
import { setupProgress, setupSteps } from '../native/networkSetup';
import type { SetupStep, StepAction } from '../native/networkSetup';
import { openAppSettings, openWifiSettings } from '../native/systemSettings';
import { useConnectionsStore } from '../state/connectionsStore';
import { useDiscoveryStore } from '../state/discoveryStore';
import { colors } from '../theme/colors';
import { Button } from './Button';
import { Icon } from './Icon';

function useSteps(peer?: MeshPeer) {
  const connections = useConnectionsStore(state => state.snapshot);
  const discovery = useDiscoveryStore(state => state.snapshot);
  return setupSteps({ connections, discovery, peer });
}

function StepRow({
  step,
  onAction,
  busy,
}: {
  step: SetupStep;
  onAction: (action: StepAction) => void;
  busy: boolean;
}) {
  const status =
    step.status === 'done'
      ? 'Done'
      : step.status === 'working'
      ? 'In progress'
      : step.status === 'unknown'
      ? 'Checking'
      : step.optional
      ? 'Optional'
      : 'Needed';
  return (
    <View
      accessible
      accessibilityLabel={`${step.title}. ${status}. ${step.detail}`}
      style={styles.step}
    >
      <View
        style={[
          styles.marker,
          step.status === 'done' ? styles.markerDone : null,
        ]}
      >
        {step.status === 'done' ? (
          <Icon name="check" color={colors.success} />
        ) : step.status === 'working' ? (
          <ActivityIndicator size="small" color={colors.accentText} />
        ) : (
          <View style={styles.open} />
        )}
      </View>
      <View style={styles.stepText}>
        <View style={styles.stepHeader}>
          <Text style={styles.stepTitle}>{step.title}</Text>
          <Text
            style={[
              styles.status,
              step.status === 'done' ? styles.statusDone : null,
            ]}
          >
            {status.toUpperCase()}
          </Text>
        </View>
        <Text style={styles.stepDetail}>{step.detail}</Text>
        {step.action && step.status !== 'done' ? (
          <View style={styles.actionWrap}>
            <Button
              label={step.actionLabel ?? 'Continue'}
              variant="secondary"
              disabled={busy}
              onPress={() => onAction(step.action as StepAction)}
            />
          </View>
        ) : null}
      </View>
    </View>
  );
}

function Checklist({ peer }: { peer?: MeshPeer }) {
  const steps = useSteps(peer);
  const act = useConnectionsStore(state => state.act);
  const busy = useConnectionsStore(state => state.busy);
  const errorCode = useConnectionsStore(state => state.errorCode);
  function run(action: StepAction) {
    if (action === 'wifi-settings') openWifiSettings();
    else if (action === 'app-settings') openAppSettings();
    else if (action === 'join-hotspot' && peer)
      act(() => acceptHotspotInvite(peer.id));
    else if (action === 'invite-hotspot' && peer)
      act(() => inviteToHotspot(peer.id));
  }
  return (
    <View style={styles.list}>
      {steps.map(step => (
        <StepRow key={step.id} step={step} onAction={run} busy={busy} />
      ))}
      {errorCode ? (
        <Text accessibilityLiveRegion="polite" style={styles.error}>
          {connectionError(errorCode)}
        </Text>
      ) : null}
    </View>
  );
}

/** Collapsible "what does my phone need" menu for the Nearby tab. */
export function PhoneSetupCard() {
  const [open, setOpen] = useState(false);
  const steps = useSteps();
  const { done, total } = setupProgress(steps);
  const ready = done === total;
  return (
    <View style={styles.card}>
      <Pressable
        accessibilityRole="button"
        accessibilityLabel="Phone setup"
        accessibilityState={{ expanded: open }}
        onPress={() => setOpen(value => !value)}
        style={styles.cardHeader}
      >
        <View style={[styles.badge, ready ? styles.badgeReady : null]}>
          <Icon
            name={ready ? 'check' : 'network'}
            color={ready ? colors.success : colors.accentText}
          />
        </View>
        <View style={styles.stepText}>
          <Text style={styles.cardTitle}>Phone setup</Text>
          <Text style={styles.stepDetail}>
            {ready
              ? 'This phone is ready for nearby links.'
              : `${done} of ${total} ready. Tap to see what to do.`}
          </Text>
        </View>
        <View style={[styles.chevron, open ? styles.chevronOpen : null]} />
      </Pressable>
      {open ? <Checklist /> : null}
    </View>
  );
}

/**
 * Popup for opening a device. Shows the live checklist for that person, so the user sees each
 * step finish as native state changes, and closes only when the user dismisses it.
 */
export function ExpandNetworkSheet({
  peer,
  visible,
  onClose,
}: {
  peer: MeshPeer | undefined;
  visible: boolean;
  onClose: () => void;
}) {
  const insets = useSafeAreaInsets();
  const steps = useSteps(peer);
  const { done, total } = setupProgress(steps);
  const complete = done === total;
  const faster = steps.some(step => step.optional && step.status !== 'done');
  return (
    <Modal
      visible={visible}
      transparent
      animationType="slide"
      onRequestClose={onClose}
      statusBarTranslucent
    >
      <View style={styles.overlay}>
        <Pressable
          accessibilityRole="button"
          accessibilityLabel="Dismiss expanding network"
          onPress={onClose}
          style={styles.backdrop}
        />
        <View
          accessibilityViewIsModal
          style={[styles.sheet, { paddingBottom: Math.max(insets.bottom, 20) }]}
        >
          <View style={styles.handle} />
          <View style={styles.sheetHeading}>
            <View style={styles.stepText}>
              <Text accessibilityRole="header" style={styles.sheetTitle}>
                {complete
                  ? faster
                    ? 'Linked'
                    : 'Network expanded'
                  : 'Expanding network'}
              </Text>
              <Text style={styles.stepDetail}>
                {complete && faster
                  ? 'The optional steps below add a faster Wi-Fi link.'
                  : peer
                  ? `Getting ready to link with ${peer.name}.`
                  : 'Getting this phone ready.'}
              </Text>
            </View>
            <Pressable
              accessibilityRole="button"
              accessibilityLabel="Close expanding network"
              onPress={onClose}
              style={styles.close}
            >
              <Icon name="close" />
            </Pressable>
          </View>
          <View
            accessible
            accessibilityRole="progressbar"
            accessibilityLabel={`${done} of ${total} steps ready`}
            accessibilityValue={{ min: 0, max: total, now: done }}
            style={styles.track}
          >
            <View
              style={[
                styles.fill,
                { width: `${total ? (done / total) * 100 : 0}%` },
              ]}
            />
          </View>
          <ScrollView
            contentContainerStyle={styles.sheetContent}
            keyboardShouldPersistTaps="handled"
          >
            <Checklist peer={peer} />
            <Text style={styles.note}>
              Android only lets you switch Wi-Fi and hotspots on in Settings.
              GhostNet reads the result and updates these steps by itself.
              Bluetooth links work without Wi-Fi.
            </Text>
            <View style={styles.done}>
              <Button
                label={complete ? 'Done' : 'Close'}
                variant={complete ? 'primary' : 'secondary'}
                onPress={onClose}
              />
            </View>
          </ScrollView>
        </View>
      </View>
    </Modal>
  );
}

const styles = StyleSheet.create({
  card: {
    backgroundColor: colors.surface,
    borderRadius: 22,
    borderWidth: 1,
    borderColor: colors.border,
    overflow: 'hidden',
  },
  cardHeader: {
    minHeight: 80,
    padding: 16,
    flexDirection: 'row',
    alignItems: 'center',
    gap: 14,
  },
  cardTitle: { color: colors.text, fontSize: 16, fontWeight: '600' },
  badge: {
    width: 44,
    height: 44,
    borderRadius: 14,
    backgroundColor: colors.accentSoft,
    alignItems: 'center',
    justifyContent: 'center',
  },
  badgeReady: { backgroundColor: colors.successSoft },
  chevron: {
    width: 9,
    height: 9,
    borderRightWidth: 2,
    borderBottomWidth: 2,
    borderColor: colors.textMuted,
    transform: [{ rotate: '45deg' }],
    marginRight: 6,
  },
  chevronOpen: { transform: [{ rotate: '225deg' }] },
  list: { paddingHorizontal: 16, paddingBottom: 12, gap: 6 },
  step: { flexDirection: 'row', gap: 14, paddingVertical: 10 },
  marker: {
    width: 32,
    height: 32,
    borderRadius: 16,
    borderWidth: 1.5,
    borderColor: colors.border,
    alignItems: 'center',
    justifyContent: 'center',
    marginTop: 2,
  },
  markerDone: {
    borderColor: colors.success,
    backgroundColor: colors.successSoft,
  },
  open: {
    width: 8,
    height: 8,
    borderRadius: 4,
    backgroundColor: colors.textMuted,
  },
  stepText: { flex: 1, gap: 4 },
  stepHeader: {
    flexDirection: 'row',
    justifyContent: 'space-between',
    alignItems: 'center',
    gap: 8,
  },
  stepTitle: { color: colors.text, fontSize: 15, fontWeight: '600', flex: 1 },
  status: {
    color: colors.textMuted,
    fontSize: 10,
    fontWeight: '700',
    letterSpacing: 1,
  },
  statusDone: { color: colors.success },
  stepDetail: { color: colors.textMuted, fontSize: 13, lineHeight: 20 },
  actionWrap: { marginTop: 8 },
  error: { color: colors.errorText, fontSize: 13, lineHeight: 20 },
  overlay: {
    flex: 1,
    justifyContent: 'flex-end',
    backgroundColor: '#00000088',
  },
  backdrop: { position: 'absolute', top: 0, right: 0, bottom: 0, left: 0 },
  sheet: {
    maxHeight: '92%',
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
    marginBottom: 16,
  },
  sheetHeading: {
    paddingHorizontal: 22,
    paddingBottom: 14,
    flexDirection: 'row',
    alignItems: 'center',
    gap: 10,
  },
  sheetTitle: {
    color: colors.text,
    fontSize: 24,
    lineHeight: 31,
    fontWeight: '700',
    letterSpacing: -0.6,
  },
  close: {
    width: 48,
    height: 48,
    alignItems: 'center',
    justifyContent: 'center',
  },
  track: {
    height: 6,
    marginHorizontal: 22,
    borderRadius: 3,
    backgroundColor: colors.border,
    overflow: 'hidden',
  },
  fill: { height: 6, borderRadius: 3, backgroundColor: colors.accent },
  sheetContent: { paddingHorizontal: 6, paddingTop: 10, gap: 14 },
  done: { paddingHorizontal: 16 },
  note: {
    color: colors.textMuted,
    fontSize: 12,
    lineHeight: 19,
    paddingHorizontal: 16,
  },
});
