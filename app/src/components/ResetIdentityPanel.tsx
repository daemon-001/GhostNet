import React, { useState } from 'react';
import { StyleSheet, View } from 'react-native';
import { BodyText } from './Card';
import { Button } from './Button';

type Props = {
  busy: boolean;
  onConfirm: () => void;
};

/** Two-step reset (IDN-6). The first tap only reveals the warning; the second deletes. */
export function ResetIdentityPanel({
  busy,
  onConfirm,
}: Props): React.JSX.Element {
  const [confirming, setConfirming] = useState(false);

  if (!confirming) {
    return (
      <Button
        label="Reset identity"
        variant="secondary"
        disabled={busy}
        onPress={() => setConfirming(true)}
      />
    );
  }
  return (
    <View style={styles.panel}>
      <BodyText>
        This deletes this device's identity keys. It cannot be undone. Anyone
        you pair with in future versions would need to pair with you again.
      </BodyText>
      <View style={styles.row}>
        <Button
          label="Delete identity"
          accessibilityLabel="Confirm delete identity"
          variant="danger"
          disabled={busy}
          onPress={onConfirm}
        />
        <Button
          label="Cancel"
          accessibilityLabel="Cancel identity reset"
          variant="secondary"
          disabled={busy}
          onPress={() => setConfirming(false)}
        />
      </View>
    </View>
  );
}

const styles = StyleSheet.create({
  panel: { gap: 12 },
  row: { flexDirection: 'row', gap: 12, flexWrap: 'wrap' },
});
