import React, { useState } from 'react';
import { Text, TextInput, StyleSheet } from 'react-native';
import { BodyText, Card } from './Card';
import { ResetIdentityPanel } from './ResetIdentityPanel';
import type { IdentitySnapshot } from '../native/identity';
import { describeIdentityError } from '../native/identity';
import { useIdentityStore } from '../state/identityStore';
import { colors } from '../theme/colors';
import { Button } from './Button';

/** Shows the READY identity. All values come from Kotlin; nothing here is derived or guessed. */
export function IdentityCard({
  snapshot,
}: {
  snapshot: IdentitySnapshot;
}): React.JSX.Element {
  const busy = useIdentityStore(s => s.busy);
  const errorCode = useIdentityStore(s => s.errorCode);
  const reset = useIdentityStore(s => s.reset);
  const rename = useIdentityStore(s => s.rename);
  const [name, setName] = useState(snapshot.displayName ?? '');
  const created = snapshot.createdAtEpochMs
    ? new Date(snapshot.createdAtEpochMs).toLocaleString()
    : 'unknown';

  return (
    <Card title="Your identity">
      <BodyText>Display name: {snapshot.displayName ?? 'unknown'}</BodyText>
      <TextInput
        accessibilityLabel="Edit display name"
        value={name}
        onChangeText={setName}
        maxLength={64}
        editable={!busy}
        autoCorrect={false}
        placeholder="Display name"
        placeholderTextColor={colors.textMuted}
        style={styles.input}
      />
      <Button
        label="Save display name"
        variant="secondary"
        disabled={busy || !name.trim() || name === snapshot.displayName}
        onPress={() => rename(name)}
      />
      <Text style={styles.label}>IDENTITY FINGERPRINT</Text>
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
    color: colors.accentText,
    fontSize: 17,
    fontFamily: 'monospace',
    letterSpacing: 1.2,
    lineHeight: 30,
    paddingVertical: 12,
  },
  input: {
    backgroundColor: colors.background,
    borderWidth: 1,
    borderColor: colors.border,
    color: colors.text,
    padding: 14,
    fontSize: 16,
    minHeight: 52,
    borderRadius: 14,
    marginTop: 8,
  },
  label: {
    color: colors.textMuted,
    fontSize: 10,
    fontWeight: '600',
    letterSpacing: 1.5,
    marginTop: 24,
  },
  error: { color: colors.errorText, fontSize: 16 },
});
