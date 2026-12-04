import { nativeModule } from './ghostnet';

/**
 * Reports which screen is open so native code skips notifications for it while GhostNet is
 * visible: `messages`, `peer:<id>`, `broadcast` or empty. Failures are ignored on purpose;
 * the worst case is one extra notification.
 */
export function reportViewing(target: string): void {
  try {
    nativeModule().setViewing(target);
  } catch {
    /* Native module unavailable. */
  }
}
