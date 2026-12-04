import { Linking } from 'react-native';

/** Opens Android's Wi-Fi list. Apps cannot switch Wi-Fi or join a network by themselves. */
export async function openWifiSettings(): Promise<void> {
  try {
    await Linking.sendIntent('android.settings.WIFI_SETTINGS');
  } catch {
    await Linking.openSettings().catch(() => undefined);
  }
}

export async function openAppSettings(): Promise<void> {
  await Linking.openSettings().catch(() => undefined);
}
