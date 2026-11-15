import NativeGhostNet from './NativeGhostNet';
import type { BridgeEvent, EngineInfo, SelfTestResult } from './NativeGhostNet';

export type { BridgeEvent, EngineInfo, SelfTestResult };

/** Error with a stable machine code. Message text is for developers, never shown as truth. */
export class GhostNetError extends Error {
  readonly code: string;

  constructor(code: string, message: string) {
    super(message);
    this.name = 'GhostNetError';
    this.code = code;
  }
}

export const NATIVE_MODULE_UNAVAILABLE = 'NATIVE_MODULE_UNAVAILABLE';

export function nativeModule() {
  if (!NativeGhostNet) {
    throw new GhostNetError(
      NATIVE_MODULE_UNAVAILABLE,
      'The GhostNet native module is not available on this build.',
    );
  }
  return NativeGhostNet;
}

function toGhostNetError(error: unknown): GhostNetError {
  if (error instanceof GhostNetError) {
    return error;
  }
  const code =
    typeof error === 'object' &&
    error !== null &&
    'code' in error &&
    typeof (error as { code: unknown }).code === 'string'
      ? (error as { code: string }).code
      : 'UNKNOWN';
  const message = error instanceof Error ? error.message : 'Native call failed';
  return new GhostNetError(code, message);
}

/** Runs a native call and normalizes every failure to GhostNetError. */
export async function callNative<T>(call: () => Promise<T>): Promise<T> {
  try {
    return await call();
  } catch (error) {
    throw toGhostNetError(error);
  }
}

export function getEngineInfo(): Promise<EngineInfo> {
  return callNative(() => nativeModule().getEngineInfo());
}

/** Calls Kotlin, which validates the nonce, emits a BridgeEvent, and resolves. */
export function runBridgeSelfTest(nonce: string): Promise<SelfTestResult> {
  return callNative(() => nativeModule().bridgeSelfTest(nonce));
}

/** Subscribes to native events. Returns an unsubscribe function. */
export function subscribeToBridgeEvents(
  listener: (event: BridgeEvent) => void,
): () => void {
  const subscription = nativeModule().onBridgeEvent(listener);
  return () => subscription.remove();
}
