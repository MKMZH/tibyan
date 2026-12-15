package app.tibyan.engine.sms

/**
 * Normalisation helpers. [normalize] keeps character positions stable apart from removed
 * direction marks, so extracted values keep their original spelling. [fold] is for keyword matching only.
 */
object TextNormalizer {
    private val directionMarks = Regex("[\\u200e\\u200f\\u061c\\u202a-\\u202e\\u2066-\\u2069\\ufeff]")

    /** Converts Arabic-Indic / Persian digits and separators to ASCII, strips direction marks. */
    fun normalize(input: String): String {
        val noMarks = directionMarks.replace(input, "")
        val sb = StringBuilder(noMarks.length)
        for (c in noMarks) {
            sb.append(
                when (c) {
                    in '٠'..'٩' -> '0' + (c - '٠')
                    in '۰'..'۹' -> '0' + (c - '۰')
                    '٫' -> '.'   // Arabic decimal separator
                    '٬' -> ','   // Arabic thousands separator
                    '：' -> ':'
                    ' ' -> ' '
                    else -> c
                }
            )
        }
        return sb.toString().replace("\r\n", "\n").replace('\r', '\n')
    }

    /**
     * Folding for keyword matching: lowercase, unify alef/yaa/taa-marbuta forms, diacritics become a
     * tatweel placeholder. The result has **the same length** as [normalize]'s output, so positions
     * found in the folded text are valid in the normalized text.
     */
    fun fold(input: String): String {
        val n = normalize(input)
        val sb = StringBuilder(n.length)
        for (c in n) {
            sb.append(
                when (c) {
                    'أ', 'إ', 'آ', 'ٱ' -> 'ا'
                    'ى' -> 'ي'
                    'ة' -> 'ه'
                    in 'ً'..'ٟ', 'ٰ', 'ـ' -> 'ـ' // diacritic/tatweel placeholder
                    else -> c.lowercaseChar()
                }
            )
        }
        return sb.toString()
    }

    fun containsAny(folded: String, keywords: List<String>): Boolean = keywords.any { folded.contains(it) }
}
