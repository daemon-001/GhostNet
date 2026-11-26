import React from 'react';
import { StyleSheet, Text, View } from 'react-native';
import { colors } from '../theme/colors';

export function PageHeading({
  eyebrow,
  title,
  detail,
}: {
  eyebrow: string;
  title: string;
  detail: string;
}) {
  return (
    <View style={styles.heading}>
      <Text style={styles.eyebrow}>{eyebrow}</Text>
      <Text accessibilityRole="header" style={styles.title}>
        {title}
      </Text>
      <Text style={styles.detail}>{detail}</Text>
    </View>
  );
}
export function SectionHeading({
  title,
  aside,
}: {
  title: string;
  aside?: string;
}) {
  return (
    <View style={styles.section}>
      <Text accessibilityRole="header" style={styles.sectionTitle}>
        {title}
      </Text>
      {aside ? <Text style={styles.aside}>{aside}</Text> : null}
    </View>
  );
}
export function Tag({
  label,
  live = false,
}: {
  label: string;
  live?: boolean;
}) {
  return (
    <View style={[styles.tag, live ? styles.liveTag : null]}>
      <View style={[styles.dot, live ? styles.liveDot : null]} />
      <Text style={[styles.tagText, live ? styles.liveText : null]}>
        {label}
      </Text>
    </View>
  );
}
const styles = StyleSheet.create({
  heading: { gap: 12, marginBottom: 8 },
  eyebrow: {
    color: colors.accentText,
    fontSize: 11,
    fontWeight: '700',
    letterSpacing: 2.2,
  },
  title: {
    color: colors.text,
    fontSize: 36,
    lineHeight: 43,
    fontWeight: '700',
    letterSpacing: -1.5,
  },
  detail: {
    color: colors.textMuted,
    fontSize: 15,
    lineHeight: 23,
    maxWidth: 460,
  },
  section: {
    flexDirection: 'row',
    justifyContent: 'space-between',
    alignItems: 'center',
    gap: 12,
    flexWrap: 'wrap',
  },
  sectionTitle: { color: colors.text, fontSize: 17, fontWeight: '600' },
  aside: { color: colors.textMuted, fontSize: 12 },
  tag: {
    alignSelf: 'flex-start',
    flexDirection: 'row',
    alignItems: 'center',
    gap: 7,
    paddingVertical: 7,
    paddingHorizontal: 11,
    backgroundColor: colors.surfaceRaised,
    borderRadius: 20,
    borderWidth: 1,
    borderColor: colors.border,
  },
  liveTag: {
    backgroundColor: colors.successSoft,
    borderColor: colors.successSoft,
  },
  dot: {
    width: 5,
    height: 5,
    borderRadius: 4,
    backgroundColor: colors.textMuted,
  },
  liveDot: { backgroundColor: colors.success },
  tagText: {
    color: colors.textMuted,
    fontSize: 11,
    fontWeight: '600',
    letterSpacing: 0.4,
  },
  liveText: { color: colors.success },
});
