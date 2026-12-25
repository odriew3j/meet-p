package io.github.odriew3j.meetp.domain.util

/**
 * Pure Kotlin room code validator and normalizer matching `meetp/protocol.py` (`normalize_room`).
 *
 * Strips whitespace, converts Persian and Arabic-Indic digits to Latin digits, uppercases,
 * and allows either an empty string (server generates a 6-character code) or 1..32 ASCII
 * alphanumeric characters.
 */
object RoomCodeValidator {
    const val MAX_ROOM_LENGTH = 32
    const val MAX_NAME_LENGTH = 32
    const val MAX_CHAT_LENGTH = 2000
    const val MAX_TOKEN_LENGTH = 64
    const val DEFAULT_CAPACITY = 8

    private val PERSIAN_DIGITS = "۰۱۲۳۴۵۶۷۸۹"
    private val ARABIC_INDIC_DIGITS = "٠١٢٣٤٥٦٧٨٩"
    private val VALID_ROOM_REGEX = Regex("^[A-Z0-9]{1,$MAX_ROOM_LENGTH}$")

    /**
     * Normalizes a user-entered room code.
     *
     * @return Normalized room code (empty string means request a new random room from the server),
     * or `null` if the input contains invalid characters or exceeds 32 characters.
     */
    fun normalizeOrNull(raw: String): String? {
        val sb = StringBuilder(raw.length)
        for (ch in raw) {
            when {
                ch.isWhitespace() -> continue
                PERSIAN_DIGITS.indexOf(ch) >= 0 -> sb.append(PERSIAN_DIGITS.indexOf(ch))
                ARABIC_INDIC_DIGITS.indexOf(ch) >= 0 -> sb.append(ARABIC_INDIC_DIGITS.indexOf(ch))
                else -> sb.append(ch.uppercaseChar())
            }
        }
        val clean = sb.toString()
        if (clean.isEmpty()) return ""
        return if (VALID_ROOM_REGEX.matches(clean)) clean else null
    }

    /** Validates a display name per `meetp/protocol.py` (`text_field(msg, "name", 32)`). */
    fun normalizeNameOrNull(raw: String): String? {
        val trimmed = raw.trim()
        return if (trimmed.isNotEmpty() && trimmed.length <= MAX_NAME_LENGTH) trimmed else null
    }

    /** Validates a server WebSocket URL. Release builds allow `wss://` only. */
    fun validateServerUrl(raw: String, allowCleartext: Boolean): ServerUrlValidation {
        val trimmed = raw.trim().trimEnd('/')
        if (trimmed.isEmpty()) return ServerUrlValidation.Invalid
        val lower = trimmed.lowercase()
        val isWss = lower.startsWith("wss://")
        val isWs = lower.startsWith("ws://")
        if (!isWss && !isWs) return ServerUrlValidation.Invalid
        val authority = trimmed.substringAfter("://").substringBefore('/')
        if (authority.isBlank() || authority.contains(' ')) return ServerUrlValidation.Invalid
        if (isWs && !allowCleartext) return ServerUrlValidation.CleartextBlocked
        return ServerUrlValidation.Valid(trimmed)
    }
}

sealed interface ServerUrlValidation {
    data class Valid(val normalizedUrl: String) : ServerUrlValidation
    data object CleartextBlocked : ServerUrlValidation
    data object Invalid : ServerUrlValidation
}
