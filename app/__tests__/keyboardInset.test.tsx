import React from 'react';
import { Keyboard, Text } from 'react-native';
import ReactTestRenderer from 'react-test-renderer';
import { KeyboardInset } from '../src/components/KeyboardInset';

jest.mock('react-native-safe-area-context', () => ({
  useSafeAreaInsets: () => ({ top: 0, bottom: 48, left: 0, right: 0 }),
}));

type Handler = (event: { endCoordinates: { height: number } }) => void;

function paddingOf(renderer: ReactTestRenderer.ReactTestRenderer): number {
  const style = renderer.root.findByType(Text).parent?.props.style as (
    | { paddingBottom?: number }
    | false
    | null
    | undefined
  )[];
  return style.flat().find(item => item && 'paddingBottom' in item)
    ? (
        style.flat().find(item => item && 'paddingBottom' in item) as {
          paddingBottom: number;
        }
      ).paddingBottom
    : -1;
}

test('content is lifted by the keyboard height minus the safe-area inset and drops back on hide', async () => {
  const handlers: Record<string, Handler> = {};
  jest.spyOn(Keyboard, 'addListener').mockImplementation(((
    name: string,
    handler: Handler,
  ) => {
    handlers[name] = handler;
    return { remove: jest.fn() };
  }) as unknown as typeof Keyboard.addListener);
  let renderer!: ReactTestRenderer.ReactTestRenderer;
  await ReactTestRenderer.act(async () => {
    renderer = ReactTestRenderer.create(
      <KeyboardInset>
        <Text>input</Text>
      </KeyboardInset>,
    );
  });
  expect(paddingOf(renderer)).toBe(0);
  await ReactTestRenderer.act(async () => {
    handlers.keyboardDidShow({ endCoordinates: { height: 800 } });
  });
  expect(paddingOf(renderer)).toBe(752);
  await ReactTestRenderer.act(async () => {
    handlers.keyboardDidHide({ endCoordinates: { height: 0 } });
  });
  expect(paddingOf(renderer)).toBe(0);
});
