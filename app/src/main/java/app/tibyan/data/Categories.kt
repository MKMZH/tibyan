package app.tibyan.data

import app.tibyan.data.db.CategoryEntity
import app.tibyan.engine.sms.TxType

object Categories {
    val defaults: List<CategoryEntity> = listOf(
        c("restaurants", "المطاعم", "Restaurants", 0xFFE07A5F, "restaurant"),
        c("cafes", "المقاهي", "Cafés", 0xFF9C6644, "coffee"),
        c("grocery", "البقالة والتموينات", "Groceries", 0xFF4F9D69, "cart"),
        c("shopping", "التسوق", "Shopping", 0xFF7B61FF, "bag"),
        c("clothing", "الملابس", "Clothing", 0xFFB5838D, "checkroom"),
        c("health", "الصحة", "Health", 0xFFE63946, "health"),
        c("education", "التعليم", "Education", 0xFF457B9D, "school"),
        c("home", "المنزل", "Home", 0xFF8D99AE, "home"),
        c("electricity", "الكهرباء", "Electricity", 0xFFF4A261, "bolt"),
        c("water", "المياه", "Water", 0xFF48CAE4, "water"),
        c("internet", "الإنترنت", "Internet", 0xFF3A86FF, "wifi"),
        c("telecom", "الاتصالات", "Telecom", 0xFF5E60CE, "phone"),
        c("fuel", "الوقود", "Fuel", 0xFFF77F00, "fuel"),
        c("car_maintenance", "صيانة السيارة", "Car maintenance", 0xFF6C757D, "car"),
        c("insurance", "التأمين", "Insurance", 0xFF2A9D8F, "shield"),
        c("transport", "النقل", "Transport", 0xFF264653, "taxi"),
        c("travel", "السفر", "Travel", 0xFF0096C7, "flight"),
        c("entertainment", "الترفيه", "Entertainment", 0xFFFF006E, "celebration"),
        c("games", "الألعاب", "Games", 0xFF8338EC, "games"),
        c("digital_subscriptions", "الاشتراكات الرقمية", "Digital subscriptions", 0xFFC9184A, "subscriptions"),
        c("gifts", "الهدايا", "Gifts", 0xFFFFB703, "gift"),
        c("donations", "التبرعات", "Donations", 0xFF2D6A4F, "volunteer"),
        c("obligations", "الالتزامات", "Obligations", 0xFF495057, "receipt"),
        c("government", "الرسوم الحكومية", "Government fees", 0xFF1D3557, "account_balance"),
        c("bank_fees", "الرسوم البنكية", "Bank fees", 0xFF6D6875, "fee"),
        c("installments", "الأقساط", "Installments", 0xFF9D0208, "calendar"),
        c("rent", "إيجار البيت", "Home rent", 0xFF6A4C93, "house"),
        c("credit_card", "سداد بطاقة ائتمانية", "Credit card payment", 0xFF3D405B, "credit_card"),
        c("transfers", "حوالات لأشخاص", "Transfers to people", 0xFF00897B, "swap"),
        c("cash", "مصروفات نقدية", "Cash spending", 0xFF588157, "cash"),
        c("personal_care", "العناية الشخصية", "Personal care", 0xFFD4A5A5, "spa"),
        c("other", "مصروفات أخرى", "Other", 0xFFADB5BD, "more"),
        c("income", "دخل", "Income", 0xFF0B5D4B, "income"),
    ).mapIndexed { i, e -> e.copy(sortOrder = i) }

    private fun c(id: String, ar: String, en: String, color: Long, icon: String) = CategoryEntity(id, ar, en, color, icon)

