import React, { useCallback, useEffect, useState } from 'react';
import { Pressable, ScrollView, StyleSheet, Text, View } from 'react-native';
import { SafeAreaView } from 'react-native-safe-area-context';
import {
  GhostNetError,
  getEngineInfo,
  runBridgeSelfTest,
  subscribeToBridgeEvents,
} from '../native/ghostnet';
import type { EngineInfo } from '../native/ghostnet';
import type { IdentitySnapshot } from '../native/identity';
import { IdentityCard } from '../components/IdentityCard';
import { colors } from '../theme/colors';

type CheckState =
  | { status: 'idle' }
  | { status: 'running' }
  | { status: 'ok'; detail: string }
  | { status: 'failed'; detail: string };

function describeCheck(state: CheckState): string {
  switch (state.status) {
    case 'idle':
      return 'Not run yet';
    case 'running':
      return 'Running';
    case 'ok':
      return `Passed: ${state.detail}`;
    case 'failed':
      return `Failed: ${state.detail}`;
  }
}

function makeNonce(): string {
  return `t${Date.now().toString(36)}`;
}

/**
 * Home screen for Milestones 0 and 1. Shows only facts the native module actually returned.
 * No peers, radios, or messaging exist yet, and the screen says so.
 */
export function FoundationScreen({
  identity,
}: {
  identity: IdentitySnapshot;
}): React.JSX.Element {
  const [info, setInfo] = useState<EngineInfo | null>(null);
  const [infoError, setInfoError] = useState<string | null>(null);
  const [callCheck, setCallCheck] = useState<CheckState>({ status: 'idle' });
  const [eventCheck, setEventCheck] = useState<CheckState>({ status: 'idle' });
  const [errorCheck, setErrorCheck] = useState<CheckState>({ status: 'idle' });

  useEffect(() => {
    let cancelled = false;
    getEngineInfo()
      .then(result => {
        if (!cancelled) {
          setInfo(result);
        }
      })
      .catch((error: unknown) => {
        if (!cancelled) {
          setInfoError(error instanceof GhostNetError ? error.code : 'UNKNOWN');
        }
      });
    return () => {
      cancelled = true;
    };
  }, []);

  const runSelfTest = useCallback(async () => {
    const nonce = makeNonce();
    setCallCheck({ status: 'running' });
    setEventCheck({ status: 'running' });
    let eventSeen = false;
    let unsubscribe: (() => void) | undefined;
    try {
      unsubscribe = subscribeToBridgeEvents(event => {
        if (event.type === 'SELF_TEST' && event.nonce === nonce) {
          eventSeen = true;
        }
      });
      const result = await runBridgeSelfTest(nonce);
      setCallCheck(
        result.nonce === nonce
          ? { status: 'ok', detail: `core ${result.coreVersion}` }
          : { status: 'failed', detail: 'nonce mismatch' },
      );
      // Allow the event to be delivered to JS before judging it.
      await new Promise<void>(resolve => setTimeout(resolve, 200));
      setEventCheck(
        eventSeen
          ? { status: 'ok', detail: 'native event received' }
          : { status: 'failed', detail: 'no event received' },
      );
    } catch (error) {
      const code = error instanceof GhostNetError ? error.code : 'UNKNOWN';
      setCallCheck({ status: 'failed', detail: code });
      setEventCheck({ status: 'failed', detail: 'not reached' });
    } finally {
      unsubscribe?.();
    }
  }, []);

  const runErrorPath = useCallback(async () => {
    setErrorCheck({ status: 'running' });
    try {
      await runBridgeSelfTest('');
      setErrorCheck({ status: 'failed', detail: 'empty nonce was accepted' });
    } catch (error) {
      if (error instanceof GhostNetError && error.code === 'INVALID_ARGUMENT') {
        setErrorCheck({ status: 'ok', detail: 'INVALID_ARGUMENT returned' });
      } else {
        const code = error instanceof GhostNetError ? error.code : 'UNKNOWN';
        setErrorCheck({ status: 'failed', detail: code });
      }
    }
  }, []);

  return (
    <SafeAreaView style={styles.safe}>
      <ScrollView contentContainerStyle={styles.content}>
        <Text accessibilityRole="header" style={styles.title}>
          GhostNet
        </Text>
        <Text style={styles.subtitle}>
          Foundation build (Milestones 0 and 1)
        </Text>

        <IdentityCard snapshot={identity} />

        <View style={styles.card}>
          <Text style={styles.cardTitle}>Not implemented yet</Text>
          <Text style={styles.body}>
            Peer discovery, messaging, and relaying do not exist in this build.
            Nothing on this screen reports nearby devices or connectivity.
          </Text>
        </View>

        <View style={styles.card}>
          <Text style={styles.cardTitle}>Native engine</Text>
          {info ? (
            <>
              <Text style={styles.body}>Core version: {info.coreVersion}</Text>
              <Text style={styles.body}>
                Protocol version: {info.protocolVersion}
              </Text>
            </>
          ) : (
            <Text style={styles.body}>
              {infoError
                ? `Unavailable (${infoError})`
                : 'Loading engine information'}
            </Text>
          )}
        </View>

        <View style={styles.card}>
          <Text style={styles.cardTitle}>Bridge self-test</Text>
          <Text style={styles.body}>
            Kotlin call: {describeCheck(callCheck)}
          </Text>
          <Text style={styles.body}>
            Kotlin event: {describeCheck(eventCheck)}
          </Text>
          <Text style={styles.body}>
            Error path: {describeCheck(errorCheck)}
          </Text>
          <View style={styles.row}>
            <Pressable
              accessibilityRole="button"
              accessibilityLabel="Run bridge self-test"
              onPress={runSelfTest}
              style={styles.button}
            >
              <Text style={styles.buttonText}>Run self-test</Text>
            </Pressable>
            <Pressable
              accessibilityRole="button"
              accessibilityLabel="Test error path"
              onPress={runErrorPath}
              style={styles.button}
            >
              <Text style={styles.buttonText}>Test error path</Text>
            </Pressable>
          </View>
        </View>
      </ScrollView>
    </SafeAreaView>
  );
}

const styles = StyleSheet.create({
  safe: { flex: 1, backgroundColor: colors.background },
  content: { padding: 20, gap: 16 },
  title: { color: colors.text, fontSize: 32, fontWeight: '700' },
  subtitle: { color: colors.textMuted, fontSize: 16 },
  card: {
    backgroundColor: colors.surface,
    borderRadius: 12,
    padding: 16,
    gap: 8,
  },
  cardTitle: { color: colors.text, fontSize: 18, fontWeight: '600' },
  body: { color: colors.text, fontSize: 16 },
  row: { flexDirection: 'row', gap: 12, flexWrap: 'wrap', marginTop: 8 },
  button: {
    backgroundColor: colors.accent,
    borderRadius: 8,
    paddingHorizontal: 16,
    paddingVertical: 12,
    minHeight: 48,
    justifyContent: 'center',
  },
  buttonText: { color: colors.onAccent, fontSize: 16, fontWeight: '600' },
});
