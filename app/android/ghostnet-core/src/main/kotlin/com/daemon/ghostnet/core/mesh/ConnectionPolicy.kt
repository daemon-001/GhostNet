package com.daemon.ghostnet.core.mesh

/** Stable wire/storage identifiers. Radio availability alone is never a live peer path. */
public enum class ConnectionMode(public val label: String, public val priority: Int) {
    AUTO("Auto", -1),
    LOCAL_WIFI("Local Wi-Fi", 0),
    HOTSPOT("Hotspot", 1),
    WIFI_DIRECT("Wi-Fi Direct", 2),
    WIFI_AWARE("Wi-Fi Aware", 3),
    INTERNET("Internet", 4),
    BLUETOOTH_CLASSIC("Bluetooth Classic", 5),
    BLE("Bluetooth LE", 6);

    public companion object {
        /** INTERNET is decoded only for legacy history/policy migration; it is not an active mode. */
        public val localModes: List<ConnectionMode> = entries.filter { it != AUTO && it != INTERNET }
        public fun parse(value: String): ConnectionMode = entries.firstOrNull { it.name == value }
            ?: throw MeshFailure("INVALID_CONNECTION_MODE")
        public fun fromLabel(label: String): ConnectionMode = entries.firstOrNull { it.label == label } ?: BLE
    }
}

public object ConnectionPolicy {
    public fun select(online: Set<ConnectionMode>, local: ConnectionMode, remote: ConnectionMode): ConnectionMode? =
        online.asSequence().filter { it in ConnectionMode.localModes }
            .filter { local == ConnectionMode.AUTO || local == it }
            .filter { remote == ConnectionMode.AUTO || remote == it }
            .minByOrNull { it.priority }

    public fun conflict(local: ConnectionMode, remote: ConnectionMode): Boolean =
        local != ConnectionMode.AUTO && remote != ConnectionMode.AUTO && local != remote
}

public data class PeerConnectionView(
    public val mode: String,
    public val label: String,
    public val online: Boolean,
    public val possible: Boolean = false,
)
