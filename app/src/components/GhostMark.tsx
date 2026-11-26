import React from 'react';
import { StyleSheet, View } from 'react-native';
import { colors } from '../theme/colors';

/** Original geometric mascot, drawn with native views; no image download or font required. */
export function GhostMark({
  size = 44,
  dim = false,
}: {
  size?: number;
  dim?: boolean;
}) {
  const fill = dim ? colors.accentText : colors.text;
  return (
    <View
      accessible={false}
      importantForAccessibility="no-hide-descendants"
      style={{ width: size, height: size }}
    >
      <View
        style={[
          styles.body,
          {
            backgroundColor: fill,
            left: size * 0.17,
            top: size * 0.1,
            width: size * 0.66,
            height: size * 0.69,
            borderTopLeftRadius: size,
            borderTopRightRadius: size,
            borderBottomLeftRadius: size * 0.08,
            borderBottomRightRadius: size * 0.08,
          },
        ]}
      />
      {[0.17, 0.39, 0.61].map(left => (
        <View
          key={left}
          style={[
            styles.foot,
            {
              left: size * left,
              top: size * 0.67,
              width: size * 0.22,
              height: size * 0.22,
              borderBottomLeftRadius: size * 0.12,
              borderBottomRightRadius: size * 0.12,
              backgroundColor: fill,
            },
          ]}
        />
      ))}
      {[0.34, 0.57].map(left => (
        <View
          key={left}
          style={[
            styles.eye,
            {
              left: size * left,
              top: size * 0.36,
              width: size * 0.09,
              height: size * 0.14,
              borderRadius: size,
              backgroundColor: colors.background,
            },
          ]}
        />
      ))}
    </View>
  );
}
const styles = StyleSheet.create({
  body: { position: 'absolute' },
  foot: { position: 'absolute' },
  eye: { position: 'absolute' },
});