    /** Built-in merchant hints (folded to lowercase). The user's learned rules always take precedence. */
    private val hints: List<Pair<List<String>, String>> = listOf(
        listOf("starbucks", "coffee", "cafe", "café", "كوفي", "قهوة", "مقهى", "dunkin", "tim hortons", "barn", "كافيه", "half million", "dr.cafe", "dr cafe") to "cafes",
        listOf("mcdonald", "kfc", "albaik", "البيك", "herfy", "هرفي", "burger", "pizza", "مطعم", "restaurant", "shawarma", "شاورما", "kudu", "كودو", "hungerstation", "هنقرستيشن", "jahez", "جاهز", "mrsool", "مرسول", "talabat", "keeta", "كيتا") to "restaurants",
        listOf("panda", "بنده", "danube", "الدانوب", "othaim", "العثيم", "carrefour", "كارفور", "tamimi", "التميمي", "lulu", "لولو", "nesto", "farm", "المزرعة", "baqala", "بقالة", "تموينات", "supermarket", "hypermarket", "ninja", "nana", "نعناع") to "grocery",
        listOf("aldrees", "الدريس", "sasco", "ساسكو", "petromin", "بترومين", "naft", "نفط", "محطة", "fuel", "gas station", "maha") to "fuel",
        listOf("stc", "mobily", "موبايلي", "zain", "زين", "salam", "virgin mobile", "lebara", "ليبارا", "redbull mobile") to "telecom",
        listOf("كهرباء", "electricity", "sec ", "saudi electricity") to "electricity",
        listOf("مياه", "nwc", "national water") to "water",
        listOf("netflix", "shahid", "شاهد", "youtube", "spotify", "anghami", "أنغامي", "osn", "disney", "apple.com/bill", "icloud", "google one", "chatgpt", "openai", "claude", "anthropic", "midjourney", "starzplay", "lovable", "cursor", "github", "notion", "canva", "adobe", "microsoft", "google *", "apple.com") to "digital_subscriptions",
        listOf("steam", "playstation", "psn", "xbox", "nintendo", "epic games", "riot", "pubg", "midasbuy", "electronic arts", "ea *", "roblox", "supercell") to "games",
        listOf("amazon", "noon", "نون", "namshi", "نمشي", "shein", "شي إن", "jarir", "جرير", "extra", "اكسترا", "ikea", "ايكيا", "temu", "aliexpress", "trendyol", "dokan", "salla", "سلة", "zid", "زد") to "shopping",
        listOf("h&m", "zara", "max fashion", "centrepoint", "adidas", "nike", "redtag", "ريد تاغ") to "clothing",
        listOf("uber", "careem", "كريم", "jeeny", "جيني", "bolt", "taxi", "تاكسي", "metro", "sapt", "saptco") to "transport",
        listOf("saudia", "السعودية للطيران", "flynas", "طيران ناس", "flyadeal", "طيران أديل", "booking", "agoda", "airbnb", "hotel", "فندق", "hilton", "marriott", "almosafer", "المسافر", "expedia") to "travel",
        listOf("nahdi", "النهدي", "aldawaa", "الدواء", "pharmacy", "صيدلية", "hospital", "مستشفى", "clinic", "عيادة", "مجمع طبي", "lab", "مختبر", "dental") to "health",
        listOf("absher", "أبشر", "ابشر", "muqeem", "مقيم", "moi", "الجوازات", "المرور", "رسوم حكومية", "efaa", "إيفاء", "baladi", "بلدي", "najiz", "ناجز") to "government",
        listOf("tawuniya", "التعاونية", "bupa", "بوبا", "medgulf", "ميدغلف", "تأمين", "insurance", "tameeni", "تأميني") to "insurance",
        listOf("ejar", "إيجار", "ايجار", "rent ", "house rent") to "rent",
        listOf("ehsan", "إحسان", "احسان", "تبرع", "donation", "جمعية", "charity") to "donations",
        listOf("vox", "muvi", "cinema", "سينما", "boulevard", "بوليفارد", "riyadh season", "موسم", "webook") to "entertainment",
        listOf("udemy", "coursera", "مدرسة", "school", "university", "جامعة", "academy", "أكاديمية") to "education",
        listOf("ace", "saco", "ساكو", "home centre", "homebox", "abyat", "أبيات") to "home",
        listOf("tire", "إطارات", "car wash", "مغسلة", "ورشة", "auto", "toyota", "تويوتا", "hyundai", "petromin express", "زيت") to "car_maintenance",
    )

