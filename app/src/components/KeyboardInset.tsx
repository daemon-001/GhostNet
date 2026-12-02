import React, { useEffect, useState } from 'react';
import {
  Keyboard,
  StyleSheet,
  View,
  type StyleProp,
  type ViewStyle,
} from 'react-native';
import { useSafeAreaInsets } from 'react-native-safe-area-context';

/**
 * Height of the on-screen keyboard, or 0 when it is hidden.
 *
 * With target SDK 35+ Android draws edge to edge and ignores `adjustResize`, so the keyboard
 * covers the bottom of the screen unless the app reserves that space itself.
 */
export function useKeyboardHeight(): number {
  const [height, setHeight] = useState(0);
  useEffect(() => {
    const show = Keyboard.addListener('keyboardDidShow', event =>
      setHeight(event.endCoordinates.height),
    );
    const hide = Keyboard.addListener('keyboardDidHide', () => setHeight(0));
    return () => {
      show.remove();
      hide.remove();
    };
  }, []);
  return height;
}

/**
 * Keeps its content above the keyboard. Place it inside a bottom-padded safe area: the safe area
 * already covers the navigation bar, so only the remainder of the keyboard is added here.
 */
export function KeyboardInset({
  children,
  style,
}: {
  children: React.ReactNode;
  style?: StyleProp<ViewStyle>;
}) {
  const keyboard = useKeyboardHeight();
  const insets = useSafeAreaInsets();
  return (
    <View
      style={[
        styles.fill,
        { paddingBottom: Math.max(0, keyboard - insets.bottom) },
        style,
      ]}
    >
      {children}
    </View>
  );
}

const styles = StyleSheet.create({ fill: { flex: 1 } });
