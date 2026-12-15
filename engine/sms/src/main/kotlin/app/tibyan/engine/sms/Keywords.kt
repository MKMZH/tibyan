package app.tibyan.engine.sms

/** Keyword sets, written naturally and folded once at load time. Order of checks lives in the parser. */
internal object Keywords {
    private fun k(vararg words: String) = words.map(TextNormalizer::fold)

    val otpStrong = k(
        "رمز التحقق", "رمز التفعيل", "كلمة المرور لمرة واحدة", "كلمة المرور المؤقتة", "رمز الدخول",
        "الرمز السري المؤقت", "otp", "verification code", "one time password", "one-time password",
        "activation code", "passcode", "رمز التأكيد", "رمز الأمان", "رمز مؤقت", "الرمز المؤقت",
        "مشاركة الرمز", "تشارك الرمز", "temporary code", "one-time code", "security code",
    )
    val otpSoft = k("لا تشارك", "لا تعطي", "بعدم مشاركة", "do not share", "never share")

    val promo = k(
        "عرض خاص", "عروض", "استمتع", "سارع", "خصم يصل", "خصومات", "احصل على", "سجل الآن", "اشترك الآن",
        "offer", "promo", "discount up to", "limited time", "win ", "اربح", "مسابقة", "تهانينا لقد ربحت",
    )

    /** Informational: statements, installment-plan setup, card activation. Never booked. */
    val notices = k(
        "كشف حساب", "المبلغ الأدنى المستحق", "الحد الأدنى للسداد", "statement", "عملية تساهيل", "تساهيل",
        "تم تفعيل بطاقتك", "تفعيل البطاقة", "حظر البطاقة", "صيانة دورية", "صيانة الأنظمة",
        "تسجيل جهاز", "جهاز جديد", "new device", "تم تسجيل الدخول", "login",
        "صدرت فاتورة", "صدرت فاتورتك", "تم إصدار فاتورة", "تم اصدار فاتورة", "فاتورتك الجديدة", "للاطلاع والسداد",
        "يمكنك دفع فاتورتك", "مستحقة السداد", "تذكير بسداد", "your bill is ready", "bill has been issued",
    )
    val promoStrong = k("تطبق الشروط والأحكام", "تُطبق الشروط والأحكام", "الشروط والأحكام", "قدّم على", "اطلب بطاقتك", "terms and conditions apply")
    val cardToAccount = k("من بطاقة")
    /** Money moved into one of the user's wallets (Barq, STC Bank, urpay …): not spending. */
    val walletTopUp = k("money added to your", "added to your wallet", "تم شحن", "شحن المحفظة", "شحن محفظتك", "top up", "top-up", "topup", "تمت إضافة مبلغ إلى محفظتك")
    /** Merchant names that are really the user's own wallets: a "purchase" there is a top-up. */
    val walletMerchants = listOf("barq", "برق", "stc pay", "stcpay", "stc bank", "urpay", "tiqmo", "تقمو", "hala", "mada pay").map(TextNormalizer::fold)

    val declined = k(
        "مرفوض", "رفض", "رفضت", "declined", "rejected", "تعذر", "لم تتم", "غير ناجح", "غير ناجحة",
        "unsuccessful", "failed", "insufficient", "رصيد غير كاف", "الرصيد غير كافي",
    )
    val pending = k("معلق", "معلقة", "قيد التنفيذ", "قيد المعالجة", "pending", "حجز مبلغ", "مبلغ محجوز", "authorization hold", "on hold")

