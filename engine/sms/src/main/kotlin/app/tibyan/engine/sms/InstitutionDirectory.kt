package app.tibyan.engine.sms

/**
 * Open (non-exhaustive) knowledge base of Saudi financial institutions. Matching uses the sender ID
 * and the message body. Unknown senders that send financial messages become new, unverified
 * institutions instead of being rejected.
 */
object InstitutionDirectory {
    private data class Entry(val inst: Institution, val senderHints: List<String>, val bodyHints: List<String>)

    private fun e(id: String, ar: String, en: String, senders: List<String>, body: List<String>) =
        Entry(Institution(id, ar, en, known = true), senders.map { it.lowercase() }, body.map(TextNormalizer::fold))

    private val entries = listOf(
        e("alrajhi", "مصرف الراجحي", "Al Rajhi Bank", listOf("alrajhi", "rajhi"), listOf("الراجحي", "al rajhi")),
        e("snb", "البنك الأهلي السعودي", "Saudi National Bank", listOf("snb", "alahli", "ncb"), listOf("الاهلي", "snb")),
        e("riyad", "بنك الرياض", "Riyad Bank", listOf("riyad"), listOf("بنك الرياض", "riyad bank")),
        e("alinma", "مصرف الإنماء", "Alinma Bank", listOf("alinma", "inma"), listOf("الانماء", "alinma")),
        e("albilad", "بنك البلاد", "Bank Albilad", listOf("albilad", "bilad"), listOf("البلاد", "albilad")),
        e("anb", "البنك العربي الوطني", "Arab National Bank", listOf("anb", "arabnational"), listOf("العربي الوطني", "arab national")),
        e("sab", "البنك السعودي الأول", "Saudi Awwal Bank", listOf("sab", "sabb"), listOf("السعودي الاول", "saudi awwal")),
        e("bsf", "البنك السعودي الفرنسي", "Banque Saudi Fransi", listOf("bsf", "fransi"), listOf("الفرنسي", "fransi")),
        e("aljazira", "بنك الجزيرة", "Bank AlJazira", listOf("baj", "aljazira", "jazira"), listOf("الجزيره", "aljazira")),
        e("saib", "البنك السعودي للاستثمار", "Saudi Investment Bank", listOf("saib"), listOf("السعودي للاستثمار", "saib")),
        e("stcbank", "STC Bank", "STC Bank", listOf("stcbank", "stc bank", "stcpay", "stc pay"), listOf("stc bank", "stc pay")),
        e("urpay", "urpay", "urpay", listOf("urpay"), listOf("urpay")),
        e("d360", "بنك D360", "D360 Bank", listOf("d360"), listOf("d360")),
        e("gib", "بنك الخليج الدولي (ميم)", "Gulf International Bank", listOf("gib", "meem"), listOf("ميم", "gulf international")),
        e("enbd", "بنك الإمارات دبي الوطني", "Emirates NBD", listOf("enbd", "emiratesnbd"), listOf("emirates nbd")),
        e("barq", "برق", "Barq", listOf("barq"), listOf("برق")),
        e("tiqmo", "تقمو", "tiqmo", listOf("tiqmo"), listOf("tiqmo")),
        e("tamara", "تمارا", "Tamara", listOf("tamara"), listOf("تمارا", "tamara")),
        e("tabby", "تابي", "Tabby", listOf("tabby"), listOf("تابي", "tabby")),
    )

    private val phoneLike = Regex("^\\+?\\d{7,15}$")

    /** True when the sender looks like a personal phone number (banks use alphanumeric IDs). */
    fun isPhoneNumber(sender: String) = phoneLike.matches(sender.replace(" ", "").replace("-", ""))

    fun resolve(sender: String, foldedBody: String): Institution? {
        val s = sender.lowercase().replace("-", "").replace("_", "").replace(" ", "")
        entries.firstOrNull { en -> en.senderHints.any { s.contains(it.replace(" ", "")) } }?.let { return it.inst }
        // The sender ID alone decides. A bank name inside the text proves nothing: other companies mention
        // banks ("ادفع بنقاط مكافأة من الراجحي") and fraudsters can write any bank's name.
        return null
    }

    /** Creates an unverified institution for an unknown alphanumeric sender. */
    fun unknown(sender: String): Institution {
        val id = "auto:" + sender.lowercase().filter { it.isLetterOrDigit() }.ifEmpty { "unknown" }
        return Institution(id, sender, sender, known = false)
    }
}
