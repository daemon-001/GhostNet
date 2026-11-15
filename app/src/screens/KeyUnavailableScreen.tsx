import React from 'react';
import { ScrollView, StyleSheet, Text } from 'react-native';
import { SafeAreaView } from 'react-native-safe-area-context';
import { BodyText, Card } from '../components/Card';
import { Button } from '../components/Button';
import { ResetIdentityPanel } from '../components/ResetIdentityPanel';
import { describeIdentityError } from '../native/identity';
import type { IdentitySnapshot } from '../native/identity';
import { useIdentityStore } from '../state/identityStore';
import { colors } from '../theme/colors';

/** IDN-5: the stored identity exists but its keys cannot be read. Never replaced silently. */
export function KeyUnavailableScreen({
  snapshot,
}: {
  snapshot: IdentitySnapshot;
}): React.JSX.Element {
  const busy = useIdentityStore(s => s.busy);
  const errorCode = useIdentityStore(s => s.errorCode);
  const reset = useIdentityStore(s => s.reset);
  const refresh = useIdentityStore(s => s.refresh);

  return (
    <SafeAreaView style={styles.safe}>
      <ScrollView contentContainerStyle={styles.content}>
        <Text accessibilityRole="header" style={styles.title}>
          Identity keys unavailable
        </Text>
        <Card title="What happened">
          <BodyText>
            GhostNet found your identity
            {snapshot.displayName ? ` "${snapshot.displayName}"` : ''}, but this
            phone's secure key store can no longer unlock its keys. This can
            happen after some system updates or security changes.
          </BodyText>
          {snapshot.fingerprint ? (
            <BodyText muted>
              Lost identity fingerprint: {snapshot.fingerprint}
            </BodyText>
          ) : null}
          <BodyText>
            GhostNet will not create a new identity on its own. You can try
            again, or reset and create a new identity.
          </BodyText>
          {errorCode ? (
            <Text accessibilityLiveRegion="polite" style={styles.error}>
              {describeIdentityError(errorCode)}
            </Text>
          ) : null}
          <Button
            label="Try again"
            variant="secondary"
            disabled={busy}
            onPress={() => refresh()}
          />
          <ResetIdentityPanel busy={busy} onConfirm={() => reset()} />
        </Card>
      </ScrollView>
    </SafeAreaView>
  );
}

const styles = StyleSheet.create({
  safe: { flex: 1, backgroundColor: colors.background },
  content: { padding: 20, gap: 16 },
  title: { color: colors.text, fontSize: 28, fontWeight: '700' },
  error: { color: colors.errorText, fontSize: 16 },
});