    val internal = k("بين حساباتك", "بين حساباتي", "between your accounts", "own account", "between own accounts", "إلى حسابك الآخر")
    val ccPayment = k("سداد بطاقة ائتمانية", "سداد البطاقة الائتمانية", "سداد بطاقتك الائتمانية", "credit card payment", "card payment received", "سداد مستحقات البطاقة")
    val refund = k("تم إعادة مبلغ", "إعادة مبلغ", "استرداد", "استرجاع", "مبلغ مسترد", "refund", "refunded", "returned to your", "مرتجع")
    val reversal = k("عكس عملية", "عكس مبلغ", "إلغاء عملية", "تم إلغاء", "إلغاء الشراء", "reversal", "reversed", "cancelled", "canceled", "void")
    val salary = k("راتب", "رواتب", "الراتب", "salary", "payroll", "مسير الرواتب")
    val installment = k("خصم تمويل", "قسط", "أقساط", "installment", "instalment", "تمارا", "تابي", "tamara", "tabby", "تمويل شخصي", "financing")
    val subscription = k("اشتراك", "subscription", "تجديد تلقائي", "renewal")
    val withdrawal = k("سحب نقدي", "سحب", "صراف", "atm", "cash withdrawal", "withdrawal")
    val cashDeposit = k("إيداع نقدي", "ايداع نقدي", "cash deposit")
    val bill = k("سداد فاتورة", "سداد الفاتورة", "فاتورة", "سداد", "sadad", "bill payment", "مدفوعات حكومية", "مدفوعات")
    val transferOutStrong = k("حوالة صادرة", "تحويل صادر", "outgoing transfer", "transfer to", "sent to", "حوالة إلى", "تحويل إلى")
    val transferInStrong = k("حوالة واردة", "تحويل وارد", "incoming transfer", "received transfer", "received from", "استلام حوالة", "transfer from")
    val transferAny = k("حوالة", "تحويل", "transfer", "حواله")
    val outgoingHints = k("صادرة", "outgoing", "من حساب", "من حسابك", "from your account", "خصم", "مخصوم", "debited", "تم تحويل")
    val incomingHints = k("واردة", "incoming", "إلى حسابك", "الى حسابك", "لحسابك", "to your account", "credited", "أضيف", "تم إيداع", "تم استلام", "حوالة من", "تحويل من")
    val fee = k("رسوم", "fees", "fee", "عمولة", "commission")
    val purchase = k(
        "شراء", "purchase", "pos", "نقاط البيع", "نقطة بيع", "مشتريات", "spent", "apple pay", "mada pay",
        "مدى باي", "عملية دفع", "دفع", "payment at", "paid",
    )
    val international = k("دولي", "دولية", "international", "خارج المملكة", "overseas", "foreign")
    val online = k("إنترنت", "انترنت", "عبر الإنترنت", "online", "e-commerce", "ecommerce", "متجر إلكتروني", "شراء إلكتروني")
    val deposit = k("إيداع", "ايداع", "deposit", "credited", "أضيف", "اضافة", "إضافة", "تمت إضافة", "تم إيداع")
    val debitWords = k("خصم", "مخصوم", "debited", "charged", "مدين")

    // Field labels
    // Note: "بـ" alone is NOT an amount label ("اتصل بـ 8001160131"); amounts after it carry a currency.
    val amountLabel = k("بمبلغ", "مبلغ", "المبلغ", "amount", "amt", "بقيمة")
    val balanceLabel = k("رصيد", "الرصيد", "رصيدك", "balance", "bal", "avl")
    val feeLabel = k("رسوم", "الرسوم", "fees", "fee", "عمولة", "commission")
    val vatLabel = k("ضريبة", "الضريبة", "vat", "tax")
    val chargedLabel = k("المخصوم", "بالريال", "ما يعادل", "يعادل", "charged", "debited", "sar equivalent", "equivalent")
    val limitLabel = k("الحد الائتماني", "الحد المتاح", "credit limit", "limit")
    val financingWords = k("تمويل", "قرض", "مستحق", "المستحق", "مديونية", "المتبقي", "الإجمالي", "loan", "due", "outstanding", "financing")
    val availableWords = k("متاح", "المتاح", "available", "avl")

    val merchantLabels = k("لدى", "لـ", "عند", "التاجر", "المتجر", "اسم التاجر", "merchant", "at")
    val beneficiaryLabels = k("إلى", "الى", "المستفيد", "اسم المستفيد", "beneficiary", "to")
    val counterpartyLabels = k("من", "المرسل", "from", "sender", "المحول")
    val referenceLabels = k("الرقم المرجعي", "رقم المرجع", "مرجع", "رقم العملية", "رقم الحوالة", "reference", "ref", "rrn", "ref no")
    val locationLabels = k("الدولة", "الدوله", "country", "المدينة", "city", "البلد")
    val fxLabels = k("سعر الصرف", "سعر التحويل", "exchange rate", "fx rate", "conversion rate")

    /** Words that end a free-text value (merchant/beneficiary) when it appears inline. */
    val valueStops = k(
        " في ", " بتاريخ", " تاريخ", " on ", " بمبلغ", " مبلغ", " رصيد", " الرصيد", " بطاقة", " card",
        " بقيمة", " amount", " من ", " from ", " عبر ", " via ", " الساعة", " at ", " مرجع", " ref",
    )
}
