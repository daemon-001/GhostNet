import React from 'react';
import { StyleSheet, View } from 'react-native';
import { colors } from '../theme/colors';

export type IconName =
  | 'network'
  | 'nearby'
  | 'message'
  | 'identity'
  | 'arrow'
  | 'shield'
  | 'diagnostics'
  | 'broadcast'
  | 'check'
  | 'close';

/** A single 24-unit, two-pixel stroke vocabulary, rendered by native views. */
export function Icon({
  name,
  color = colors.textMuted,
}: {
  name: IconName;
  color?: string;
}) {
  const line = { backgroundColor: color };
  return (
    <View
      accessible={false}
      importantForAccessibility="no-hide-descendants"
      style={styles.box}
    >
      {name === 'network' || name === 'nearby' ? (
        <>
          <View
            style={[styles.circle, styles.outerCircle, { borderColor: color }]}
          />
          <View
            style={[styles.circle, styles.innerCircle, { borderColor: color }]}
          />
          <View style={[styles.dot, line]} />
          {name === 'nearby' ? <View style={[styles.ray, line]} /> : null}
        </>
      ) : null}
      {name === 'message' ? (
        <>
          <View style={[styles.message, { borderColor: color }]} />
          <View style={[styles.messageTail, { borderColor: color }]} />
          <View style={[styles.messageLine, line]} />
        </>
      ) : null}
      {name === 'identity' ? (
        <>
          <View
            style={[styles.circle, styles.headCircle, { borderColor: color }]}
          />
          <View style={[styles.shoulders, { borderColor: color }]} />
        </>
      ) : null}
      {name === 'arrow' ? (
        <>
          <View style={[styles.arrowLine, line]} />
          <View style={[styles.arrowHead, { borderColor: color }]} />
        </>
      ) : null}
      {name === 'shield' ? (
        <>
          <View style={[styles.shield, { borderColor: color }]} />
          <View style={[styles.check, { borderColor: color }]} />
        </>
      ) : null}
      {name === 'diagnostics'
        ? [6, 14, 9, 19].map((height, i) => (
            <View
              key={i}
              style={[
                styles.bar,
                line,
                { left: 3 + i * 5, height, top: 21 - height },
              ]}
            />
          ))
        : null}
      {name === 'broadcast' ? (
        <>
          <View style={[styles.dot, line]} />
          <View
            style={[
              styles.circle,
              styles.innerCircle,
              styles.arcs,
              { borderColor: color },
            ]}
          />
          <View
            style={[
              styles.circle,
              styles.outerCircle,
              styles.arcs,
              { borderColor: color },
            ]}
          />
        </>
      ) : null}
      {name === 'check' ? (
        <View style={[styles.tick, { borderColor: color }]} />
      ) : null}
      {name === 'close' ? (
        <>
          <View
            style={[styles.cross, line, { transform: [{ rotate: '45deg' }] }]}
          />
          <View
            style={[styles.cross, line, { transform: [{ rotate: '-45deg' }] }]}
          />
        </>
      ) : null}
    </View>
  );
}

const styles = StyleSheet.create({
  outerCircle: { width: 20, height: 20, left: 2, top: 2 },
  innerCircle: { width: 10, height: 10, left: 7, top: 7 },
  headCircle: { width: 8, height: 8, left: 8, top: 2 },
  box: { width: 24, height: 24 },
  circle: { position: 'absolute', borderWidth: 1.6, borderRadius: 24 },
  dot: {
    position: 'absolute',
    left: 10,
    top: 10,
    width: 4,
    height: 4,
    borderRadius: 4,
  },
  ray: {
    position: 'absolute',
    left: 12,
    top: 2,
    width: 2,
    height: 10,
    transform: [{ rotate: '35deg' }],
  },
  message: {
    position: 'absolute',
    left: 2,
    top: 3,
    width: 20,
    height: 16,
    borderWidth: 1.6,
    borderRadius: 5,
  },
  messageTail: {
    position: 'absolute',
    left: 5,
    top: 17,
    width: 5,
    height: 5,
    borderLeftWidth: 1.6,
    transform: [{ rotate: '25deg' }],
  },
  messageLine: {
    position: 'absolute',
    width: 10,
    height: 1.6,
    left: 7,
    top: 10,
  },
  shoulders: {
    position: 'absolute',
    left: 4,
    top: 13,
    width: 16,
    height: 9,
    borderWidth: 1.6,
    borderTopLeftRadius: 12,
    borderTopRightRadius: 12,
    borderBottomLeftRadius: 3,
    borderBottomRightRadius: 3,
  },
  arrowLine: { position: 'absolute', left: 3, top: 11, height: 2, width: 17 },
  arrowHead: {
    position: 'absolute',
    left: 12,
    top: 6,
    width: 11,
    height: 11,
    borderTopWidth: 2,
    borderRightWidth: 2,
    transform: [{ rotate: '45deg' }],
  },
  shield: {
    position: 'absolute',
    left: 4,
    top: 2,
    width: 16,
    height: 20,
    borderWidth: 1.6,
    borderTopLeftRadius: 4,
    borderTopRightRadius: 4,
    borderBottomLeftRadius: 12,
    borderBottomRightRadius: 12,
  },
  check: {
    position: 'absolute',
    left: 9,
    top: 8,
    width: 6,
    height: 4,
    borderLeftWidth: 1.6,
    borderBottomWidth: 1.6,
    transform: [{ rotate: '-45deg' }],
  },
  bar: { position: 'absolute', width: 2, borderRadius: 2 },
  arcs: { borderTopColor: 'transparent', borderBottomColor: 'transparent' },
  tick: {
    position: 'absolute',
    left: 6,
    top: 6,
    width: 12,
    height: 7,
    borderLeftWidth: 2,
    borderBottomWidth: 2,
    transform: [{ rotate: '-45deg' }],
  },
  cross: { position: 'absolute', width: 20, height: 2, left: 2, top: 11 },
});
