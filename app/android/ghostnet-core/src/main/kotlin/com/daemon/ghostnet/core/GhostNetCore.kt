package com.daemon.ghostnet.core

/**
 * Static facts about the engine build. Milestone 0 exposes only what is true today:
 * no transport, identity, or routing exists yet, so none is reported.
 */
public object GhostNetCore {
    /** Version of this engine library. Bump when the engine's public behaviour changes. */
    public const val CORE_VERSION: String = "0.1.0"

    /** Wire protocol version. No packets are produced yet; reserved for Milestone 3. */
    public const val PROTOCOL_VERSION: Int = 1

    public fun engineInfo(): EngineInfo =
        EngineInfo(coreVersion = CORE_VERSION, protocolVersion = PROTOCOL_VERSION)
}

public data class EngineInfo(
    val coreVersion: String,
    val protocolVersion: Int,
)
