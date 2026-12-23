package com.bloop.core.system

/**
 * High-precision, zero-dependency OTP detector.
 * Avoids false positives on currency amounts, phone numbers, dates, and calendar years.
 */
object OtpDetector {
    private val OTP_KEYWORD = Regex(
        """\b(otp|one[\s-]?time|code|passcode|verification|verify|pin|2fa|security\s+code|login\s+code|auth\s+code|cvv\s*no)\b""",
        RegexOption.IGNORE_CASE
    )
    private val CURRENCY_BEFORE = Regex("""(rs\.?|inr|usd|eur|\$|₹|€|£)\s*\d+$""", RegexOption.IGNORE_CASE)
    private val CANDIDATE = Regex("""(?<![\d+/@-])(\d{4,8})(?![\d/-])""")
    private val DUMMY_REPEATS = setOf("0000", "1111", "1234", "000000", "111111", "123456")

    fun extract(title: String, body: String): String? {
        val combined = "$title $body".trim()
        if (combined.length < 4 || !OTP_KEYWORD.containsMatchIn(combined)) return null

        val matches = CANDIDATE.findAll(combined).toList()
        if (matches.isEmpty()) return null

        val keywordIndex = OTP_KEYWORD.find(combined)?.range?.first ?: 0
        var bestCode: String? = null
        var bestDistance = Int.MAX_VALUE

        for (m in matches) {
            val code = m.groupValues[1]
            if (code in DUMMY_REPEATS) continue
            // Reject currency prefix immediately before the digits
            val prefixStart = (m.range.first - 8).coerceAtLeast(0)
            val prefix = combined.substring(prefixStart, m.range.last + 1)
            if (CURRENCY_BEFORE.containsMatchIn(prefix)) continue
            // Reject likely year when far from OTP keyword
            val asInt = code.toIntOrNull()
            val dist = kotlin.math.abs(m.range.first - keywordIndex)
            if (code.length == 4 && asInt != null && asInt in 1995..2035 && dist > 24) continue
            if (dist < bestDistance) {
                bestDistance = dist
                bestCode = code
            }
        }
        return bestCode
    }
}