    /** Name fragments (lowercase / Arabic) → category. Order matters: first match wins. */
    private val nameRules: List<Pair<List<String>, String>> = listOf(
        listOf("stationery", "statio", "qartas", "قرطاس", "library", "maktaba", "مكتبة", "books", "كتب", "school", "academy", "مدارس") to "education",
        listOf("restaurant", "restaurat", "restauran", "مطعم", "shawarma", "shawerma", "shawer", "شاورما", "grill", "broast", "بروست", "burger", "pizza",
            "food", "kitchen", "مطبخ", "mandi", "مندي", "kabsa", "كبسة", "foul", "فول", "tamiya", "tamiah", "طعمية", "falafel", "chicken", "دجاج", "fish", "سمك",
            "sweets", "حلويات", "taste", "مذاق", "shawayat", "shawaya", "مشويات", "fatayer", "فطاير", "breakfast", "ترويقة", "tarwiqa", "aftar", "فطور") to "restaurants",
        listOf("cafe", "café", "coffee", "cofe", "cofay", "kofi", "كوفي", "قهوة", "قهوه", "مقهى", "maqha", "cup", "brew", "roast", "shai", "شاي", "tea ",
            "juice", "jui", "عصير", "donut", "دونات", "gram", "clock", "oclock", "o'clock") to "cafes",
        listOf("pharma", "dawaa", "dawa", "صيدلية", "صيدليه", "medic", "clinic", "عيادة", "hospital", "مستشفى", "dental", "اسنان", "أسنان", "optic", "نظارات", "مختبر") to "health",
        listOf("salon", "صالون", "barber", "halaq", "حلاق", "spa", "nails", "beauty center", "مشغل") to "personal_care",
        listOf("tailor", "khayat", "kayat", "خياط", "abaya", "عباي", "fashion", "shoes", "أحذية", "احذية", "clothes", "ملابس", "gents", "ladies") to "clothing",
        listOf("petrol", "petro", "fuel", "محطة", "محطه", "waqood", "وقود", "naft", "station", "altareeq", "الطريق") to "fuel",
        listOf("car ", "car-", "auto", "tire", "tyre", "إطارات", "اطارات", "workshop", "warsha", "ورشة", "mgassel", "مغسلة", "lube", "garage", "قطع غيار") to "car_maintenance",
        listOf("flower", "ورد", "زهور", "gift", "هدايا") to "gifts",
        listOf("market", "marke", "mart", "supermar", "hyper", "tamwin", "tamwen", "tmwn", "baqala", "بقالة", "بقاله", "تموينات", "سوبر", "ماركت", "aswaq", "اسواق", "أسواق",
            "wholesale", "jumla", "jmlh", "جملة", "farm", "mazra", "مزرعة", "khudar", "خضار", "fruit", "dates", "تمور", "bakery", "مخبز", "sanabel", "basket", "سلة",
            "tawfeer", "توفير", "takhfid", "tkfyd", "تخفيض", "honey", "عسل", "asal", "khalia") to "grocery",
        listOf("furniture", "أثاث", "اثاث", "sanita", "build", "بناء", "hardware", "decor", "ديكور", "curtain", "carpet", "سجاد", "appliance", "gallery", "home", "بيت", "byt", "aqar", "عقار") to "home",
        listOf("telecom", "mobile", "recharge", "شحن رصيد") to "telecom",
        listOf("taxi", "parking", "مواقف", "drbk", "درب") to "transport",
        listOf("hotel", "فندق", "airline", "airways", "chalet", "شاليه", "gathern", "resort", "منتجع") to "travel",
        listOf("google", "apple.com", "itunes", "app store", "subscription", "ionos", "hosting") to "digital_subscriptions",
    )

    fun guess(merchant: String?, type: TxType): String? {
        when (type) {
            TxType.SALARY, TxType.DEPOSIT, TxType.TRANSFER_IN, TxType.CASH_DEPOSIT -> return "income"
            TxType.FEE -> return "bank_fees"
            TxType.INSTALLMENT -> return "installments"
            TxType.TRANSFER_OUT -> return "transfers"
            TxType.CASH_WITHDRAWAL -> return "cash"
            TxType.INTERNAL_TRANSFER, TxType.CREDIT_CARD_PAYMENT, TxType.BALANCE_ONLY -> return null
            else -> {}
        }
        if (merchant.isNullOrBlank()) return if (type == TxType.BILL_PAYMENT) "obligations" else "shopping"
        val m = merchant.lowercase()
        KnownMerchants.byKey[merchantKey(merchant)]?.let { return it }
        for ((keys, cat) in hints) if (keys.any { m.contains(it) }) return cat
        for ((keys, cat) in nameRules) if (keys.any { m.contains(it) }) return cat
        // A card purchase is never a transfer to a person, even when the shop is registered under its owner's
        // name (e.g. «SAMEER NASER» through mada): such names fall through to general shopping.
        return when (type) {
            TxType.BILL_PAYMENT -> "obligations"
            TxType.SUBSCRIPTION -> "digital_subscriptions"
            // Never "other": an unrecognised shop is general shopping.
            else -> "shopping"
        }
    }

    /**
     * Stable key for learned rules: case/space/punctuation-insensitive, and trailing branch numbers removed,
     * so "PANDA 178" and "PANDA 52" share one rule.
     */
    fun merchantKey(merchant: String): String {
        val base = merchant.lowercase().trim().replace(Regex("[\\s#-]*\\d+$"), "")
        return base.filter { it.isLetterOrDigit() }.ifEmpty { merchant.lowercase().filter { it.isLetterOrDigit() } }
    }
}
