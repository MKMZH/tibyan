package app.tibyan.data

/**
 * Built-in classification of well-known national chains and online services as they appear (often truncated)
 * in bank SMS. Local shops are classified by the name rules in [Categories] and by what the user teaches. Matched by [Categories.merchantKey], so branch numbers and
 * spacing don't matter. User-learned rules always take precedence.
 */
object KnownMerchants {
    private val list: List<Pair<String, String>> = listOf(
        "GOOGLE*PA" to "digital_subscriptions",
        "Google Yo" to "digital_subscriptions",
        "Google On" to "digital_subscriptions",
        "Google Ch" to "digital_subscriptions",
        "Google Gl" to "digital_subscriptions",
        "GOOGLE  TEMPORARY HOLD" to "digital_subscriptions",
        "DOKAN APP" to "shopping",
        "dokan.sa" to "shopping",
        "OneCard" to "games",
        "Keemart" to "grocery",
        "LOVABLE" to "digital_subscriptions",
        "Aldawa alkubra" to "health",
        "aldawa alkubraa" to "health",
        "aldawa al" to "health",
        "Al-Dawaa" to "health",
        "TABBY" to "installments",
        "Tamara" to "installments",
        "EMKAN FIN" to "installments",
        "National P" to "health",
        "MCD_SA_" to "restaurants",
        "fatoora*K" to "shopping",
        "SAUDI AIR" to "travel",
        "IONOS Inc." to "digital_subscriptions",
        "NMC" to "health",
        "Naqi" to "grocery",
        "dominos" to "restaurants",
        "HUNGERSTA" to "restaurants",
        "PAYPAL *T" to "shopping",
        "ASWAQ" to "grocery",
        "PLAYSTATI" to "games",
        "salla.sa/go8plus" to "shopping",
        "Moyasar*s" to "shopping",
        "Gathern" to "travel",
        "EA *ELECTRONIC ARTS" to "games",
        "Paymob" to "shopping",
        "Sample Home Gallery" to "home",
    )

    val byKey: Map<String, String> by lazy { list.associate { (n, c) -> Categories.merchantKey(n) to c } }
}
