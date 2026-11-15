import React, { useEffect } from 'react';
import { ActivityIndicator, StyleSheet, Text, View } from 'react-native';
import { SafeAreaView } from 'react-native-safe-area-context';
import { Button } from '../components/Button';
import { describeIdentityError } from '../native/identity';
import { useIdentityStore } from '../state/identityStore';
import { colors } from '../theme/colors';
import { FoundationScreen } from './FoundationScreen';
import { KeyUnavailableScreen } from './KeyUnavailableScreen';
import { OnboardingScreen } from './OnboardingScreen';

/** Chooses the screen from the identity state reported by Kotlin. */
export function IdentityGate(): React.JSX.Element {
  const snapshot = useIdentityStore(s => s.snapshot);
  const errorCode = useIdentityStore(s => s.errorCode);
  const start = useIdentityStore(s => s.start);
  const refresh = useIdentityStore(s => s.refresh);

  useEffect(() => start(), [start]);

  if (!snapshot || snapshot.state === 'LOADING') {
    if (!snapshot && errorCode) {
      return (
        <Centered>
          <Text style={styles.text}>{describeIdentityError(errorCode)}</Text>
          <Button label="Try again" onPress={() => refresh()} />
        </Centered>
      );
    }
    return (
      <Centered>
        <ActivityIndicator color={colors.accent} />
        <Text style={styles.text}>Loading identity</Text>
      </Centered>
    );
  }
  switch (snapshot.state) {
    case 'UNINITIALIZED':
      return <OnboardingScreen />;
    case 'KEY_UNAVAILABLE':
      return <KeyUnavailableScreen snapshot={snapshot} />;
    case 'ERROR':
      return (
        <Centered>
          <Text style={styles.text}>
            {describeIdentityError(snapshot.errorCode ?? 'UNKNOWN')}
          </Text>
          <Button label="Try again" onPress={() => refresh()} />
        </Centered>
      );
    case 'READY':
      return <FoundationScreen identity={snapshot} />;
  }
}

function Centered({ children }: { children: React.ReactNode }) {
  return (
    <SafeAreaView style={styles.safe}>
      <View style={styles.center}>{children}</View>
    </SafeAreaView>
  );
}

const styles = StyleSheet.create({
  safe: { flex: 1, backgroundColor: colors.background },
  center: {
    flex: 1,
    alignItems: 'center',
    justifyContent: 'center',
    gap: 16,
    padding: 24,
  },
  text: { color: colors.text, fontSize: 16, textAlign: 'center' },
});
