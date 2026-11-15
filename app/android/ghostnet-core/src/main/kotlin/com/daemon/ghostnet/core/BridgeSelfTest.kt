package com.daemon.ghostnet.core

/**
 * Logic behind the bridge self-test. It proves that a TypeScript call reaches Kotlin, that errors
 * come back with a stable code, and that Kotlin can emit an event to TypeScript. It does not
 * touch any radio and says nothing about connectivity.
 */
public object BridgeSelfTest {
    public const val MAX_NONCE_LENGTH: Int = 64
    public const val ERROR_INVALID_ARGUMENT: String = "INVALID_ARGUMENT"

    public fun run(nonce: String): Outcome =
        if (nonce.isEmpty() || nonce.length > MAX_NONCE_LENGTH) {
            Outcome.Rejected(ERROR_INVALID_ARGUMENT)
        } else {
            Outcome.Ok(nonce = nonce, coreVersion = GhostNetCore.CORE_VERSION)
        }

    public sealed interface Outcome {
        public data class Ok(val nonce: String, val coreVersion: String) : Outcome

        public data class Rejected(val code: String) : Outcome
    }
}
