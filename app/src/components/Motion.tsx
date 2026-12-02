import React, { useEffect, useRef, useState } from 'react';
import {
  AccessibilityInfo,
  Animated,
  Easing,
  Pressable,
  type PressableProps,
  type StyleProp,
  type ViewStyle,
} from 'react-native';
import { motion } from '../theme/tokens';

/**
 * Shared motion primitives. All of them use the native driver and become
 * static when the user enables "Remove animations" in system settings.
 */
let reducedMotion = false;
let reducedMotionRead = false;
const listeners = new Set<(value: boolean) => void>();

function setReducedMotion(value: boolean) {
  reducedMotion = value;
  listeners.forEach(listener => listener(value));
}

function readReducedMotion() {
  if (reducedMotionRead) return;
  reducedMotionRead = true;
  AccessibilityInfo.isReduceMotionEnabled()
    .then(setReducedMotion)
    .catch(() => setReducedMotion(false));
  AccessibilityInfo.addEventListener('reduceMotionChanged', setReducedMotion);
}

export function useReducedMotion(): boolean {
  readReducedMotion();
  const [value, setValue] = useState(reducedMotion);
  useEffect(() => {
    listeners.add(setValue);
    setValue(reducedMotion);
    return () => {
      listeners.delete(setValue);
    };
  }, []);
  return value;
}

/** Fades and lifts its children into place once, when first mounted. */
export function FadeIn({
  children,
  delay = 0,
  distance = 12,
  style,
}: {
  children: React.ReactNode;
  delay?: number;
  distance?: number;
  style?: StyleProp<ViewStyle>;
}) {
  const reduced = useReducedMotion();
  const progress = useRef(new Animated.Value(reduced ? 1 : 0)).current;
  useEffect(() => {
    if (reduced) {
      progress.setValue(1);
      return;
    }
    const animation = Animated.timing(progress, {
      toValue: 1,
      duration: motion.enter,
      delay,
      easing: Easing.out(Easing.cubic),
      useNativeDriver: true,
      isInteraction: false,
    });
    animation.start();
    return () => animation.stop();
  }, [reduced, delay, progress]);
  return (
    <Animated.View
      style={[
        style,
        {
          opacity: progress,
          transform: [
            {
              translateY: progress.interpolate({
                inputRange: [0, 1],
                outputRange: [distance, 0],
              }),
            },
          ],
        },
      ]}
    >
      {children}
    </Animated.View>
  );
}

/** Stagger delay for list rows, capped so long lists do not feel slow. */
export function stagger(index: number): number {
  return Math.min(index, 8) * motion.stagger;
}

/** Pressable that shrinks slightly while held. */
export function PressableScale({
  containerStyle,
  scaleTo = 0.97,
  onPressIn,
  onPressOut,
  ...props
}: PressableProps & {
  containerStyle?: StyleProp<ViewStyle>;
  scaleTo?: number;
}) {
  const reduced = useReducedMotion();
  const scale = useRef(new Animated.Value(1)).current;
  const animateTo = (value: number) => {
    if (reduced) return;
    Animated.spring(scale, {
      toValue: value,
      speed: 40,
      bounciness: 4,
      useNativeDriver: true,
      isInteraction: false,
    }).start();
  };
  return (
    <Animated.View style={[containerStyle, { transform: [{ scale }] }]}>
      <Pressable
        {...props}
        onPressIn={event => {
          animateTo(scaleTo);
          onPressIn?.(event);
        }}
        onPressOut={event => {
          animateTo(1);
          onPressOut?.(event);
        }}
      />
    </Animated.View>
  );
}
