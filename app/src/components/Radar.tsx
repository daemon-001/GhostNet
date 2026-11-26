import React, { useEffect, useRef, useState } from 'react';
import {
  AccessibilityInfo,
  Animated,
  AppState,
  Easing,
  StyleSheet,
  View,
} from 'react-native';
import { GhostMark } from './GhostMark';
import { colors } from '../theme/colors';
import { motion } from '../theme/tokens';

export function Radar({
  active = false,
  compact = false,
}: {
  active?: boolean;
  compact?: boolean;
}) {
  const pulse = useRef(new Animated.Value(0)).current;
  const [reduced, setReduced] = useState(true);
  const [foreground, setForeground] = useState(
    AppState.currentState === 'active',
  );
  useEffect(() => {
    let mounted = true;
    AccessibilityInfo.isReduceMotionEnabled().then(value => {
      if (mounted) setReduced(value);
    });
    const motionSub = AccessibilityInfo.addEventListener(
      'reduceMotionChanged',
      setReduced,
    );
    const appSub = AppState.addEventListener('change', value =>
      setForeground(value === 'active'),
    );
    return () => {
      mounted = false;
      motionSub.remove();
      appSub.remove();
    };
  }, []);
  useEffect(() => {
    if (!active || reduced || !foreground) {
      pulse.setValue(0);
      return;
    }
    const animation = Animated.loop(
      Animated.timing(pulse, {
        toValue: 1,
        duration: motion.radar,
        easing: Easing.out(Easing.quad),
        useNativeDriver: true,
        isInteraction: false,
      }),
    );
    animation.start();
    return () => {
      animation.stop();
      pulse.setValue(0);
    };
  }, [active, reduced, foreground, pulse]);
  const size = compact ? 196 : 232;
  return (
    <View
      accessible={false}
      importantForAccessibility="no-hide-descendants"
      style={[styles.radar, { width: size, height: size }]}
    >
      {[1, 0.74, 0.48].map(scale => (
        <View
          key={scale}
          style={[
            styles.ring,
            { width: size * scale, height: size * scale, borderRadius: size },
          ]}
        />
      ))}
      <View style={[styles.axis, { width: size }]} />
      <View
        style={[styles.axis, { width: size, transform: [{ rotate: '90deg' }] }]}
      />
      {active && !reduced ? (
        <Animated.View
          style={[
            styles.pulse,
            {
              width: size * 0.5,
              height: size * 0.5,
              borderRadius: size,
              opacity: pulse.interpolate({
                inputRange: [0, 1],
                outputRange: [0.6, 0],
              }),
              transform: [
                {
                  scale: pulse.interpolate({
                    inputRange: [0, 1],
                    outputRange: [1, 2],
                  }),
                },
              ],
            },
          ]}
        />
      ) : null}
      <View style={styles.core}>
        <GhostMark size={64} dim />
      </View>
      <View style={[styles.tick, styles.top]} />
      <View style={[styles.tick, styles.bottom]} />
      <View style={[styles.tick, styles.left]} />
      <View style={[styles.tick, styles.right]} />
    </View>
  );
}
const styles = StyleSheet.create({
  radar: {
    alignItems: 'center',
    justifyContent: 'center',
    alignSelf: 'center',
  },
  ring: { position: 'absolute', borderWidth: 1, borderColor: colors.radarLine },
  axis: {
    position: 'absolute',
    height: 1,
    backgroundColor: colors.radarLine,
    opacity: 0.55,
  },
  pulse: {
    position: 'absolute',
    borderWidth: 2,
    borderColor: colors.accentText,
  },
  core: {
    width: 92,
    height: 92,
    alignItems: 'center',
    justifyContent: 'center',
    backgroundColor: colors.accentSoft,
    borderRadius: 46,
    borderWidth: 1,
    borderColor: colors.radarLine,
  },
  tick: {
    position: 'absolute',
    width: 5,
    height: 5,
    borderRadius: 3,
    backgroundColor: colors.accentText,
  },
  top: { top: 0 },
  bottom: { bottom: 0 },
  left: { left: 0 },
  right: { right: 0 },
});
