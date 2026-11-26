import React from 'react';
import { StyleSheet, Text, View } from 'react-native';
import { Button } from '../components/Button';
import { GhostMark } from '../components/GhostMark';
import { PageHeading, Tag } from '../components/ScreenUI';
import { colors } from '../theme/colors';

export function MessagesScreen({ onNearby }: { onNearby: () => void }) {
  return (
    <>
      <PageHeading
        eyebrow="A LITTLE LESS DISCONNECTED"
        title="Your whispers."
        detail="Private conversations, built for a world that isn’t always online."
      />
      <View style={styles.card}>
        <Tag label="IN DEVELOPMENT" />
        <View style={styles.ghost}>
          <GhostMark size={88} dim />
        </View>
        <Text accessibilityRole="header" style={styles.title}>
          Good things are haunting.
        </Text>
        <Text style={styles.detail}>
          Direct messaging, secure pairing, and encrypted relay are the next
          milestones. No messages are sent by this build.
        </Text>
        <View style={styles.divider} />
        <Text style={styles.label}>FIRST, FIND YOUR PEOPLE</Text>
        <Text style={styles.detail}>
          Explore nearby phones while we build the path from hello to
          conversation.
        </Text>
        <Button label="Explore nearby devices" onPress={onNearby} />
      </View>
    </>
  );
}
const styles = StyleSheet.create({
  card: {
    backgroundColor: colors.surface,
    padding: 24,
    borderRadius: 24,
    borderWidth: 1,
    borderColor: colors.border,
    gap: 20,
  },
  ghost: { alignItems: 'center', paddingVertical: 28 },
  title: {
    color: colors.text,
    fontSize: 25,
    fontWeight: '600',
    letterSpacing: -0.7,
  },
  detail: { color: colors.textMuted, fontSize: 15, lineHeight: 24 },
  divider: { height: 1, backgroundColor: colors.border, marginVertical: 4 },
  label: {
    color: colors.accentText,
    fontSize: 11,
    fontWeight: '700',
    letterSpacing: 1.4,
  },
});
