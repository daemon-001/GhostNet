package com.daemon.ghostnet.core.log

/**
 * Redacting logger. It is impossible to pass free-form text, byte arrays, or keys: callers can only
 * log an event name plus typed fields whose values are stable codes, counts, or flags. Anything that
 * does not match the allowed character set is replaced by `<redacted>`.
 */
public class GhostLog(private val sink: LogSink) {

    public fun info(event: String, vararg fields: LogField): Unit = write(LogSink.INFO, event, fields)

    public fun warn(event: String, vararg fields: LogField): Unit = write(LogSink.WARN, event, fields)

    private fun write(priority: Int, event: String, fields: Array<out LogField>) {
        val builder = StringBuilder(sanitizeEvent(event))
        for (field in fields) {
            builder.append(' ').append(sanitizeKey(field.key)).append('=').append(field.render())
        }
        sink.write(priority, TAG, builder.toString())
    }

    public companion object {
        public const val TAG: String = "GhostNet"
        public const val REDACTED: String = "<redacted>"

        private val EVENT_PATTERN = Regex("^[a-z0-9_.]{1,64}$")
        private val KEY_PATTERN = Regex("^[a-zA-Z0-9_]{1,32}$")
        internal val CODE_PATTERN = Regex("^[A-Za-z0-9_.]{1,64}$")

        internal fun sanitizeEvent(event: String): String = if (EVENT_PATTERN.matches(event)) event else REDACTED

        internal fun sanitizeKey(key: String): String = if (KEY_PATTERN.matches(key)) key else REDACTED
    }
}

/** A typed log field. Only these kinds exist on purpose. */
public sealed interface LogField {
    public val key: String

    public fun render(): String

    /** A stable machine code such as an error code or state name. Never user or key data. */
    public class Code(override val key: String, private val value: String) : LogField {
        override fun render(): String = if (GhostLog.CODE_PATTERN.matches(value)) value else GhostLog.REDACTED
    }

    public class Count(override val key: String, private val value: Long) : LogField {
        override fun render(): String = value.toString()
    }

    public class Flag(override val key: String, private val value: Boolean) : LogField {
        override fun render(): String = value.toString()
    }
}

public fun interface LogSink {
    public fun write(priority: Int, tag: String, message: String)

    public companion object {
        // Same values as android.util.Log so the Android sink can pass them through.
        public const val INFO: Int = 4
        public const val WARN: Int = 5
    }
}
