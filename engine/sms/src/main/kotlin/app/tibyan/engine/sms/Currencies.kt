package app.tibyan.engine.sms

import java.math.BigDecimal
import java.math.RoundingMode

object Currencies {
    /** ISO code -> minor-unit exponent. Unknown codes default to 2. */
    private val exponents = mapOf("KWD" to 3, "BHD" to 3, "OMR" to 3, "JOD" to 3, "JPY" to 0)

    fun exponent(code: String) = exponents[code] ?: 2

    /** Aliases (folded) -> ISO code. Longest aliases are matched first. */
    val aliases: List<Pair<String, String>> = listOf(
        "ريال سعودي" to "SAR", "ر.س" to "SAR", "ر.س." to "SAR", "رس" to "SAR", "ريال" to "SAR",
        "sar" to "SAR", "sr" to "SAR",
        "دولار امريكي" to "USD", "دولار" to "USD", "usd" to "USD", "us$" to "USD", "$" to "USD",
        "يورو" to "EUR", "eur" to "EUR", "€" to "EUR",
        "جنيه استرليني" to "GBP", "gbp" to "GBP", "£" to "GBP",
        "درهم اماراتي" to "AED", "درهم" to "AED", "aed" to "AED",
        "دينار كويتي" to "KWD", "kwd" to "KWD",
        "دينار بحريني" to "BHD", "bhd" to "BHD",
        "ريال عماني" to "OMR", "omr" to "OMR",
        "ريال قطري" to "QAR", "qar" to "QAR",
        "جنيه مصري" to "EGP", "جنيه" to "EGP", "egp" to "EGP",
        "دينار اردني" to "JOD", "jod" to "JOD",
        "ين" to "JPY", "jpy" to "JPY",
        "try" to "TRY", "ليره تركيه" to "TRY",
        "inr" to "INR", "روبيه" to "INR",
    ).sortedByDescending { it.first.length }

    /**
     * Approximate SAR per unit, used only when the bank states no SAR amount. Results are marked
     * "estimated". USD is the official 3.75 peg; others are rounded reference rates (late 2025/2026).
     */
    val approxSarRate: Map<String, String> = mapOf(
        "USD" to "3.75", "EUR" to "4.35", "GBP" to "5.00", "AED" to "1.021", "QAR" to "1.03", "KWD" to "12.25",
        "BHD" to "9.95", "OMR" to "9.74", "JOD" to "5.29", "EGP" to "0.077", "TRY" to "0.09", "INR" to "0.043", "JPY" to "0.025",
    )

    /** Parses "1,234.50" into minor units using BigDecimal (never floating point). */
    fun toMinor(number: String, currency: String): Long? {
        val clean = number.replace(",", "").trim()
        if (clean.isEmpty()) return null
        return try {
            BigDecimal(clean).setScale(exponent(currency), RoundingMode.HALF_UP).unscaledValue().longValueExact()
        } catch (e: Exception) {
            null
        }
    }

    fun format(minor: Long, currency: String): String =
        BigDecimal.valueOf(minor, exponent(currency)).toPlainString()
}
