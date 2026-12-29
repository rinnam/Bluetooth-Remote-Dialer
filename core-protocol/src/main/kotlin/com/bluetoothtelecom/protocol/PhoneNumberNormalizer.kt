package com.bluetoothtelecom.protocol

/**
 * Normalizes and validates phone numbers across dialing and call-log matching.
 * Preserves `+`, `*`, and `#` for international numbers and USSD/extension codes.
 */
object PhoneNumberNormalizer {

    private val ALLOWED_DIAL_CHARS = setOf('+', '*', '#')

    /**
     * Strips formatting characters (spaces, hyphens, parentheses, dots) and optional `tel:` scheme
     * while preserving digits and `+`, `*`, `#`.
     */
    fun sanitizeForDial(raw: String): String {
        val withoutScheme = raw.trim().let { trimmed ->
            if (trimmed.startsWith("tel:", ignoreCase = true)) {
                trimmed.substring(4)
            } else {
                trimmed
            }
        }
        return buildString(withoutScheme.length) {
            for (ch in withoutScheme) {
                if (ch.isDigit() || ch in ALLOWED_DIAL_CHARS) {
                    append(ch)
                }
            }
        }
    }

    /**
     * Normalizes a phone number specifically for Zalo (`https://zalo.me/<phone>`),
     * keeping only digits and `+`.
     */
    fun sanitizeForZalo(raw: String): String {
        val withoutScheme = raw.trim().let { trimmed ->
            if (trimmed.startsWith("tel:", ignoreCase = true)) {
                trimmed.substring(4)
            } else {
                trimmed
            }
        }
        return withoutScheme.replace(Regex("[^0-9+]"), "")
    }

    /**
     * Normalizes a phone number for comparison (e.g. matching remote-initiated calls against
     * system CallLog entries). Converts leading `+84` or `0084` to `0`.
     */
    fun normalizeForComparison(raw: String): String {
        val sanitized = sanitizeForDial(raw)
        return when {
            sanitized.startsWith("+84") && sanitized.length > 3 -> "0" + sanitized.substring(3)
            sanitized.startsWith("0084") && sanitized.length > 4 -> "0" + sanitized.substring(4)
            else -> sanitized
        }
    }

    /**
     * Checks whether two phone numbers refer to the same destination after country-code
     * normalization (`+84` / `0084` / `84` <-> `0`).
     */
    fun areSameNumber(first: String, second: String): Boolean {
        val normA = normalizeForComparison(first)
        val normB = normalizeForComparison(second)
        if (normA.isEmpty() || normB.isEmpty()) return false
        if (normA == normB) return true

        // Handle carrier logs that occasionally drop '+' on 84xxxxxxxxx numbers.
        val canonicalA = stripLeading84IfLocalMatch(normA)
        val canonicalB = stripLeading84IfLocalMatch(normB)
        return canonicalA == canonicalB
    }

    private fun stripLeading84IfLocalMatch(number: String): String {
        return if (number.startsWith("84") && number.length in 11..12 && number.all { it.isDigit() }) {
            "0" + number.substring(2)
        } else {
            number
        }
    }
}
