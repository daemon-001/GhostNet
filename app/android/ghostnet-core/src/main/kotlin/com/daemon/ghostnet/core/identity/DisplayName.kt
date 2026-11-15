package com.daemon.ghostnet.core.identity

/** Validates user-chosen display names (requirement IDN-8). Names are not secret and not authenticated. */
public object DisplayName {
    public const val MAX_CODE_POINTS: Int = 32

    /** Returns the trimmed name if valid, otherwise null. */
    public fun normalize(raw: String): String? {
        val trimmed = raw.trim()
        val codePoints = trimmed.codePointCount(0, trimmed.length)
        if (codePoints < 1 || codePoints > MAX_CODE_POINTS) return null
        var index = 0
        while (index < trimmed.length) {
            val cp = trimmed.codePointAt(index)
            if (isForbidden(cp)) return null
            index += Character.charCount(cp)
        }
        return trimmed
    }

    private fun isForbidden(codePoint: Int): Boolean {
        val type = Character.getType(codePoint)
        return type == Character.CONTROL.toInt() ||
            type == Character.FORMAT.toInt() ||
            type == Character.LINE_SEPARATOR.toInt() ||
            type == Character.PARAGRAPH_SEPARATOR.toInt() ||
            type == Character.SURROGATE.toInt() ||
            type == Character.UNASSIGNED.toInt() ||
            type == Character.PRIVATE_USE.toInt()
    }
}
