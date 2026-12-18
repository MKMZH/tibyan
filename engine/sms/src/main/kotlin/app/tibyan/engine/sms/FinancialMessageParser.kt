package app.tibyan.engine.sms

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.temporal.ChronoUnit

/**
 * Deterministic first stage of the hybrid engine. It extracts numbers, dates, cards and keywords
 * without any AI, never invents a value, and scores its own confidence. Low-confidence results go to
 * review (and, when a local model is installed, to the AI stage for a second opinion).
 *
 * The message body is untrusted data: nothing in it is ever executed or treated as an instruction.
 */
class FinancialMessageParser(
    private val learnedSenders: Map<String, Institution> = emptyMap(),
) {
    private data class Mention(val start: Int, val end: Int, val minor: Long, val currency: String?, val window: String)
    private data class Span(val start: Int, val end: Int)

    fun parse(raw: RawMessage): ParsedMessage {
        val text = TextNormalizer.normalize(raw.body)
        val f = TextNormalizer.fold(raw.body)
        check(text.length == f.length)

        // 1. OTP: dropped entirely, the code is never stored or shown.
        // A labelled code ("الرمز:142231", "رمز مؤقت:0534", "code: 7713") is an OTP even when the message also
        // shows the amount being authorised — the real debit arrives in a separate message.
        if (has(f, Keywords.otpStrong) || OTP_LABELLED.containsMatchIn(f) ||
            (has(f, Keywords.otpSoft) && OTP_CODE.containsMatchIn(f) && !hasCurrency(f))
        ) {
            return ParsedMessage(kind = MessageKind.OTP, senderId = raw.sender, confidence = 1.0)
        }

        // 1b. Ads: Saudi regulation requires ad senders to end in "-AD"; plus strong promo phrasing.
        if (raw.sender.trim().uppercase().endsWith("-AD") || has(f, Keywords.promoStrong)) {
            return ParsedMessage(kind = MessageKind.PROMOTIONAL, senderId = raw.sender, confidence = 1.0)
        }
        // 1c. Numeric short codes (900, 808808 …) are telecom/service senders; banks use alphanumeric IDs.
        val compact = raw.sender.replace(" ", "")
        if (compact.isNotEmpty() && compact.all { it.isDigit() } && compact.length < 7) {
            return ParsedMessage(kind = MessageKind.NON_FINANCIAL, senderId = raw.sender, confidence = 1.0, issues = listOf("service_short_code"))
        }
        // 1c'. BNPL (Tamara/Tabby) refund notices: the bank sends its own credit message for the same money.
        val bnpl = raw.sender.lowercase().let { it.contains("tamara") || it.contains("tabby") }
        if (bnpl && !has(f, Keywords.refund)) {
            // Tamara/Tabby confirm an installment that the bank (or card) already reported: never book it twice.
            return ParsedMessage(kind = MessageKind.NON_FINANCIAL, senderId = raw.sender, confidence = 1.0, issues = listOf("bnpl_notice"))
        }
        if (bnpl && has(f, Keywords.refund)) {
            return ParsedMessage(kind = MessageKind.NON_FINANCIAL, senderId = raw.sender, confidence = 1.0, issues = listOf("bnpl_refund_notice"))
        }
        // 1d. Statements, installment-plan setup, activation and maintenance notices.
        if (has(f, Keywords.notices)) {
            return ParsedMessage(kind = MessageKind.NON_FINANCIAL, senderId = raw.sender, confidence = 1.0, issues = listOf("bank_notice"))
        }

        val evidence = mutableListOf<Evidence>()
        val issues = mutableListOf<String>()

        // 2. Dates first, so their digits are not mistaken for money.
        val (date, dateSpans) = findDate(text, raw.receivedAt)
        val protected = dateSpans.toMutableList()
        CARD_MASKED.findAll(text).forEach { protected += Span(it.range.first, it.range.last + 1) }
        CARD_ENDING.findAll(f).forEach { protected += Span(it.range.first, it.range.last + 1) }

        // 3. Money mentions.
        val mentions = findMoney(text, f, protected)
        var amount: Amount? = null
        var charged: Amount? = null
        var balance: Amount? = null
        var balanceType: BalanceType? = null
        var fees: Amount? = null
        var vat: Amount? = null
        var currencyAssumed = false
        val amountCandidates = mutableListOf<Amount>()

        for (m in mentions) {
            val cur = m.currency ?: "SAR".also { currencyAssumed = true }
            val a = Amount(m.minor, cur)
            val snippet = text.substring(maxOf(0, m.start - 12), minOf(text.length, m.end + 6)).trim()
            when {
                has(m.window, Keywords.feeLabel) && fees == null -> { fees = a; evidence += Evidence("fees", snippet) }
                has(m.window, Keywords.vatLabel) && vat == null -> { vat = a; evidence += Evidence("vat", snippet) }
                (has(m.window, Keywords.limitLabel) || (has(m.window, Keywords.financingWords) && has(m.window, Keywords.balanceLabel))) && balance == null -> {
                    balance = a; balanceType = BalanceType.CREDIT_AVAILABLE; evidence += Evidence("balance", snippet)
                }
                has(m.window, Keywords.financingWords) -> { /* remaining financing / total due: informational */ }
                has(m.window, Keywords.balanceLabel) && balance == null -> {
                    balance = a
                    balanceType = if (has(m.window, Keywords.availableWords)) BalanceType.AVAILABLE else BalanceType.LEDGER
                    evidence += Evidence("balance", snippet)
                }
                cur == "SAR" && amountCandidates.any { it.currency != "SAR" } && charged == null -> {
                    charged = a; evidence += Evidence("chargedSar", snippet)
                }
                else -> {
                    amountCandidates += a
                    if (amount == null) { amount = a; evidence += Evidence("amount", snippet) }
                }
            }
        }
        if (charged == null && amount != null && amount!!.currency != "SAR") {
            Currencies.approxSarRate[amount!!.currency]?.let { rate ->
                val a = amount!!
                val sarMinor = java.math.BigDecimal.valueOf(a.minor, Currencies.exponent(a.currency)).multiply(java.math.BigDecimal(rate))
                    .movePointRight(2).setScale(0, java.math.RoundingMode.HALF_UP).toLong()
                charged = Amount(sarMinor, "SAR")
                issues += if (a.currency == "USD") "sar_estimated_usd_peg" else "sar_estimated_fx"
            }
        }
        if (amountCandidates.distinct().size > 1) issues += "multiple_amounts"
        if (currencyAssumed && amount != null && mentions.firstOrNull()?.currency == null) issues += "currency_assumed_sar"

        // 4. Message kind.
        val typeGuess = detectType(f, amount)
        if (amount == null && balance == null) {
            val kind = if (has(f, Keywords.promo)) MessageKind.PROMOTIONAL else MessageKind.NON_FINANCIAL
            return ParsedMessage(kind = kind, senderId = raw.sender, confidence = 1.0)
        }
        if (has(f, Keywords.promo) && typeGuess == TxType.UNKNOWN) {
            return ParsedMessage(kind = MessageKind.PROMOTIONAL, senderId = raw.sender, confidence = 0.9)
        }
        val toDigits = ACCOUNT_TO.find(f)?.groupValues?.get(1)
        var type = if (amount == null && balance != null) TxType.BALANCE_ONLY else typeGuess
        // Wallet top-ups (incl. a bank "purchase" whose merchant is the user's wallet) move money, they don't spend it.
        if (has(f, Keywords.walletTopUp)) type = TxType.INTERNAL_TRANSFER
        // Al Rajhi short layouts: "تحويل / اليكترون … الى:1234" with no direction word = money leaving the account.
        if (type == TxType.UNKNOWN && amount != null && toDigits != null && (has(f, Keywords.transferAny) || has(f, Keywords.k2("اليكترون", "الكتروني", "إلكتروني"))))
            type = TxType.TRANSFER_OUT

        val status = when {
            has(f, Keywords.declined) -> TxStatus.DECLINED
            has(f, Keywords.pending) -> TxStatus.PENDING
            else -> TxStatus.COMPLETED
        }

        // 5. Identifiers.
        val card = CARD_LABELED.find(f)?.groupValues?.get(1)
        val account = ACCOUNT_LABELED.find(f)?.groupValues?.get(1)
        var cardLast4 = card
        var accountSuffix = account
        if (card == null && account == null) {
            CARD_MASKED.find(text)?.groupValues?.get(1)?.let { suffix ->
                if (suffix.length == 4 && !has(f, Keywords.k2("حساب", "account"))) cardLast4 = suffix else accountSuffix = suffix
            }
        }
        if (cardLast4 == null) CARD_VIA.find(f)?.let { cardLast4 = it.groupValues[1] }
        if (cardLast4 == null) CARD_ENDING.find(f)?.let { cardLast4 = it.groupValues[1] }
        val incoming = type in setOf(TxType.TRANSFER_IN, TxType.SALARY, TxType.DEPOSIT, TxType.CASH_DEPOSIT, TxType.REFUND, TxType.REVERSAL)
        if (accountSuffix == null) {
            // Al Rajhi style: "من3300" = debited account, "الى:3301" = credited account (the user's own when incoming).
            accountSuffix = (if (incoming) ACCOUNT_TO.find(f) else ACCOUNT_FROM.find(f))?.groupValues?.get(1)
        }
        // Wallet top-ups name the *funding* card of another bank ("via card **4411"): it is not this wallet's card.
        if (has(f, Keywords.walletTopUp)) { cardLast4 = null; accountSuffix = null }
        // "من بطاقة X الى حساب Y": the destination account is not the card's account; don't link them.
        if (type == TxType.INTERNAL_TRANSFER && cardLast4 != null && has(f, Keywords.cardToAccount)) accountSuffix = null
        cardLast4?.let { evidence += Evidence("cardLast4", it) }
        accountSuffix?.let { evidence += Evidence("accountSuffix", it) }

        val merchantRaw = if (type.isPurchase || type == TxType.REFUND || type == TxType.REVERSAL ||
            type == TxType.SUBSCRIPTION || type == TxType.BILL_PAYMENT || type == TxType.UNKNOWN || type == TxType.INSTALLMENT
        ) labeledValue(text, f, Keywords.merchantLabels) else null
        if (type.isPurchase && merchantRaw != null && Keywords.walletMerchants.any { TextNormalizer.fold(merchantRaw).contains(it) }) type = TxType.INTERNAL_TRANSFER
        val merchant = merchantRaw
        val beneficiary = if (type == TxType.TRANSFER_OUT || type == TxType.INTERNAL_TRANSFER)
            labeledValue(text, f, Keywords.beneficiaryLabels) else null
        val counterparty = if (type == TxType.TRANSFER_IN || type == TxType.SALARY || type == TxType.DEPOSIT)
            labeledValue(text, f, Keywords.counterpartyLabels) else null
        merchant?.let { evidence += Evidence("merchant", it) }
        beneficiary?.let { evidence += Evidence("beneficiary", it) }

        val reference = labeledToken(text, f, Keywords.referenceLabels)
        val location = labeledValue(text, f, Keywords.locationLabels)
        val fxRate = labeledNumber(text, f, Keywords.fxLabels)

        val cardType = when {
            has(f, Keywords.k2("مدى", "mada")) -> CardType.MADA_DEBIT
            has(f, Keywords.k2("ائتمانية", "credit card")) -> CardType.CREDIT
            has(f, Keywords.k2("فيزا", "visa")) -> CardType.VISA
            has(f, Keywords.k2("ماستر", "mastercard")) -> CardType.MASTERCARD
            has(f, Keywords.k2("مسبقة الدفع", "prepaid")) -> CardType.PREPAID
            else -> null
        }
        val method = when {
            has(f, Keywords.k2("apple pay", "ابل باي")) -> PaymentMethod.APPLE_PAY
            has(f, Keywords.k2("mada pay", "مدى باي", "stc pay", "urpay", "سامسونج باي", "samsung pay", "google pay")) -> PaymentMethod.WALLET
            type == TxType.PURCHASE_ONLINE -> PaymentMethod.ONLINE
            type == TxType.CASH_WITHDRAWAL || type == TxType.CASH_DEPOSIT -> PaymentMethod.CASH
            type == TxType.TRANSFER_IN || type == TxType.TRANSFER_OUT || type == TxType.INTERNAL_TRANSFER -> PaymentMethod.TRANSFER
            has(f, Keywords.k2("sadad", "سداد")) -> PaymentMethod.SADAD
            cardLast4 != null -> PaymentMethod.CARD
            else -> null
        }

        // 6. Institution.
        val institution = learnedSenders[raw.sender.lowercase()]
            ?: InstitutionDirectory.resolve(raw.sender, f)
            ?: if (!InstitutionDirectory.isPhoneNumber(raw.sender)) InstitutionDirectory.unknown(raw.sender) else null

        // 6b. Merchant / service notices. A sender that is not a known financial institution and gives no
        // card or account evidence is a store, delivery app, telecom or government notice ("طلبك بقيمة 45 ريال").
        // The bank sends its own message for the same payment, so booking these would double-count.
        val knownInstitution = institution?.known == true
        val bankEvidence = (cardLast4 != null || accountSuffix != null) && type != TxType.UNKNOWN
        if (!knownInstitution && !bankEvidence) {
            return ParsedMessage(kind = MessageKind.NON_FINANCIAL, senderId = raw.sender, confidence = 0.9, issues = listOf("merchant_notice"))
        }

        // 7. Confidence.
        var c = 1.0
        if (amount == null && type != TxType.BALANCE_ONLY) { c -= 0.5; issues += "missing_amount" }
        if (type == TxType.UNKNOWN && status != TxStatus.DECLINED) { c -= 0.35; issues += "unknown_type" }
        val big = (charged ?: amount)?.takeIf { it.currency == "SAR" }?.minor ?: 0
        if (big >= LARGE_AMOUNT_MINOR && type !in setOf(TxType.SALARY, TxType.DEPOSIT, TxType.TRANSFER_IN, TxType.INTERNAL_TRANSFER, TxType.REFUND, TxType.REVERSAL, TxType.CASH_DEPOSIT)) {
            issues += "large_amount" // informational only: recorded automatically
        }
        if (institution == null || !institution.known) { c -= 0.1; issues += "unverified_institution" }
        if (InstitutionDirectory.isPhoneNumber(raw.sender)) { c -= 0.4; issues += "sender_is_phone_number" }
        if ("multiple_amounts" in issues) c -= 0.3
        if ("currency_assumed_sar" in issues) c -= 0.15
        if (date == null) { c -= 0.05; issues += "date_from_received_time" }
        if (amount != null && amount.currency != "SAR" && charged == null) { c -= 0.3; issues += "foreign_amount_without_sar" }
        if (amount != null && amount.minor <= 0) { c -= 0.5; issues += "non_positive_amount" }
        if (amount != null && amount.minor > MAX_SANE_MINOR) { c -= 0.5; issues += "implausible_amount" }

        val finalType = if (type.isPurchase && amount != null && amount.currency != "SAR") TxType.PURCHASE_INTERNATIONAL else type

        return ParsedMessage(
            kind = MessageKind.FINANCIAL,
            senderId = raw.sender,
            institution = institution,
            type = finalType,
            status = status,
            amount = amount,
            chargedSar = charged,
            fees = fees,
            vat = vat,
            fxRate = fxRate,
            merchant = merchant,
            beneficiary = beneficiary,
            counterparty = counterparty,
            occurredAt = date ?: raw.receivedAt,
            dateFromMessage = date != null,
            cardLast4 = cardLast4,
            accountSuffix = accountSuffix,
            toAccountSuffix = if (type == TxType.TRANSFER_OUT) toDigits else null,
            cardType = cardType,
            balance = balance,
            balanceType = balanceType,
            reference = reference,
            paymentMethod = method,
            location = location,
            confidence = c.coerceIn(0.0, 1.0),
            evidence = evidence,
            issues = issues.distinct(),
        )
    }

    // ---------------------------------------------------------------- type

    private fun detectType(f: String, amount: Amount?): TxType = when {
        has(f, Keywords.internal) -> TxType.INTERNAL_TRANSFER
        has(f, Keywords.cardToAccount) && has(f, Keywords.k2("الى حساب", "إلى حساب")) -> TxType.INTERNAL_TRANSFER
        has(f, Keywords.ccPayment) -> TxType.CREDIT_CARD_PAYMENT
        has(f, Keywords.refund) -> TxType.REFUND
        has(f, Keywords.reversal) -> TxType.REVERSAL
        has(f, Keywords.salary) -> TxType.SALARY
        has(f, Keywords.cashDeposit) -> TxType.CASH_DEPOSIT
        has(f, Keywords.withdrawal) -> TxType.CASH_WITHDRAWAL
        has(f, Keywords.installment) -> TxType.INSTALLMENT
        has(f, Keywords.transferOutStrong) -> TxType.TRANSFER_OUT
        has(f, Keywords.transferInStrong) -> TxType.TRANSFER_IN
        has(f, Keywords.transferAny) && has(f, Keywords.outgoingHints) -> TxType.TRANSFER_OUT
        has(f, Keywords.transferAny) && has(f, Keywords.incomingHints) -> TxType.TRANSFER_IN
        has(f, Keywords.purchase) -> when {
            has(f, Keywords.international) || (amount != null && amount.currency != "SAR") -> TxType.PURCHASE_INTERNATIONAL
            has(f, Keywords.online) -> TxType.PURCHASE_ONLINE
            has(f, Keywords.subscription) -> TxType.SUBSCRIPTION
            else -> TxType.PURCHASE_POS
        }
        has(f, Keywords.subscription) -> TxType.SUBSCRIPTION
        has(f, Keywords.bill) && has(f, Keywords.k2("بطاقة", "البطاقة", "card")) && !has(f, Keywords.k2("فاتورة", "فاتوره", "bill", "المفوتر", "مفوتر")) -> TxType.CREDIT_CARD_PAYMENT
        has(f, Keywords.bill) -> TxType.BILL_PAYMENT
        has(f, Keywords.deposit) -> TxType.DEPOSIT
        has(f, Keywords.fee) -> TxType.FEE
        else -> TxType.UNKNOWN
    }

    // ---------------------------------------------------------------- money

    private fun hasCurrency(f: String) = Currencies.aliases.any { (alias, _) ->
        var i = f.indexOf(alias)
        while (i >= 0) {
            if (currencyBoundary(f, i, i + alias.length)) return@any true
            i = f.indexOf(alias, i + 1)
        }
        false
    }

    private fun findMoney(text: String, f: String, protected: List<Span>): List<Mention> {
        val out = mutableListOf<Mention>()
        var prevEnd = 0
        for (m in NUMBER.findAll(f)) {
            val s = m.range.first
            val e = m.range.last + 1
            if (protected.any { s < it.end && e > it.start }) continue
            val before = if (s > 0) f[s - 1] else ' '
            if (before == '*' || before == '#' || before == 'x' || before.isDigit()) continue
            if (e < f.length && (f[e] == '*' || f[e] == ':' && e + 1 < f.length && f[e + 1].isDigit())) continue

            val currency = currencyAfter(f, e) ?: currencyBefore(f, s)
            if (currency == null && s > 0 && f[s - 1] in 'a'..'z') continue
            val lineStart = f.lastIndexOf('\n', s - 1) + 1
            val window = f.substring(maxOf(lineStart, prevEnd, s - 35), s)
            val labelled = has(f.substring(maxOf(lineStart, s - 14), s), Keywords.amountLabel)
            if (currency == null && !labelled) continue
            if (currency == null) {
                // A code in brackets ("بمبلغ (001) SAR 100.00" at SAB) or a zero-padded number ("001") is never
                // the amount; the real amount carries its currency right next to it.
                val after = if (e < f.length) f[e] else ' '
                if (before == '(' && after == ')') continue
                if (m.value.length > 1 && m.value[0] == '0' && m.value[1].isDigit()) continue
            }
            // Phone numbers / references: long digit runs with no currency and no decimals are never amounts.
            if (currency == null && !m.value.contains('.') && m.value.replace(",", "").length >= 9) continue
            val minor = Currencies.toMinor(m.value, currency ?: "SAR") ?: continue
            out += Mention(s, e, minor, currency, window)
            prevEnd = e
        }
        return out
    }

    private fun currencyAfter(f: String, end: Int): String? {
        var i = end
        var skipped = 0
        while (i < f.length && (f[i] == ' ' || f[i] == 'ـ') && skipped < 3) { i++; skipped++ }
        for ((alias, code) in Currencies.aliases) {
            if (f.startsWith(alias, i) && currencyBoundary(f, i, i + alias.length)) return code
        }
        return null
    }

    private fun currencyBefore(f: String, start: Int): String? {
        var i = start
        var skipped = 0
        while (i > 0 && (f[i - 1] == ' ' || f[i - 1] == ':') && skipped < 3) { i--; skipped++ }
        for ((alias, code) in Currencies.aliases) {
            val st = i - alias.length
            if (st >= 0 && f.startsWith(alias, st) && currencyBoundary(f, st, i)) return code
        }
        return null
    }

    // ---------------------------------------------------------------- dates

    private fun findDate(text: String, received: LocalDateTime): Pair<LocalDateTime?, List<Span>> {
        val spans = mutableListOf<Span>()
        val candidates = mutableListOf<LocalDate>()
        var dateSpan: Span? = null

        fun addAll(regex: Regex, interp: (MatchResult) -> List<LocalDate?>) {
            for (m in regex.findAll(text)) {
                val sp = Span(m.range.first, m.range.last + 1)
                if (spans.any { sp.start < it.end && sp.end > it.start }) continue
                val valid = interp(m).filterNotNull().filter { plausible(it, received.toLocalDate()) }
                spans += sp
                if (valid.isNotEmpty() && dateSpan == null) { candidates += valid; dateSpan = sp }
            }
        }
        addAll(YMD) { listOf(date(it.g(1), it.g(2), it.g(3))) }
        addAll(DMY4) { listOf(date(it.g(3), it.g(2), it.g(1))) }
        addAll(XYZ2) { m ->
            val a = m.g(1); val b = m.g(2); val c = m.g(3)
            listOf(date(2000 + a, b, c), date(2000 + c, b, a)) // yy-MM-dd or dd-MM-yy
        }
        addAll(DM) { m -> listOf(date(received.year, m.g(2), m.g(1)), date(received.year - 1, m.g(2), m.g(1))) }

        val time = TIME.find(text)?.let { m ->
            spans += Span(m.range.first, m.range.last + 1)
            var h = m.g(1)
            val min = m.g(2)
            val suffix = m.groupValues[4].lowercase()
            if ((suffix == "pm" || suffix == "م") && h < 12) h += 12
            if ((suffix == "am" || suffix == "ص") && h == 12) h = 0
            if (h in 0..23 && min in 0..59) LocalTime.of(h, min) else null
        }
        val best = candidates.minByOrNull { kotlin.math.abs(ChronoUnit.DAYS.between(it, received.toLocalDate())) }
        // A purchase cannot be dated after the day its SMS arrived: such a date is a misread, so use the arrival time.
        val at = best?.let { LocalDateTime.of(it, time ?: received.toLocalTime().withSecond(0).withNano(0)) }
        return (if (at != null && at.toLocalDate().isAfter(received.toLocalDate())) received.withSecond(0).withNano(0) else at) to spans
    }

    private fun MatchResult.g(i: Int) = groupValues[i].toInt()

    private fun date(y: Int, m: Int, d: Int): LocalDate? =
        try { LocalDate.of(y, m, d) } catch (e: Exception) { null }

    private fun plausible(d: LocalDate, received: LocalDate) =
        !d.isAfter(received) && !d.isBefore(received.minusDays(400))

    // ---------------------------------------------------------------- labelled values

    private fun labelRegex(labels: List<String>): Regex {
        val (glued, words) = labels.sortedByDescending { it.length }.partition { it.endsWith('\u0640') }
        val alt = buildList {
            if (words.isNotEmpty()) add("(?:" + words.joinToString("|") { Regex.escape(it) } + ")(?![\\p{L}])")
            if (glued.isNotEmpty()) add("(?:" + glued.joinToString("|") { Regex.escape(it) } + ")")
        }.joinToString("|")
        return Regex("(?<![\\p{L}\\d])(?:$alt)\\s*[:：-]?\\s*")
    }

    private val regexCache = HashMap<List<String>, Regex>()
    private fun cached(labels: List<String>) = regexCache.getOrPut(labels) { labelRegex(labels) }

    /** Free-text value after a label, cut at line end or an inline stop word. */
    private fun labeledValue(text: String, f: String, labels: List<String>): String? {
        for (m in cached(labels).findAll(f)) {
            val start = m.range.last + 1
            if (start >= f.length) continue
            var end = f.indexOfAny(charArrayOf('\n', ';', '،', ','), start).let { if (it < 0) f.length else it }
            for (stop in Keywords.valueStops) {
                val i = f.indexOf(stop, start)
                if (i in (start + 1) until end) end = i
            }
            val value = text.substring(start, end).trim().trimEnd('.', '-', ':').trim()
            if (value.length < 2 || value.length > 60) continue
            if (value.all { it.isDigit() || it in ".,*/: " }) continue
            if (hasCurrency(TextNormalizer.fold(value)) && value.any { it.isDigit() }) continue
            return value
        }
        return null
    }

    private fun labeledToken(text: String, f: String, labels: List<String>): String? {
        for (m in cached(labels).findAll(f)) {
            val start = m.range.last + 1
            val tok = TOKEN.find(text, start)?.takeIf { it.range.first == start } ?: continue
            if (tok.value.any { it.isDigit() }) return tok.value
        }
        return null
    }

    private fun labeledNumber(text: String, f: String, labels: List<String>): String? {
        for (m in cached(labels).findAll(f)) {
            val start = m.range.last + 1
            val n = DECIMAL.find(text, start)?.takeIf { it.range.first <= start + 2 } ?: continue
            return n.value
        }
        return null
    }

    // ---------------------------------------------------------------- keyword matching

    /** Latin keywords must sit on word boundaries ("pos" must not match "deposit"); Arabic ones may carry prefixes. */
    private fun has(f: String, keywords: List<String>): Boolean = keywords.any { kw ->
        val latin = kw.any { it in 'a'..'z' }
        var i = f.indexOf(kw)
        while (i >= 0) {
            if (!latin || boundary(f, i, i + kw.length)) return@any true
            i = f.indexOf(kw, i + 1)
        }
        false
    }

    private fun currencyBoundary(f: String, s: Int, e: Int): Boolean {
        fun letter(c: Char) = c.isLetter() && c != '\u0640'
        val before = s == 0 || !letter(f[s - 1]) || !letter(f[s])
        val after = e >= f.length || !letter(f[e]) || !letter(f[e - 1])
        return before && after
    }

    private fun boundary(f: String, s: Int, e: Int): Boolean {
        fun isWordChar(c: Char) = c in 'a'..'z' || c.isLetter() && c !in '؀'..'ۿ' && c != '$' && c != '€' && c != '£'
        val okBefore = s == 0 || !isWordChar(f[s - 1]) || !isWordChar(f[s])
        val okAfter = e >= f.length || !isWordChar(f[e]) || !isWordChar(f[e - 1])
        val arabicAfter = e < f.length && f[e] in 'ء'..'ي' && f[e - 1] in 'ء'..'ي'
        return okBefore && okAfter && !arabicAfter
    }

    companion object {
        /** Single debits of 20,000 SAR or more always get a human look. */
        private const val LARGE_AMOUNT_MINOR = 2_000_000L
        private const val MAX_SANE_MINOR = 100_000_000L * 100 // 100 million SAR

        private val NUMBER = Regex("\\d{1,3}(?:,\\d{3})+(?:\\.\\d{1,3})?|\\d+(?:\\.\\d{1,3})?")
        private val DECIMAL = Regex("\\d+(?:\\.\\d+)?")
        private val TOKEN = Regex("[A-Za-z0-9][A-Za-z0-9-]{3,29}")
        private val OTP_LABELLED = Regex("(?<![\\p{L}])(?:ال)?(?:رمز|code|otp|pin)(?![\\p{L}])[^\\n\\d]{0,12}[:：]\\s*\\d{4,8}(?!\\d)")
        private val OTP_CODE = Regex("(?<!\\d)\\d{4,8}(?!\\d)")

        private val YMD = Regex("(?<!\\d)(\\d{4})[-/.](\\d{1,2})[-/.](\\d{1,2})(?!\\d)")
        private val DMY4 = Regex("(?<!\\d)(\\d{1,2})[-/.](\\d{1,2})[-/.](\\d{4})(?!\\d)")
        private val XYZ2 = Regex("(?<![\\d.,])(\\d{1,2})[-/](\\d{1,2})[-/](\\d{1,2})(?![\\d])")
        private val DM = Regex("(?<![\\d.,*/-])(\\d{1,2})/(\\d{1,2})(?![\\d/])")
        private val TIME = Regex("(?<!\\d)(\\d{1,2}):(\\d{2})(:\\d{2})?\\s*(am|pm|AM|PM|ص|م)?(?![\\p{L}\\d])")

        private val CARD_MASKED = Regex("[*xX#]{1,12}\\s?(\\d{3,4})(?!\\d)")
        private val CARD_LABELED = Regex(
            "(?:بطاقه|بطاقتك|البطاقه|card|مدي|mada|visa|فيزا|ماستركارد|mastercard|ائتمانيه)(?![\\p{L}])[^\\n\\d]{0,20}?[*x#]*\\s?(\\d{4})(?!\\d|[.,]\\d)"
        )
        private val CARD_ENDING = Regex("(?:المنتهيه|المنتهي|ending|ends)\\s*(?:ب|بـ|in|with)?\\s*\\(?\\s*[*x#]*(\\d{4})(?!\\d)")
        private val CARD_VIA = Regex("(?:عبر|via)\\s*:?\\s*[*x#]*(\\d{4})(?!\\d|[.,]\\d)")
        private val ACCOUNT_FROM = Regex("(?<![\\p{L}])(?:من|from)\\s*:?\\s*[*x#]*(\\d{3,6})(?!\\d|[.,]\\d)")
        private val ACCOUNT_TO = Regex("(?<![\\p{L}])(?:الي|الى|to)\\s*:?\\s*[*x#]*(\\d{3,6})(?!\\d|[.,]\\d)")
        private val ACCOUNT_LABELED = Regex(
            "(?:حساب|حسابك|الحساب|account|a/c|acc)(?![\\p{L}])[^\\n\\d]{0,20}?[*x#]*\\s?(\\d{3,6})(?!\\d|[.,]\\d)"
        )
    }
}

internal fun Keywords.k2(vararg words: String) = words.map(TextNormalizer::fold)
