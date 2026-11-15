import React, { useState } from 'react';
import { ScrollView, StyleSheet, Text, TextInput } from 'react-native';
import { SafeAreaView } from 'react-native-safe-area-context';
import { BodyText, Card } from '../components/Card';
import { Button } from '../components/Button';
import { describeIdentityError } from '../native/identity';
import { useIdentityStore } from '../state/identityStore';
import { colors } from '../theme/colors';

/** First launch: explain GhostNet honestly and create the local identity. */
export function OnboardingScreen(): React.JSX.Element {
  const [name, setName] = useState('');
  const busy = useIdentityStore(s => s.busy);
  const errorCode = useIdentityStore(s => s.errorCode);
  const create = useIdentityStore(s => s.create);

  return (
    <SafeAreaView style={styles.safe}>
      <ScrollView
        contentContainerStyle={styles.content}
        keyboardShouldPersistTaps="handled"
      >
        <Text accessibilityRole="header" style={styles.title}>
          Welcome to GhostNet
        </Text>
        <Card title="What GhostNet is for">
          <BodyText>
            GhostNet is being built to let nearby phones pass messages to each
            other over Bluetooth and Wi-Fi, without internet or a server.
          </BodyText>
          <BodyText>
            Range and delivery will depend on how many GhostNet phones are
            nearby. Delivery is never guaranteed.
          </BodyText>
          <BodyText muted>
            This build only creates your identity. Nearby discovery and
            messaging are not available yet.
          </BodyText>
        </Card>
        <Card title="Create your identity">
          <BodyText>
            Your identity is a key pair created and kept on this phone. It is
            not linked to your phone number, account, or hardware IDs.
          </BodyText>
          <Text style={styles.label} nativeID="displayNameLabel">
            Display name
          </Text>
          <TextInput
            accessibilityLabel="Display name"
            accessibilityLabelledBy="displayNameLabel"
            value={name}
            onChangeText={setName}
            maxLength={64}
            autoCapitalize="words"
            autoCorrect={false}
            editable={!busy}
            placeholder="How nearby people will see you"
            placeholderTextColor={colors.textMuted}
            style={styles.input}
          />
          <BodyText muted>
            Others will see this name, but they cannot verify it until you pair.
          </BodyText>
          {errorCode ? (
            <Text accessibilityLiveRegion="polite" style={styles.error}>
              {describeIdentityError(errorCode)}
            </Text>
          ) : null}
          <Button
            label={busy ? 'Creating identity…' : 'Create identity'}
            accessibilityLabel="Create identity"
            disabled={busy || name.trim().length === 0}
            onPress={() => create(name)}
          />
        </Card>
      </ScrollView>
    </SafeAreaView>
  );
}

const styles = StyleSheet.create({
  safe: { flex: 1, backgroundColor: colors.background },
  content: { padding: 20, gap: 16 },
  title: { color: colors.text, fontSize: 28, fontWeight: '700' },
  label: { color: colors.text, fontSize: 16, fontWeight: '600', marginTop: 8 },
  input: {
    color: colors.text,
    borderColor: colors.textMuted,
    borderWidth: 1,
    borderRadius: 8,
    paddingHorizontal: 12,
    paddingVertical: 10,
    fontSize: 16,
    minHeight: 48,
  },
  error: { color: colors.errorText, fontSize: 16 },
});
