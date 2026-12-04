import React, { useCallback, useEffect, useRef, useState } from 'react';
import {
  Animated,
  AppState,
  BackHandler,
  Linking,
  Pressable,
  ScrollView,
  StyleSheet,
  Text,
  View,
} from 'react-native';
import { SafeAreaView } from 'react-native-safe-area-context';
import { GhostMark } from '../components/GhostMark';
import { KeyboardInset, useKeyboardHeight } from '../components/KeyboardInset';
import { FadeIn, PressableScale, useReducedMotion } from '../components/Motion';
import { Icon } from '../components/Icon';
import type { IconName } from '../components/Icon';
import { IdentityCard } from '../components/IdentityCard';
import { PageHeading } from '../components/ScreenUI';
import type { IdentitySnapshot } from '../native/identity';
import { useDiscoveryStore } from '../state/discoveryStore';
import { colors } from '../theme/colors';
import { layout, motion } from '../theme/tokens';
import { FoundationScreen } from './FoundationScreen';
import { NetworkScreen } from './NetworkScreen';
import { NearbyScreen } from './NearbyScreen';
import { MessagesScreen } from './MessagesScreen';
import { ChatScreen } from './ChatScreen';
import { PairingScreen } from './PairingScreen';
import { BroadcastScreen } from './BroadcastScreen';
import { reportViewing } from '../native/viewing';
import { NetworkControls } from '../components/NetworkControls';
import { useMeshStore } from '../state/meshStore';
import { useConnectionsStore } from '../state/connectionsStore';
import { useChatDrafts } from '../state/chatDrafts';

type Tab = 'network' | 'nearby' | 'messages' | 'identity' | 'diagnostics';
const linkTabs: Record<string, Tab> = {
  network: 'network',
  messages: 'messages',
};
const tabs: { id: Tab; label: string; icon: IconName }[] = [
  { id: 'network', label: 'Network', icon: 'network' },
  { id: 'nearby', label: 'Nearby', icon: 'nearby' },
  { id: 'messages', label: 'Messages', icon: 'message' },
  { id: 'identity', label: 'Identity', icon: 'identity' },
];

