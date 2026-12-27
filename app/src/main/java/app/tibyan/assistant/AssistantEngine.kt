package app.tibyan.assistant

import app.tibyan.data.LedgerRepository
import app.tibyan.data.RIYADH
import app.tibyan.data.db.TibyanDatabase
import app.tibyan.engine.accounting.BudgetCalculator
import app.tibyan.engine.accounting.BudgetInput
import app.tibyan.engine.accounting.Effect
import app.tibyan.engine.accounting.EffectRules
import app.tibyan.engine.accounting.Summaries
import app.tibyan.engine.sms.TextNormalizer
import app.tibyan.ui.components.Fmt
import java.time.LocalDate
import java.time.LocalDateTime
import javax.inject.Inject
import javax.inject.Singleton

data class AssistantReply(val text: String, val basis: String?, val suggestions: List<String> = emptyList())

/**
 * The assistant answers ONLY through these read-only tools over the local ledger. It cannot run SQL,
 * cannot modify data, and every number it prints comes from the accounting engine.
 *
 * Intent routing here is deterministic (Arabic MSA + Saudi/Gulf phrasing). When a local LLM is installed
 * (see AI Center) it is meant to replace only the routing/wording step — the same tools stay the source of
 * every figure.
 */
@Singleton
class AssistantEngine @Inject constructor(
    private val ledger: LedgerRepository,
    private val db: TibyanDatabase,
) {
    private fun f(s: String) = TextNormalizer.fold(s)
    private fun has(q: String, vararg w: String) = w.any { q.contains(f(it)) }
    private fun sar(m: Long) = Fmt.sar(m, hide = false)

    /** What the conversation is about, so short follow-ups ("قللها", "ليش؟", "والمطاعم؟") make sense. */
    private var topic: String? = null
    private var topicCats: Set<String>? = null

    suspend fun answer(question: String): AssistantReply {
        val r = route(question)
        return if (r.suggestions.isEmpty()) r.copy(suggestions = defaultSuggestions()) else r
    }

    private fun defaultSuggestions() = listOf("كيف وضعي هذا الشهر؟", "انصحني", "وين راحت فلوسي؟", "كم أقدر أصرف يوميًا؟")

    private suspend fun route(question: String): AssistantReply {
        val q = f(question)
        val now = LocalDateTime.now(RIYADH)
        val today = now.toLocalDate()
        val amount = Regex("\\d{1,3}(?:,\\d{3})+|\\d+").find(TextNormalizer.normalize(question))?.value?.replace(",", "")?.toLongOrNull()?.times(100)
            ?.let { if (has(q, "الف", "ألف") && it < 100_000) it * 1000 else it }
        val short = q.trim().split(Regex("\\s+")).size <= 3
        val reduceWords = arrayOf("اقلل", "أقلل", "قلل", "اقللها", "أقللها", "اخفف", "أخفف", "خفف", "الغي", "ألغي", "اوقف", "أوقف", "اوفر منها", "أوفر منها", "اقتصد")

        return when {
            short && has(q, "شكرا", "شكراً", "يعطيك العافيه", "تسلم", "مشكور") -> AssistantReply("العفو! إذا احتجت أي شي عن مصاريفك أنا موجود.", null)
            short && has(q, "السلام", "هلا", "مرحبا", "اهلا", "أهلا", "صباح", "مساء", "هاي") -> greet()
            has(q, *reduceWords) && (has(q, "اشتراك") || (topic == "subs" && !has(q, "مطاعم", "قهوه", "قهوة", "تسوق", "بقاله", "بقالة"))) -> reduceSubscriptions()
            has(q, *reduceWords) && (categoryFor(q) ?: topicCats) != null -> reduceCategory(categoryFor(q) ?: topicCats!!, today)
            has(q, "ليش", "ليه", "لماذا", "كيف حسبت", "من وين", "وضح", "فسر") && topic in setOf("remaining", "plan", "daily") -> explainRemaining()
            has(q, "ادخار", "ادخر", "أدخر", "اوفر", "أوفر", "احافظ", "أحافظ", "محافظه", "محافظة", "احوش", "أحوش", "توفير", "اجمع", "أجمع", "خطه", "خطة") && amount != null -> savingPlan(amount, today)
            has(q, "انصحني", "نصيحه", "نصيحة", "وش اسوي", "وش أسوي", "ساعدني", "كيف اوفر", "كيف أوفر", "كيف ادخر", "كيف أدخر") -> advice(today)
            has(q, "الخطه", "الخطة", "خطتي", "وضعي", "حالتي", "ملخص", "كيف ماشي", "ماشي صح", "اتكلم عن") && !has(q, "بعد", "شهور", "اشهر", "أشهر", "سنه", "سنة", "ادخار") -> myPlan(today)
            has(q, "اقدر اشتري", "أقدر أشتري", "استطيع شراء", "أستطيع شراء", "اشتري", "شراء جهاز", "can i buy") && amount != null -> canBuy(amount)
            has(q, "كم اقدر اصرف", "كم أقدر أصرف", "الميزانيه اليوميه", "ميزانيتي اليوم", "يوميا", "يومياً") -> dailyBudget()
            has(q, "راتبي المتبقي", "باقي من راتبي", "تبقى من راتبي", "كم باقي", "المتبقي", "كم بقى", "كم بقي") -> remaining()
            has(q, "قارن", "مقارنه", "الشهر الماضي", "الشهر اللي فات") -> compareMonths(today)
            has(q, "وين راحت", "اين ذهبت", "أين ذهبت", "يستنزف", "يستهلك", "اكثر شي", "أكثر شيء") -> whereDidItGo()
            has(q, "اكثر متجر", "أكثر متجر", "اكثر محل", "أتعامل معه") -> topMerchant(today)
            has(q, "اشتراك") -> subscriptions()
            has(q, "التزام", "قسط", "اقساط", "أقساط", "فواتير") -> obligations()
            has(q, "خطه ادخار", "خطة ادخار", "اوفر", "أوفر", "ادخر", "توفير") -> savingPlan(amount, today)
            has(q, "بعد", "مستقبل", "توقع") -> forecast(question, today)
            has(q, "اليوم") -> spentBetween("اليوم", today.atStartOfDay(), today.plusDays(1).atStartOfDay())
            has(q, "الاسبوع", "الأسبوع") -> spentBetween("آخر 7 أيام", today.minusDays(6).atStartOfDay(), today.plusDays(1).atStartOfDay())
            has(q, "السنه", "السنة") && categoryFor(q) != null -> categorySpend(categoryFor(q)!!, today.withDayOfYear(1).atStartOfDay(), now.plusMinutes(1), "هذه السنة")
            categoryFor(q) != null -> ledger.snapshot().let { sn -> categorySpend(categoryFor(q)!!, sn.cycleStart.atStartOfDay(), now.plusMinutes(1), "هذه الدورة (منذ الراتب)") }
            has(q, "مصاريفي في", "مشترياتي من", "في متجر", "من متجر") -> merchantSpend(question)
            has(q, "الشهر", "الدوره", "الدورة", "صرفت") -> ledger.snapshot().let { sn -> spentBetween("هذه الدورة (منذ الراتب ${sn.cycleStart.format(Fmt.date)})", sn.cycleStart.atStartOfDay(), sn.nextPayDate.atStartOfDay()) }
            else -> notUnderstood(q)
        }
    }

    private fun notUnderstood(q: String): AssistantReply {
        val samples = listOf(
            "كيف وضعي هذا الشهر؟", "انصحني", "كم صرفت اليوم؟", "وين راحت فلوسي؟", "كم صرفت على المطاعم؟",
            "وش أكثر متجر أتعامل معه؟", "قارن مصاريفي بالشهر الماضي", "كم أقدر أصرف يوميًا؟", "هل أقدر أشتري جهاز بـ 2500؟",
            "كم أدفع على الاشتراكات؟", "كيف أقلل الاشتراكات؟", "وش وضعي المالي بعد ستة أشهر؟",
        )
        // Closest examples by shared words, so the user gets a nudge instead of a fixed list.
        val words = q.split(Regex("\\s+")).filter { it.length >= 3 }.toSet()
        val ranked = samples.sortedByDescending { s -> f(s).split(Regex("\\s+")).count { w -> words.any { it.contains(w.take(4)) || w.contains(it.take(4)) } } }
        return AssistantReply("ما فهمت قصدك بالضبط 🙏 جرّب تسألني بطريقة ثانية، أو اختر واحد من هذي:", null, ranked.take(4))
    }

    private suspend fun greet(): AssistantReply {
        val s = ledger.snapshot()
        val b = s.budget
        val line = if (b != null && !b.isDeficit) "متبقي لك ${sar(b.freeToSpendMinor)} حتى الراتب، يعني تقريبًا ${sar(b.dailyBudgetMinor)} في اليوم."
        else "حاليًا ما فيه مبلغ حر للصرف قبل الراتب، خلنا نشوف وين نقدر نخفف."
        return AssistantReply("هلا والله! $line\nوش تحب نشوف؟", null, listOf("كيف وضعي هذا الشهر؟", "انصحني", "وين راحت فلوسي؟"))
    }

    /** "Talk about my plan": salary → spent → left, pace, biggest item and one concrete tip. */
    private suspend fun myPlan(today: LocalDate): AssistantReply {
        topic = "plan"; topicCats = null
        val s = ledger.snapshot()
        val b = s.budget ?: return noBalance()
        val total = java.time.temporal.ChronoUnit.DAYS.between(s.cycleStart, s.nextPayDate).coerceAtLeast(1)
        val passed = java.time.temporal.ChronoUnit.DAYS.between(s.cycleStart, today).plus(1).coerceIn(1, total)
        val names = categoryNames()
        val top = s.cycleSummary.byCategory.filterValues { it > 0 }.maxByOrNull { it.value }
        val text = buildString {
            s.salaryMinor?.let { append("راتبك ${sar(it)} نزل ${s.salaryDate?.format(Fmt.date) ?: s.cycleStart.format(Fmt.date)}.\n") }
            append("مرّ $passed يوم من $total يوم في الدورة، وصرفت فيها ${sar(s.cycleSummary.netExpenseMinor)}.\n")
            append("المتبقي للصرف حتى الراتب ${sar(b.freeToSpendMinor)} لمدة ${b.days} يوم، يعني ${sar(b.dailyBudgetMinor)} باليوم.\n")
            if (s.cashInMinor > 0) {
                val ideal = s.cashInMinor * passed / total
                append(
                    if (s.cashOutMinor > ideal) "\n⚠️ صرفك أسرع من المفروض: خرج ${sar(s.cashOutMinor)} والمتوقع لهذا الوقت تقريبًا ${sar(ideal)}."
                    else "\n👍 صرفك ماشي ضمن المعقول بالنسبة للأيام اللي مرت."
                )
            }
            top?.let { append("\nأكبر بند: «${names[it.key] ?: it.key}» بـ ${sar(it.value)}.") }
            if (b.isDeficit) append("\nفيه عجز متوقع ${sar(b.deficitMinor)} قبل الراتب، الأفضل توقف المصاريف غير الضرورية.")
            else if (b.dailyBudgetMinor < 5_000) append("\nميزانيتك اليومية ضيقة، حاول تخلي المشتريات الكبيرة لبعد الراتب.")
        }
        return AssistantReply(text, basis(s), listOf("انصحني", "ليش المتبقي كذا؟", "وين راحت فلوسي؟", "كيف أقلل الاشتراكات؟"))
    }

    private suspend fun explainRemaining(): AssistantReply {
        val s = ledger.snapshot()
        val b = s.budget ?: return noBalance()
        val text = buildString {
            append("طريقة الحساب ببساطة:\n")
            append("• دخل حسابك من الراتب: ${sar(s.cashInMinor)}\n")
            append("• وخرج منه: ${sar(s.cashOutMinor)}\n")
            s.carryOverMinor?.takeIf { it != 0L }?.let { append("• ومتبقي من الدورة اللي قبل: ${sar(it)}\n") }
            if (s.unpaidObligationsMinor > 0) append("• ومحجوز لالتزامات ما انسددت: ${sar(s.unpaidObligationsMinor)}\n")
            if (s.savingsReservedMinor > 0) append("• ومحجوز للادخار والطوارئ: ${sar(s.savingsReservedMinor)}\n")
            append("= يبقى لك ${sar(b.freeToSpendMinor)}، مقسومة على ${b.days} يوم = ${sar(b.dailyBudgetMinor)} باليوم.")
        }
        return AssistantReply(text, basis(s), listOf("وين راحت فلوسي؟", "انصحني"))
    }

    /** Concrete advice built from the user's own numbers. */
    private suspend fun advice(today: LocalDate): AssistantReply {
        topic = "advice"
        val s = ledger.snapshot()
        val names = categoryNames()
        val tips = mutableListOf<String>()
        val flexible = setOf("restaurants", "cafes", "shopping", "entertainment", "games", "clothing", "digital_subscriptions", "transport", "gifts", "personal_care")
        // Each flexible category this cycle vs its average over the last 3 full months.
        val from = today.withDayOfMonth(1).minusMonths(3).atStartOfDay()
        val avg = ledger.summary(from, today.withDayOfMonth(1).atStartOfDay()).byCategory.mapValues { it.value / 3 }
        val over = s.cycleSummary.byCategory.filterKeys { it in flexible }
            .map { (k, v) -> Triple(k, v, avg[k] ?: 0L) }.filter { it.third > 0 && it.second > it.third }
            .sortedByDescending { it.second - it.third }
        over.take(2).forEach { (k, v, a) -> tips += "«${names[k] ?: k}» هذي الدورة ${sar(v)} وهو أعلى من معدلك الشهري (${sar(a)}). لو رجعت لمعدلك توفر ${sar(v - a)}." }
        val inst = s.cycleSummary.byCategory["installments"] ?: 0L
        if (s.cashInMinor > 0 && inst * 100 / s.cashInMinor >= 35) tips += "الأقساط تاخذ ${inst * 100 / s.cashInMinor}% من دخلك. حاول ما تضيف أقساط جديدة (تابي/تمارا) لين تخلص الحالية."
        val subs = ledger.recurring().filter { it.intervalDays in 25..35 }
        if (subs.size >= 2) tips += "عندك ${subs.size} اشتراكات شهرية بمجموع ${sar(subs.sumOf { it.averageMinor })} بالشهر. راجعها وألغِ اللي ما تستخدمه."
        s.budget?.let { b ->
            if (b.isDeficit) tips += "فيه عجز متوقع ${sar(b.deficitMinor)} قبل الراتب: أجّل أي شراء غير ضروري."
            else if (s.todaySpentMinor > b.dailyBudgetMinor) tips += "صرفت اليوم ${sar(s.todaySpentMinor)} وهو أكثر من ميزانيتك اليومية (${sar(b.dailyBudgetMinor)}). خفف بكرة عشان تتوازن."
        }
        if (tips.isEmpty()) tips += "وضعك متوازن 👌 صرفك قريب من معدلك. لو تبي تدخر، حط مبلغ ادخار ثابت من «الميزانيات» وأنا أحسب ميزانيتك بعده."
        val text = "هذي نصايحي من أرقامك:\n" + tips.joinToString("\n") { "• $it" }
        topicCats = over.firstOrNull()?.first?.let { setOf(it) }
        return AssistantReply(text, "مقارنة هذه الدورة بمتوسط آخر 3 أشهر", listOfNotNull(
            over.firstOrNull()?.let { "كيف أقلل ${names[it.first] ?: it.first}؟" }, "كيف أقلل الاشتراكات؟", "كيف وضعي هذا الشهر؟",
        ))
    }

    private suspend fun reduceSubscriptions(): AssistantReply {
        topic = "subs"
        val today = LocalDate.now(RIYADH)
        val recurring = ledger.recurring().filter { it.intervalDays <= 35 || it.intervalDays >= 360 }
        val recent = ledger.ledgerSince(today.minusDays(90).atStartOfDay())
            .filter { it.category == "digital_subscriptions" && it.merchant != null && EffectRules.effect(it) == Effect.EXPENSE }
            .groupBy { it.merchant!! }.mapValues { (_, l) -> l.sumOf { it.amountMinor } / 3 }
        if (recurring.isEmpty() && recent.isEmpty()) return AssistantReply("ما لقيت اشتراكات متكررة في عملياتك. 👍", null)
        val lines = recurring.sortedByDescending { it.annualCostMinor }.map {
            "• ${it.label}: ${sar(it.averageMinor)} كل ${it.intervalDays} يوم ← لو ألغيته توفر ${sar(it.annualCostMinor)} بالسنة" + (if (it.priceChanged) " (السعر تغيّر مؤخرًا)" else "")
        }.toMutableList()
        recent.filterKeys { k -> recurring.none { f(it.label).contains(f(k).take(5)) } }.entries.sortedByDescending { it.value }.take(5)
            .forEach { (m, perMonth) -> lines += "• $m: حوالي ${sar(perMonth)} بالشهر (آخر 3 أشهر)" }
        val ai = (recurring.map { it.label } + recent.keys).filter { Regex("(?i)gpt|openai|claude|anthropic|gemini|cursor|lovable|copilot|midjourney|perplexity").containsMatchIn(it) }.distinct()
        val text = buildString {
            append("اشتراكاتك من الأغلى للأرخص:\n")
            append(lines.joinToString("\n"))
            append("\n\nاقتراحاتي:")
            append("\n• ابدأ بالأغلى اللي ما تستخدمه كل أسبوع.")
            if (ai.size >= 2) append("\n• عندك أكثر من أداة ذكاء اصطناعي (${ai.joinToString("، ")}). غالبًا وحدة تكفي.")
            append("\n• الاشتراك السنوي أرخص عادةً من الشهري للأشياء اللي تستخدمها دايم.")
            append("\n(الإلغاء يكون من التطبيق نفسه أو من Google Play، تِبيان ما يلغي شي بنفسه.)")
        }
        return AssistantReply(text, "اشتراكات متكررة + تصنيف الاشتراكات الرقمية في آخر 3 أشهر", listOf("انصحني", "كم أدفع على الاشتراكات؟", "كيف وضعي هذا الشهر؟"))
    }

    private suspend fun reduceCategory(cats: Set<String>, today: LocalDate): AssistantReply {
        topic = "category"; topicCats = cats
        val names = categoryNames()
        val title = cats.joinToString(" و") { names[it] ?: it }
        val from = today.minusDays(90).atStartOfDay()
        val txs = ledger.ledgerSince(from).filter { it.category in cats && EffectRules.effect(it) == Effect.EXPENSE }
        if (txs.isEmpty()) return AssistantReply("ما فيه مصاريف على «$title» في آخر 3 أشهر.", null)
        val perMonth = txs.sumOf { it.amountMinor + it.feesMinor } / 3
        val byShop = txs.groupBy { it.merchant ?: "بدون اسم" }.mapValues { (_, l) -> l.size to l.sumOf { it.amountMinor } }.entries.sortedByDescending { it.value.second }.take(3)
        val avgTicket = txs.sumOf { it.amountMinor } / txs.size
        val text = buildString {
            append("تصرف على «$title» حوالي ${sar(perMonth)} بالشهر (${txs.size / 3} مرة تقريبًا، متوسط المرة ${sar(avgTicket)}).\n")
            append("أكثر أماكن:\n")
            byShop.forEach { append("• ${it.key}: ${it.value.first} مرة بـ ${sar(it.value.second)}\n") }
            append("\nلو قللت المرات للنص توفر تقريبًا ${sar(perMonth / 2)} بالشهر، يعني ${sar(perMonth * 6)} بالسنة.")
            append("\nفكرة عملية: حدد عدد مرات بالأسبوع وحط الباقي ادخار من «الميزانيات».")
        }
        return AssistantReply(text, "آخر 3 أشهر", listOf("انصحني", "كيف وضعي هذا الشهر؟"))
    }

    // ------------------------------------------------------------------ tools

    private suspend fun spentBetween(label: String, from: LocalDateTime, to: LocalDateTime): AssistantReply {
        val s = ledger.summary(from, to)
        if (s.count == 0) return AssistantReply("لا توجد عمليات مسجلة $label.", "الفترة: $label")
        val top = s.byCategory.filterValues { it > 0 }.entries.sortedByDescending { it.value }.take(3)
        val names = categoryNames()
        val text = buildString {
            append("صرفت $label ${sar(s.netExpenseMinor)}")
            if (s.creditsMinor > 0) append(" (بعد خصم استردادات بقيمة ${sar(s.creditsMinor)})")
            append(".")
            if (s.incomeMinor > 0) append("\nالدخل في الفترة نفسها: ${sar(s.incomeMinor)}.")
            if (top.isNotEmpty()) {
                append("\nأعلى التصنيفات:")
                top.forEach { append("\n• ${names[it.key] ?: it.key}: ${sar(it.value)}") }
            }
        }
        return AssistantReply(text, "الفترة: $label • ${s.count} عملية مؤكدة • لا تشمل العمليات المرفوضة أو المعلقة أو التي تحتاج مراجعة")
    }

    private suspend fun whereDidItGo(): AssistantReply {
        val sn = ledger.snapshot()
        val s = ledger.summary(sn.cycleStart.atStartOfDay(), sn.nextPayDate.atStartOfDay())
        if (s.netExpenseMinor == 0L) return AssistantReply("لا توجد مصروفات مسجلة في هذه الدورة حتى الآن.", "هذه الدورة")
        val names = categoryNames()
        val sorted = s.byCategory.filterValues { it > 0 }.entries.sortedByDescending { it.value }
        val text = buildString {
            append("مجموع مصروفاتك منذ الراتب (${sn.cycleStart.format(Fmt.date)}) ${sar(s.netExpenseMinor)}، وتوزعت كالتالي:")
            sorted.take(6).forEach { e ->
                val pct = e.value * 100 / s.expenseMinor.coerceAtLeast(1)
                append("\n• ${names[e.key] ?: e.key}: ${sar(e.value)} (${Fmt.ltr("$pct%")})")
            }
            sorted.firstOrNull()?.let { append("\n\nأكبر بند هو «${names[it.key] ?: it.key}».") }
        }
        return AssistantReply(text, "هذه الدورة • ${s.count} عملية")
    }

    private suspend fun topMerchant(today: LocalDate): AssistantReply {
        val from = today.minusDays(90).atStartOfDay()
        val txs = ledger.ledgerSince(from).filter { EffectRules.effect(it) == Effect.EXPENSE && it.merchant != null }
        if (txs.isEmpty()) return AssistantReply("لا توجد مشتريات كافية لمعرفة ذلك.", "آخر 90 يومًا")
        val byCount = txs.groupBy { it.merchant!! }.mapValues { (_, v) -> v.size to v.sumOf { it.amountMinor + it.feesMinor } }
        val top = byCount.entries.sortedByDescending { it.value.first }.take(5)
        val text = buildString {
            append("أكثر المتاجر تعاملًا خلال آخر 90 يومًا:")
            top.forEach { append("\n• ${it.key}: ${it.value.first} عملية بمجموع ${sar(it.value.second)}") }
        }
        return AssistantReply(text, "آخر 90 يومًا • ${txs.size} عملية شراء")
    }

    private suspend fun compareMonths(today: LocalDate): AssistantReply {
        val thisStart = today.withDayOfMonth(1).atStartOfDay()
        val lastStart = thisStart.minusMonths(1)
        val dayN = today.dayOfMonth.toLong()
        // Fair comparison: same number of days in both months.
        val cur = ledger.summary(thisStart, thisStart.plusDays(dayN))
        val prevSame = ledger.summary(lastStart, lastStart.plusDays(dayN))
        val prevFull = ledger.summary(lastStart, thisStart)
        if (prevFull.count == 0) return AssistantReply("لا توجد بيانات للشهر الماضي للمقارنة.", null)
        val diff = cur.netExpenseMinor - prevSame.netExpenseMinor
        val names = categoryNames()
        val changes = (cur.byCategory.keys + prevSame.byCategory.keys).map { k -> k to ((cur.byCategory[k] ?: 0) - (prevSame.byCategory[k] ?: 0)) }
            .filter { it.second != 0L }.sortedByDescending { kotlin.math.abs(it.second) }.take(3)
        val text = buildString {
            append("خلال أول $dayN يومًا من هذا الشهر صرفت ${sar(cur.netExpenseMinor)}، مقابل ${sar(prevSame.netExpenseMinor)} في الفترة نفسها من الشهر الماضي")
            append(if (diff > 0) " (زيادة ${sar(diff)})." else if (diff < 0) " (انخفاض ${sar(-diff)})." else " (بدون تغيير).")
            append("\nإجمالي الشهر الماضي كاملًا: ${sar(prevFull.netExpenseMinor)}.")
            if (changes.isNotEmpty()) {
                append("\nأكبر الفروقات:")
                changes.forEach { (k, v) -> append("\n• ${names[k] ?: k}: ${if (v > 0) "+" else "−"}${sar(kotlin.math.abs(v))}") }
            }
        }
        return AssistantReply(text, "مقارنة $dayN يومًا بمثلها")
    }

    private suspend fun dailyBudget(): AssistantReply {
        topic = "daily"
        val s = ledger.snapshot()
        val b = s.budget ?: return noBalance()
        val text = if (b.isDeficit) {
            "يوجد عجز متوقع بقيمة ${sar(b.deficitMinor)} قبل الراتب القادم، لذلك لا توجد ميزانية حرة للصرف."
        } else {
            "ميزانيتك اليومية ${sar(b.dailyBudgetMinor)} لمدة ${b.days} يومًا حتى الراتب (${s.nextPayDate.format(Fmt.date)}).\nصرفت اليوم ${sar(s.todaySpentMinor)}، والمتبقي لليوم ${sar(b.remainingTodayMinor)}."
        }
        return AssistantReply(text, basis(s))
    }

    private suspend fun remaining(): AssistantReply {
        topic = "remaining"
        val s = ledger.snapshot()
        val b = s.budget ?: return noBalance()
        val text = "الرصيد السائل المؤكد ${sar(s.liquidMinor ?: 0)}.\nبعد حجز الالتزامات غير المسددة (${sar(s.unpaidObligationsMinor)}) والادخار والطوارئ (${sar(s.savingsReservedMinor)}) يبقى لك ${sar(b.freeToSpendMinor)} للصرف حتى ${s.nextPayDate.format(Fmt.date)}."
        return AssistantReply(text, basis(s))
    }

    private suspend fun canBuy(price: Long): AssistantReply {
        val s = ledger.snapshot()
        val b = s.budget ?: return noBalance()
        val after = b.freeToSpendMinor - price
        val newDaily = BudgetCalculator.compute(
            BudgetInput(s.liquidMinor!! - price, s.unpaidObligationsMinor, s.savingsReservedMinor, 0, 0, b.days, s.todaySpentMinor)
        )
        val text = buildString {
            append("سعر الشراء: ${sar(price)}\n")
            append("المبلغ الحر قبل الشراء: ${sar(b.freeToSpendMinor)}\nبعد الشراء: ${sar(after)}\n")
            append("الميزانية اليومية: ${sar(b.dailyBudgetMinor)} ← ${sar(newDaily.dailyBudgetMinor)}\n\n")
            append(
                when {
                    after < 0 -> "لا أنصح بالشراء الآن: سيُحدث عجزًا بقيمة ${sar(-after)} قبل الراتب أو يأكل من مبالغ الادخار والالتزامات. الأنسب بعد نزول الراتب (${s.nextPayDate.format(Fmt.date)})."
                    newDaily.dailyBudgetMinor < b.dailyBudgetMinor / 2 -> "الشراء ممكن، لكنه سيخفض ميزانيتك اليومية لأقل من النصف لبقية الدورة."
                    else -> "الشراء ممكن ضمن ميزانيتك الحالية دون المساس بالالتزامات أو الادخار."
                }
            )
            append("\n(هذه محاكاة فقط، ولم يُسجل أي شيء.)")
        }
        return AssistantReply(text, basis(s))
    }

    private suspend fun subscriptions(): AssistantReply {
        topic = "subs"
        val r = ledger.recurring().filter { it.intervalDays <= 31 || it.intervalDays == 365 }
        if (r.isEmpty()) return AssistantReply("لم أكتشف مدفوعات دورية متكررة كافية بعد. أحتاج إلى دفعتين متشابهتين على الأقل لنفس الجهة.", "آخر 14 شهرًا")
        val total = r.sumOf { it.annualCostMinor }
        val text = buildString {
            append("التكلفة السنوية التقديرية للمدفوعات الدورية: ${sar(total)}")
            r.take(8).forEach {
                append("\n• ${it.label}: ${sar(it.averageMinor)} كل ${it.intervalDays} يومًا")
                if (!it.confirmed) append(" (محتمل)")
                if (it.priceChanged) append(" — تغيّر السعر")
            }
        }
        return AssistantReply(text, "مبني على تكرار الدفعات لنفس الجهة • «محتمل» = دفعتان فقط", listOf("كيف أقللها؟", "انصحني"))
    }

    private suspend fun obligations(): AssistantReply {
        val s = ledger.snapshot()
        if (s.upcomingObligations.isEmpty()) return AssistantReply("لا توجد التزامات غير مسددة مسجلة لهذه الدورة. يمكنك إضافتها من «الميزانيات».", null)
        val text = buildString {
            append("الالتزامات القادمة غير المسددة:")
            s.upcomingObligations.take(8).forEach { (o, d) ->
                append("\n• ${o.name}: ${sar(o.installmentMinor)} — ${d.format(Fmt.date)}")
                o.remainingCount?.let { append(" (متبقي $it)") }
            }
            append("\nالمجموع قبل الراتب: ${sar(s.unpaidObligationsMinor)}")
        }
        return AssistantReply(text, "من قائمة الالتزامات المسجلة")
    }

    /**
     * "I want to keep X from the next salary": put X aside the day the salary lands, then show what the
     * month looks like without it (from the typical month), and where to cut if the usual surplus is smaller.
     */
    private suspend fun savingPlan(target: Long?, today: LocalDate): AssistantReply {
        topic = "saving"
        val s = ledger.snapshot()
        val f = ledger.forecast()
        if (target == null) return AssistantReply("كم تبي تحوّش؟ قل مثلًا «أبي أوفر 500 من الراتب الجاي».", null, listOf("أبي أوفر 500 من الراتب الجاي", "أبي أوفر 1000 بالشهر"))
        val goal = target
        val names = categoryNames()
        val text = buildString {
            val days = java.time.temporal.ChronoUnit.DAYS.between(today, s.nextPayDate)
            append("خطة توفير ${sar(goal)} من الراتب الجاي (بعد $days يوم، ${s.nextPayDate.format(Fmt.date)}):\n")
            append("1) يوم ينزل الراتب، حوّل ${sar(goal)} لحساب ثاني أو محفظة ادخار قبل أي صرف.\n")
            if (f != null && f.monthlyIncomeMinor > 0) {
                val left = f.monthlyIncomeMinor - f.monthlyExpenseMinor
                val afterSaving = f.monthlyIncomeMinor - goal
                append("2) دخلك المعتاد ${sar(f.monthlyIncomeMinor)} وصرفك المعتاد ${sar(f.monthlyExpenseMinor)}.")
                append(" بعد ما تحوّش يبقى لك ${sar(afterSaving)}، يعني تقريبًا ${sar(afterSaving / 30)} باليوم.\n")
                if (left >= goal) append("3) هذا يمشي مع صرفك المعتاد بدون ما تغيّر شي 👍")
                else {
                    val need = goal - left.coerceAtLeast(0)
                    append("3) صرفك المعتاد ما يخلي ${sar(goal)}، تحتاج تخفف ${sar(need)}. اقتراحي:")
                    val from = today.minusMonths(3).atStartOfDay()
                    val flexible = setOf("restaurants", "cafes", "shopping", "entertainment", "games", "clothing", "digital_subscriptions", "transport", "gifts", "personal_care", "delivery")
                    val avg = ledger.summary(from, today.plusDays(1).atStartOfDay()).byCategory.filterKeys { it in flexible }
                        .mapValues { it.value / 3 }.filterValues { it > 0 }.entries.sortedByDescending { it.value }
                    var rest = need
                    for (e in avg) {
                        if (rest <= 0) break
                        val cut = minOf(e.value * 40 / 100, rest)
                        if (cut > 0) { append("\n• ${names[e.key] ?: e.key}: خفّف ${sar(cut)} (معدلك ${sar(e.value)} بالشهر)"); rest -= cut }
                    }
                    if (rest > 0) append("\n• الباقي ${sar(rest)} صعب توفيره من المصروفات المرنة وحدها، فكّر تقسم الهدف على راتبين.")
                }
            } else append("2) أحتاج رواتب مسجلة لشهرين عشان أحسب لك كم يبقى بعد الادخار.")
            append("\n\nتقدر تضيفه هدف في صفحة «الميزانيات» عشان تتابع تقدّمك.")
        }
        return AssistantReply(text, "الشهر المعتاد من آخر رواتبك", listOf("انصحني", "كيف أقلل الاشتراكات؟", "كيف وضعي هذا الشهر؟"))
    }

    /** Everything the model may use when the engine did not understand the question. */
    suspend fun factsForModel(): String {
        val s = ledger.snapshot()
        val names = categoryNames()
        val f = ledger.forecast()
        return buildString {
            s.salaryMinor?.let { append("الراتب: ${sar(it)}.\n") }
            s.budget?.let { append("المتبقي للصرف حتى الراتب: ${sar(it.freeToSpendMinor)} لمدة ${it.days} يوم، يعني ${sar(it.dailyBudgetMinor)} باليوم.\n") }
            append("صرف هذه الدورة: ${sar(s.cycleSummary.netExpenseMinor)}. صرف اليوم: ${sar(s.todaySpentMinor)}.\n")
            val top = s.cycleSummary.byCategory.filterValues { it > 0 }.entries.sortedByDescending { it.value }.take(5)
            if (top.isNotEmpty()) append("أكبر البنود: " + top.joinToString("، ") { "«${names[it.key] ?: it.key}» ${sar(it.value)}" } + ".\n")
            f?.let { append("الشهر المعتاد: دخل ${sar(it.monthlyIncomeMinor)}، صرف ${sar(it.monthlyExpenseMinor)}.\n") }
        }
    }

    private suspend fun forecast(question: String, today: LocalDate): AssistantReply {
        val months = Regex("\\d+").find(TextNormalizer.normalize(question))?.value?.toIntOrNull()
            ?: when { question.contains("سنة") || question.contains("سنه") -> 12; question.contains("ستة") || question.contains("سته") -> 6; question.contains("ثلاث") -> 3; else -> 6 }
        val snap = ledger.snapshot()
        val start = today.withDayOfMonth(1).minusMonths(3).atStartOfDay()
        val nets = (0 until 3).map { i -> ledger.summary(start.plusMonths(i.toLong()), start.plusMonths(i + 1L)).netCashFlowMinor }
        if (snap.liquidMinor == null || nets.all { it == 0L }) return AssistantReply("لا تتوفر بيانات كافية للتوقع: أحتاج إلى رصيد مؤكد وثلاثة أشهر من العمليات.", null)
        val avg = nets.sum() / 3
        val spread = (nets.max() - nets.min()) / 2
        fun proj(m: Long) = snap.liquidMinor + m * months
        val text = "توقع تقريبي بعد $months أشهر (وليس نتيجة مضمونة):\n• متحفظ: ${sar(proj(avg - spread))}\n• متوقع: ${sar(proj(avg))}\n• متفائل: ${sar(proj(avg + spread))}\n\nالافتراض: يستمر صافي تدفقك الشهري قريبًا من متوسط آخر 3 أشهر (${sar(avg)})، والنطاق مبني على تذبذبه بين الأشهر."
        return AssistantReply(text, "رصيد مؤكد حالي + صافي تدفق آخر 3 أشهر كاملة")
    }

    private suspend fun categorySpend(cats: Set<String>, from: LocalDateTime, to: LocalDateTime, label: String): AssistantReply {
        topic = "category"; topicCats = cats
        val txs = ledger.ledgerSince(from).filter { it.occurredAt < to && it.category in cats }
        val s = Summaries.summarize(txs, from, to)
        val names = categoryNames()
        val title = cats.joinToString(" و") { names[it] ?: it }
        return AssistantReply("صرفت على $title $label ${sar(s.netExpenseMinor)} في ${s.count} عملية.", "$label • تصنيف: $title", listOf("كيف أقللها؟", "انصحني"))
    }

    private suspend fun merchantSpend(question: String): AssistantReply {
        val name = question.substringAfter("في ", "").substringAfter("من ", "").trim().trimEnd('؟', '?').ifBlank { return AssistantReply("اكتب اسم المتجر، مثل: مصاريفي في جرير", null) }
        val from = LocalDate.now(RIYADH).minusYears(1).atStartOfDay()
        val txs = ledger.ledgerSince(from).filter { it.merchant?.contains(name, ignoreCase = true) == true }
        val s = Summaries.summarize(txs, from, LocalDateTime.now(RIYADH).plusMinutes(1))
        if (txs.isEmpty()) return AssistantReply("لا توجد عمليات لمتجر يحتوي اسمه على «$name» خلال السنة.", null)
        return AssistantReply("مصروفاتك في «$name» خلال آخر 12 شهرًا: ${sar(s.netExpenseMinor)} في ${txs.size} عملية.", "آخر 12 شهرًا")
    }

    private fun categoryFor(q: String): Set<String>? {
        val map = listOf(
            listOf("مطاعم", "المطاعم", "اكل", "أكل") to setOf("restaurants"),
            listOf("قهوه", "قهوة", "مقاهي", "كوفي") to setOf("cafes"),
            listOf("السياره", "السيارة", "سيارتي") to setOf("fuel", "car_maintenance", "insurance"),
            listOf("بنزين", "وقود") to setOf("fuel"),
            listOf("بقاله", "بقالة", "مقاضي", "تموينات") to setOf("grocery"),
            listOf("حلاق", "صالون", "العنايه", "العناية") to setOf("personal_care"),
            listOf("تسوق", "مشتريات") to setOf("shopping", "clothing"),
            listOf("العاب", "ألعاب", "قيمنق") to setOf("games"),
            listOf("سفر") to setOf("travel"),
            listOf("صحه", "صحة", "صيدليه", "صيدلية") to setOf("health"),
            listOf("فواتير") to setOf("electricity", "water", "internet", "telecom"),
            listOf("حوالات") to setOf("transfers"),
        )
        return map.firstOrNull { (k, _) -> k.any { q.contains(f(it)) } }?.second
    }

    private suspend fun categoryNames() = db.categories().all().associate { it.id to it.nameAr }

    private fun noBalance() = AssistantReply(
        "ما عندي للحين راتب أو رصيد أحسب منه. انتظر رسالة الراتب، أو اكتب رصيدك مرة وحدة من الرئيسية.",
        null,
    )

    private fun basis(s: app.tibyan.data.Snapshot) =
        "الأرصدة المؤكدة من ${s.liquidAccounts} حساب • الدورة حتى ${s.nextPayDate.format(Fmt.date)}"
}
