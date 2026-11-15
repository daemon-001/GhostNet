import React from 'react';
import { Text, StyleSheet } from 'react-native';
import { BodyText, Card } from './Card';
import { ResetIdentityPanel } from './ResetIdentityPanel';
import type { IdentitySnapshot } from '../native/identity';
import { describeIdentityError } from '../native/identity';
import { useIdentityStore } from '../state/identityStore';
import { colors } from '../theme/colors';

/** Shows the READY identity. All values come from Kotlin; nothing here is derived or guessed. */
export function IdentityCard({
  snapshot,
}: {
  snapshot: IdentitySnapshot;
}): React.JSX.Element {
  const busy = useIdentityStore(s => s.busy);
  const errorCode = useIdentityStore(s => s.errorCode);
  const reset = useIdentityStore(s => s.reset);
  const created = snapshot.createdAtEpochMs
    ? new Date(snapshot.createdAtEpochMs).toLocaleString()
    : 'unknown';

  return (
    <Card title="Your identity">
      <BodyText>Display name: {snapshot.displayName ?? 'unknown'}</BodyText>
      <Text
        accessibilityLabel={`Fingerprint ${snapshot.fingerprint ?? 'unknown'}`}
        style={styles.fingerprint}
        selectable
      >
        {snapshot.fingerprint ?? 'unknown'}
      </Text>
      <BodyText muted>
        Compare this fingerprint with a friend when pairing (coming in a later
        version).
      </BodyText>
      <BodyText muted>Created: {created}</BodyText>
      {errorCode ? (
        <Text accessibilityLiveRegion="polite" style={styles.error}>
          {describeIdentityError(errorCode)}
        </Text>
      ) : null}
      <ResetIdentityPanel busy={busy} onConfirm={() => reset()} />
    </Card>
  );
}

const styles = StyleSheet.create({
  fingerprint: {
    color: colors.text,
    fontSize: 18,
    fontFamily: 'monospace',
    letterSpacing: 1,
  },
  error: { color: colors.errorText, fontSize: 16 },
});
