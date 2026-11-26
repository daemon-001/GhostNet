import React, { useEffect, useState } from 'react';
import {
  AppState,
  BackHandler,
  Pressable,
  ScrollView,
  StyleSheet,
  Text,
  View,
} from 'react-native';
import { SafeAreaView } from 'react-native-safe-area-context';
import { GhostMark } from '../components/GhostMark';
import { Icon } from '../components/Icon';
import type { IconName } from '../components/Icon';
import { IdentityCard } from '../components/IdentityCard';
import { PageHeading } from '../components/ScreenUI';
import type { IdentitySnapshot } from '../native/identity';
import { useDiscoveryStore } from '../state/discoveryStore';
import { colors } from '../theme/colors';
import { layout } from '../theme/tokens';
import { FoundationScreen } from './FoundationScreen';
import { NetworkScreen } from './NetworkScreen';
import { NearbyScreen } from './NearbyScreen';
import { MessagesScreen } from './MessagesScreen';

type Tab = 'network' | 'nearby' | 'messages' | 'identity' | 'diagnostics';
const tabs: { id: Tab; label: string; icon: IconName }[] = [
  { id: 'network', label: 'Network', icon: 'network' },
  { id: 'nearby', label: 'Nearby', icon: 'nearby' },
  { id: 'messages', label: 'Messages', icon: 'message' },
  { id: 'identity', label: 'Identity', icon: 'identity' },
];

export function AppShell({ identity }: { identity: IdentitySnapshot }) {
  const [tab, setTab] = useState<Tab>('network');
  const start = useDiscoveryStore(s => s.start);
  const refresh = useDiscoveryStore(s => s.refresh);
  useEffect(() => start(), [start]);
  useEffect(() => {
    const listener = AppState.addEventListener('change', state => {
      if (state === 'active') refresh();
    });
    return () => listener.remove();
  }, [refresh]);
  useEffect(() => {
    const listener = BackHandler.addEventListener('hardwareBackPress', () => {
      if (tab === 'network') return false;
      setTab(tab === 'diagnostics' ? 'identity' : 'network');
      return true;
    });
    return () => listener.remove();
  }, [tab]);
  return (
    <SafeAreaView style={styles.safe}>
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
            {identity.displayName?.slice(0, 1).toUpperCase() ?? 'G'}
          </Text>
        </Pressable>
      </View>
      {tab === 'diagnostics' ? (
        <FoundationScreen />
      ) : (
        <ScrollView
          key={tab}
          style={styles.scroll}
          contentContainerStyle={styles.content}
          keyboardShouldPersistTaps="handled"
          showsVerticalScrollIndicator={false}
        >
          {tab === 'network' ? (
            <NetworkScreen
              onNearby={() => setTab('nearby')}
              onIdentity={() => setTab('identity')}
            />
          ) : null}
          {tab === 'nearby' ? <NearbyScreen /> : null}
          {tab === 'messages' ? (
            <MessagesScreen onNearby={() => setTab('nearby')} />
          ) : null}
          {tab === 'identity' ? (
            <>
              <PageHeading
                eyebrow="ONE PHONE. ONE GHOST."
                title="Uniquely you."
                detail="Your local identity, with no sign-up and no server in the middle."
              />
              <IdentityCard snapshot={identity} />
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
                  <Text style={styles.diagnosticsTitle}>Under the hood</Text>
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
        </ScrollView>
      )}
      <View accessibilityRole="tablist" style={styles.tabBar}>
        {tabs.map(item => {
          const selected =
            tab === item.id ||
            (tab === 'diagnostics' && item.id === 'identity');
          return (
            <Pressable
              key={item.id}
              accessibilityRole="tab"
              accessibilityLabel={`${item.label} tab`}
              accessibilityState={{ selected }}
              onPress={() => setTab(item.id)}
              style={({ pressed }) => [
                styles.tab,
                pressed ? styles.pressed : null,
              ]}
            >
              <View
                style={[styles.tabIcon, selected ? styles.selectedIcon : null]}
              >
                <Icon
                  name={item.icon}
                  color={selected ? colors.accentText : colors.textMuted}
                />
              </View>
              <Text
                style={[styles.tabText, selected ? styles.selectedText : null]}
              >
                {item.label}
              </Text>
            </Pressable>
          );
        })}
      </View>
    </SafeAreaView>
  );
}
const styles = StyleSheet.create({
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
    flex: 1,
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
  selectedIcon: { backgroundColor: colors.accentSoft },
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
