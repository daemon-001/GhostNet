export const connectionModes = [
  {
    id: 'LOCAL_WIFI',
    label: 'Local Wi-Fi',
    description: 'Same Wi-Fi network, no internet needed.',
  },
  {
    id: 'HOTSPOT',
    label: 'Hotspot',
    description: 'A local network hosted by a phone.',
  },
  {
    id: 'WIFI_DIRECT',
    label: 'Wi-Fi Direct',
    description: 'A direct Wi-Fi link between phones.',
  },
  {
    id: 'WIFI_AWARE',
    label: 'Wi-Fi Aware',
    description: 'Direct discovery on supported phones.',
  },
  {
    id: 'BLUETOOTH_CLASSIC',
    label: 'Bluetooth Classic',
    description: 'Bluetooth with Android device pairing.',
  },
  {
    id: 'BLE',
    label: 'Bluetooth LE',
    description: 'A nearby Bluetooth connection.',
  },
] as const;
export type ConnectionMode = 'AUTO' | (typeof connectionModes)[number]['id'];
export function isConnectionMode(value: unknown): value is ConnectionMode {
  return value === 'AUTO' || connectionModes.some(mode => mode.id === value);
}
export function modeLabel(mode: string): string {
  return mode === 'AUTO'
    ? 'Auto'
    : connectionModes.find(item => item.id === mode)?.label ?? 'Waiting';
}