export function AppShell({ identity }: { identity: IdentitySnapshot }) {
  const keyboardOpen = useKeyboardHeight() > 0;
  const [tab, setTabState] = useState<Tab>('network');
  const [detail, setDetail] = useState<
    | { kind: 'chat' | 'pair'; peerId: string; returnToChat?: boolean }
    | { kind: 'broadcast' }
    | null
  >(null);
  const setTab = useCallback((next: Tab) => {
    setDetail(null);
    setTabState(next);
  }, []);
  const openBroadcast = useCallback(() => {
    setTabState('messages');
    setDetail({ kind: 'broadcast' });
  }, []);
  const meshStart = useMeshStore(s => s.start);
  useEffect(() => meshStart(), [meshStart]);
  // Notifications open ghostnet://<tab>. Only a tab name is read from the link.
  useEffect(() => {
    const open = (url?: string | null) => {
      const target = url?.match(/^ghostnet:\/\/([a-z]+)\/?$/)?.[1];
      if (target === 'broadcast') openBroadcast();
      else if (target && linkTabs[target]) setTab(linkTabs[target]);
    };
    Linking.getInitialURL().then(open, () => undefined);
    const listener = Linking.addEventListener('url', event => open(event.url));
    return () => listener.remove();
  }, [setTab, openBroadcast]);
  const connectionsStart = useConnectionsStore(s => s.start);
  const connectionsRefresh = useConnectionsStore(s => s.refresh);
  const clearDrafts = useChatDrafts(s => s.clear);
  useEffect(() => connectionsStart(), [connectionsStart]);
  useEffect(() => () => clearDrafts(), [clearDrafts]);
  const start = useDiscoveryStore(s => s.start);
  const refresh = useDiscoveryStore(s => s.refresh);
  const autoStart = useDiscoveryStore(s => s.autoStart);
  useEffect(() => start(), [start]);
  // The network starts by itself: native code owns radios, roles and hotspots.
  useEffect(() => {
    autoStart();
  }, [autoStart]);
  useEffect(() => {
    const listener = AppState.addEventListener('change', state => {
      if (state === 'active') {
        refresh();
        connectionsRefresh();
        autoStart();
      }
    });
    return () => listener.remove();
  }, [refresh, connectionsRefresh, autoStart]);
  useEffect(() => {
    const listener = BackHandler.addEventListener('hardwareBackPress', () => {
      if (detail) {
        setDetail(
          detail.kind === 'pair' && detail.returnToChat
            ? { kind: 'chat', peerId: detail.peerId }
            : null,
        );
        return true;
      }
      if (tab === 'network') return false;
      setTab(tab === 'diagnostics' ? 'identity' : 'network');
      return true;
    });
    return () => listener.remove();
  }, [tab, detail, setTab]);
  // Native code posts the notifications. It skips the ones for the screen that is already open.
  const viewing =
    detail?.kind === 'chat'
      ? `peer:${detail.peerId}`
      : detail?.kind === 'broadcast'
      ? 'broadcast'
      : tab === 'messages' && !detail
      ? 'messages'
      : '';
  useEffect(() => {
    reportViewing(viewing);
    return () => reportViewing('');
  }, [viewing]);
  return (
    <SafeAreaView style={styles.safe}>
      <KeyboardInset>
        {detail?.kind !== 'chat' && detail?.kind !== 'broadcast' ? (
          <View style={styles.header}>
            <View style={styles.brand}>
              <View style={styles.brandMark}>
                <GhostMark size={30} dim />
              </View>
              <Text maxFontSizeMultiplier={1.4} style={styles.wordmark}>
                ghostnet<Text style={styles.brandDot}>.</Text>
              </Text>
            </View>
            <Pressable
              accessibilityRole="button"
              accessibilityLabel="Open your identity"
              onPress={() => setTab('identity')}
              style={({ pressed }) => [
                styles.avatar,
                pressed ? styles.pressed : null,
              ]}
            >
              <Text style={styles.initial}>
                {Array.from(identity.displayName ?? 'G')[0].toUpperCase()}
              </Text>
            </Pressable>
          </View>
        ) : null}
        {detail?.kind === 'chat' ? (
          <FadeIn style={styles.fill} distance={16}>
            <ChatScreen
              key={detail.peerId}
              peerId={detail.peerId}
              onBack={() => setDetail(null)}
              onPair={() =>
                setDetail({
                  kind: 'pair',
                  peerId: detail.peerId,
                  returnToChat: true,
                })
              }
            />
          </FadeIn>
        ) : detail?.kind === 'broadcast' ? (
          <FadeIn key="broadcast" style={styles.fill} distance={16}>
            <BroadcastScreen
              onBack={() => setDetail(null)}
              onControls={() => setTab('identity')}
            />
          </FadeIn>
        ) : tab === 'diagnostics' ? (
          <FadeIn key="diagnostics" style={styles.fill}>
            <FoundationScreen />
          </FadeIn>
        ) : (
          <ScrollView
            key={detail ? detail.kind : tab}
            style={styles.scroll}
            contentContainerStyle={styles.content}
            keyboardShouldPersistTaps="handled"
            showsVerticalScrollIndicator={false}
          >
            <FadeIn style={styles.stack}>
              {detail?.kind === 'pair' ? (
                <PairingScreen
                  peerId={detail.peerId}
                  onBack={() =>
                    setDetail(
                      detail.returnToChat
                        ? { kind: 'chat', peerId: detail.peerId }
                        : null,
                    )
                  }
                  onChat={() => {
                    setTabState('messages');
                    setDetail({ kind: 'chat', peerId: detail.peerId });
                  }}
                />
              ) : (
                <>
                  {tab === 'network' ? (
                    <NetworkScreen
                      onNearby={() => setTab('nearby')}
                      onIdentity={() => setTab('identity')}
                      onEmergency={openBroadcast}
                    />
                  ) : null}
                  {tab === 'nearby' ? (
                    <NearbyScreen
                      onPair={peerId => setDetail({ kind: 'pair', peerId })}
                      onChat={peerId => {
                        setTabState('messages');
                        setDetail({ kind: 'chat', peerId });
                      }}
                    />
                  ) : null}
                  {tab === 'messages' ? (
                    <MessagesScreen
                      onNearby={() => setTab('nearby')}
                      onChat={peerId => setDetail({ kind: 'chat', peerId })}
                      onBroadcast={openBroadcast}
                    />
                  ) : null}
                  {tab === 'identity' ? (
                    <>
                      <PageHeading
                        eyebrow="ONE PHONE. ONE GHOST."
                        title="Uniquely you."
                        detail="Your local identity, with no sign-up and no server in the middle."
                      />
                      <IdentityCard snapshot={identity} />
                      <NetworkControls />
                      <Pressable
                        accessibilityRole="button"
                        accessibilityLabel="Open diagnostics"
                        onPress={() => setTab('diagnostics')}
                        style={({ pressed }) => [
                          styles.diagnostics,
                          pressed ? styles.pressed : null,
                        ]}
                      >
                        <Icon name="diagnostics" color={colors.accentText} />
                        <View style={styles.diagnosticsText}>
                          <Text style={styles.diagnosticsTitle}>
                            Under the hood
                          </Text>
                          <Text style={styles.diagnosticsDetail}>
                            Native engine & connection checks
                          </Text>
                        </View>
                        <Icon name="arrow" />
                      </Pressable>
                      <Text style={styles.prototype}>
                        GhostNet · Experimental Android prototype
                      </Text>
                    </>
                  ) : null}
                </>
              )}
            </FadeIn>
          </ScrollView>
        )}
        {detail?.kind !== 'chat' &&
        detail?.kind !== 'broadcast' &&
        !keyboardOpen ? (
          <View accessibilityRole="tablist" style={styles.tabBar}>
            {tabs.map(item => {
              const selected =
                tab === item.id ||
                (tab === 'diagnostics' && item.id === 'identity');
              return (
                <PressableScale
                  key={item.id}
                  containerStyle={styles.tabWrap}
                  scaleTo={0.92}
                  accessibilityRole="tab"
                  accessibilityLabel={`${item.label} tab`}
                  accessibilityState={{ selected }}
                  onPress={() => setTab(item.id)}
                  style={styles.tab}
                >
                  <TabIcon name={item.icon} selected={selected} />
                  <Text
                    style={[
                      styles.tabText,
                      selected ? styles.selectedText : null,
                    ]}
                  >
                    {item.label}
                  </Text>
                </PressableScale>
              );
            })}
          </View>
        ) : null}
      </KeyboardInset>
    </SafeAreaView>
  );
}
function TabIcon({ name, selected }: { name: IconName; selected: boolean }) {
  const reduced = useReducedMotion();
  const progress = useRef(new Animated.Value(selected ? 1 : 0)).current;
  useEffect(() => {
    if (reduced) {
      progress.setValue(selected ? 1 : 0);
      return;
    }
    const animation = Animated.timing(progress, {
      toValue: selected ? 1 : 0,
      duration: motion.tab,
      useNativeDriver: true,
      isInteraction: false,
    });
    animation.start();
    return () => animation.stop();
  }, [selected, reduced, progress]);
  return (
    <View style={styles.tabIcon}>
      <Animated.View
        style={[
          styles.selectedIcon,
          {
            opacity: progress,
            transform: [
              {
                scaleX: progress.interpolate({
                  inputRange: [0, 1],
                  outputRange: [0.4, 1],
                }),
              },
            ],
          },
        ]}
      />
      <Icon
        name={name}
        color={selected ? colors.accentText : colors.textMuted}
      />
    </View>
  );
}
const styles = StyleSheet.create({
  fill: { flex: 1 },
  stack: { gap: 24 },
  tabWrap: { flex: 1 },
  safe: { flex: 1, backgroundColor: colors.background },
  header: {
    paddingHorizontal: layout.gutter,
    paddingVertical: 12,
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'space-between',
    width: '100%',
    maxWidth: layout.maxWidth,
    alignSelf: 'center',
  },
  brand: { flexDirection: 'row', gap: 9, alignItems: 'center' },
  brandMark: {
    backgroundColor: colors.accentSoft,
    width: 38,
    height: 38,
    borderRadius: 12,
    alignItems: 'center',
    justifyContent: 'center',
  },
  wordmark: {
    color: colors.text,
    fontSize: 25,
    fontWeight: '700',
    letterSpacing: -1.1,
  },
  brandDot: { color: colors.accentText },
  avatar: {
    width: 48,
    height: 48,
    alignItems: 'center',
    justifyContent: 'center',
    borderRadius: 24,
    borderWidth: 1,
    borderColor: colors.border,
    backgroundColor: colors.surface,
  },
  initial: { color: colors.accentText, fontSize: 16, fontWeight: '600' },
  scroll: { flex: 1 },
  content: {
    padding: layout.gutter,
    paddingTop: 20,
    paddingBottom: 32,
    gap: 24,
    maxWidth: layout.maxWidth,
    width: '100%',
    alignSelf: 'center',
  },
  tabBar: {
    flexDirection: 'row',
    borderTopWidth: 1,
    borderColor: colors.border,
    backgroundColor: colors.background,
    paddingTop: 8,
    paddingBottom: 4,
    paddingHorizontal: 12,
    maxWidth: layout.maxWidth,
    width: '100%',
    alignSelf: 'center',
  },
  tab: {
    alignItems: 'center',
    justifyContent: 'center',
    gap: 4,
    minHeight: 64,
    paddingBottom: 6,
  },
  tabIcon: {
    width: 48,
    height: 32,
    alignItems: 'center',
    justifyContent: 'center',
    borderRadius: 12,
  },
  selectedIcon: {
    position: 'absolute',
    top: 0,
    bottom: 0,
    left: 0,
    right: 0,
    borderRadius: 12,
    backgroundColor: colors.accentSoft,
  },
  tabText: { color: colors.textMuted, fontSize: 10, fontWeight: '500' },
  selectedText: { color: colors.accentText },
  pressed: { opacity: 0.65 },
  diagnostics: {
    flexDirection: 'row',
    gap: 14,
    alignItems: 'center',
    padding: 20,
    borderWidth: 1,
    borderColor: colors.border,
    borderRadius: 20,
    minHeight: 80,
  },
  diagnosticsText: { flex: 1, gap: 6 },
  diagnosticsTitle: { color: colors.text, fontSize: 16, fontWeight: '600' },
  diagnosticsDetail: { color: colors.textMuted, fontSize: 12 },
  prototype: {
    color: colors.textMuted,
    fontSize: 12,
    textAlign: 'center',
    lineHeight: 20,
  },
});
