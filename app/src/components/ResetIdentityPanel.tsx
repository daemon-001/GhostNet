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
        This deletes your identity keys, message history, trust decisions, and
        queued packets on this phone. It cannot be undone. You will need to pair
        with your people again.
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
