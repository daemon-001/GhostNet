import React, { useState } from 'react';
import {
  KeyboardAvoidingView,
  Platform,
  ScrollView,
  StyleSheet,
  Text,
  TextInput,
  View,
} from 'react-native';
import { SafeAreaView } from 'react-native-safe-area-context';
import { Button } from '../components/Button';
import { GhostMark } from '../components/GhostMark';
import { Icon } from '../components/Icon';
import { Radar } from '../components/Radar';
import { describeIdentityError } from '../native/identity';
import { useIdentityStore } from '../state/identityStore';
import { colors } from '../theme/colors';
import { layout } from '../theme/tokens';

export function OnboardingScreen(): React.JSX.Element {
  const [name, setName] = useState('');
  const busy = useIdentityStore(s => s.busy);
  const errorCode = useIdentityStore(s => s.errorCode);
  const create = useIdentityStore(s => s.create);
  return (
    <SafeAreaView style={styles.safe}>
      <KeyboardAvoidingView
        style={styles.safe}
        behavior={Platform.OS === 'ios' ? 'padding' : undefined}
      >
        <ScrollView
          contentContainerStyle={styles.content}
          keyboardShouldPersistTaps="handled"
          showsVerticalScrollIndicator={false}
        >
          <View style={styles.brand}>
            <GhostMark size={30} dim />
            <Text style={styles.wordmark}>ghostnet.</Text>
            <View style={styles.pill}>
              <Text style={styles.pillText}>OFFLINE BY DESIGN</Text>
            </View>
          </View>
          <View style={styles.hero}>
            <Radar compact />
            <Text style={styles.eyebrow}>NO SIGNAL? STILL HERE.</Text>
            <Text accessibilityRole="header" style={styles.title}>
              {'The internet vanishes.\nYou don’t have to.'}
            </Text>
            <Text style={styles.subtitle}>
              Find nearby people over Bluetooth. No accounts, no servers, no
              internet required.
            </Text>
          </View>
          <View style={styles.form}>
            <Text accessibilityRole="header" style={styles.formTitle}>
              Create your identity
            </Text>
            <Text style={styles.guide}>Every good ghost needs a name.</Text>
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
              placeholder="What should we call you?"
              placeholderTextColor={colors.textMuted}
              style={styles.input}
              returnKeyType="done"
              onSubmitEditing={() => {
                if (!busy && name.trim()) create(name);
              }}
            />
            <Text style={styles.helper}>
              1–32 characters. Only a random alias is broadcast during
              discovery.
            </Text>
            {errorCode ? (
              <Text accessibilityLiveRegion="polite" style={styles.error}>
                {describeIdentityError(errorCode)}
              </Text>
            ) : null}
            <Button
              label={busy ? 'Creating your ghost…' : 'Step off the grid'}
              accessibilityLabel="Create identity"
              disabled={busy || name.trim().length === 0}
              onPress={() => create(name)}
            />
          </View>
          <View style={styles.privacy}>
            <Icon name="shield" color={colors.accentText} />
            <Text style={styles.privacyText}>
              Your identity keys are created and kept on this phone. Your phone
              number and email stay out of it.
            </Text>
          </View>
          <Text style={styles.footnote}>
            Experimental prototype · Nearby discovery is available. Secure
            messaging is in development.
          </Text>
        </ScrollView>
      </KeyboardAvoidingView>
    </SafeAreaView>
  );
}
const styles = StyleSheet.create({
  safe: { flex: 1, backgroundColor: colors.background },
  content: {
    padding: layout.gutter,
    gap: 24,
    maxWidth: layout.maxWidth,
    width: '100%',
    alignSelf: 'center',
    paddingBottom: 40,
  },
  brand: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: 8,
    flexWrap: 'wrap',
  },
  wordmark: {
    color: colors.text,
    fontSize: 24,
    fontWeight: '700',
    letterSpacing: -1,
  },
  pill: {
    marginLeft: 'auto',
    paddingHorizontal: 9,
    paddingVertical: 6,
    borderRadius: 8,
    borderWidth: 1,
    borderColor: colors.border,
  },
  pillText: {
    color: colors.textMuted,
    fontSize: 9,
    letterSpacing: 1,
    fontWeight: '600',
  },
  hero: { gap: 16, alignItems: 'center', paddingVertical: 8 },
  eyebrow: {
    color: colors.accentText,
    fontSize: 10,
    fontWeight: '700',
    letterSpacing: 2.2,
    marginTop: 4,
  },
  title: {
    color: colors.text,
    fontSize: 33,
    lineHeight: 41,
    fontWeight: '700',
    letterSpacing: -1.3,
    textAlign: 'center',
  },
  subtitle: {
    color: colors.textMuted,
    fontSize: 15,
    lineHeight: 23,
    textAlign: 'center',
    maxWidth: 360,
  },
  form: {
    backgroundColor: colors.surface,
    borderWidth: 1,
    borderColor: colors.border,
    borderRadius: 24,
    padding: 20,
    gap: 12,
  },
  formTitle: {
    color: colors.text,
    fontSize: 20,
    fontWeight: '600',
    letterSpacing: -0.5,
  },
  guide: { color: colors.textMuted, fontSize: 14, marginBottom: 8 },
  label: { color: colors.text, fontSize: 13, fontWeight: '500' },
  input: {
    backgroundColor: colors.background,
    color: colors.text,
    borderWidth: 1,
    borderColor: colors.border,
    borderRadius: 14,
    paddingHorizontal: 16,
    paddingVertical: 14,
    fontSize: 16,
    minHeight: 54,
  },
  helper: {
    color: colors.textMuted,
    fontSize: 12,
    lineHeight: 19,
    marginBottom: 8,
  },
  error: { color: colors.errorText, fontSize: 14, lineHeight: 21 },
  privacy: { flexDirection: 'row', gap: 12 },
  privacyText: {
    flex: 1,
    color: colors.textMuted,
    fontSize: 12,
    lineHeight: 20,
  },
  footnote: {
    color: colors.textMuted,
    fontSize: 11,
    lineHeight: 18,
    textAlign: 'center',
  },
});
