package com.daemon.ghostnet.core

/**
 * Static facts about the native identity, transport, and messaging engine.
 */
public object GhostNetCore {
    /** Version of this engine library. Bump when the engine's public behaviour changes. */
    public const val CORE_VERSION: String = "0.5.0"

    /** Signed wire envelope version. Public identity encoding remains independently versioned. */
    public const val PROTOCOL_VERSION: Int = 2

    public fun engineInfo(): EngineInfo =
        EngineInfo(coreVersion = CORE_VERSION, protocolVersion = PROTOCOL_VERSION)
}

public data class EngineInfo(
    val coreVersion: String,
    val protocolVersion: Int,
)
