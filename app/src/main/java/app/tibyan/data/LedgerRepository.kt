package app.tibyan.data

import androidx.room.withTransaction
import app.tibyan.data.db.AccountEntity
import app.tibyan.data.db.AccountKind
import app.tibyan.data.db.AuditEntity
import app.tibyan.data.db.MerchantRuleEntity
import app.tibyan.data.db.ObligationEntity
import app.tibyan.data.db.TibyanDatabase
import app.tibyan.data.db.TransactionEntity
import app.tibyan.data.db.owners
import app.tibyan.engine.accounting.BudgetCalculator
import app.tibyan.engine.accounting.BudgetInput
import app.tibyan.engine.accounting.BudgetResult
import app.tibyan.engine.accounting.Deduplicator
import app.tibyan.engine.accounting.EffectRules
import app.tibyan.engine.accounting.LedgerTx
import app.tibyan.engine.accounting.PeriodSummary
import app.tibyan.engine.accounting.RecurringDetector
import app.tibyan.engine.accounting.RecurringPattern
import app.tibyan.engine.accounting.SalaryCycle
import app.tibyan.engine.accounting.SalaryCycleConfig
import app.tibyan.engine.accounting.Summaries
import app.tibyan.engine.sms.TxStatus
import app.tibyan.engine.sms.TxType
import java.time.LocalDate
import java.time.LocalDateTime
import javax.inject.Inject
import javax.inject.Singleton

fun TransactionEntity.toLedger() = LedgerTx(
    id = id, accountId = accountId, type = runCatching { TxType.valueOf(type) }.getOrDefault(TxType.UNKNOWN),
    status = runCatching { TxStatus.valueOf(status) }.getOrDefault(TxStatus.COMPLETED),
    amountMinor = amountMinor, feesMinor = feesMinor, occurredAt = occurredAt.toLdt(), merchant = merchant ?: beneficiary,
    reference = reference, cardLast4 = cardLast4, category = category, linkedToId = linkedToId,
    // Unresolved review items are not counted until the user confirms them.
    excluded = excluded || needsReview,
)

data class Snapshot(
    val today: LocalDate,
    val liquidMinor: Long?,
    val liquidAccounts: Int,
    val budget: BudgetResult?,
    val nextPayDate: LocalDate,
    val cycleStart: LocalDate,
    val todaySpentMinor: Long,
    val monthSummary: PeriodSummary,
    val cycleSummary: PeriodSummary,
    val unpaidObligationsMinor: Long,
    val upcomingObligations: List<Pair<ObligationEntity, LocalDate>>,
    val savingsReservedMinor: Long,
    /** Accounts whose balance is counted in [liquidMinor]. */
    val countedAccounts: List<AccountEntity> = emptyList(),
    /** Accounts with a reported balance that is NOT counted, with the reason. */
    val uncountedAccounts: List<Pair<AccountEntity, String>> = emptyList(),
    /** Main card in effect (null = all cards). */
    val primaryCard: String? = null,
    val mode: String = "salary",
    val salaryMinor: Long? = null,
    val salaryDate: LocalDate? = null,
    val cashInMinor: Long = 0,
    val cashOutMinor: Long = 0,
    /** Account id -> current running balance (confirmed balance + movements since). */
    val runningBalances: Map<Long, Long> = emptyMap(),
    /** Money left from before this cycle's salary (known once a balance was typed). */
    val carryOverMinor: Long? = null,
    val anchored: Boolean = false,
    /** The starting balance came from a bank message (no typing needed). */
    val anchorFromSms: Boolean = false,
)

@Singleton
class LedgerRepository @Inject constructor(
    private val db: TibyanDatabase,
    private val settings: SettingsRepository,
) {
    suspend fun categorize(merchant: String?, type: TxType): String? {
        if (merchant != null) {
            db.rules().byKey(Categories.merchantKey(merchant))?.let { return purchaseSafe(it.category, type) }
        }
        // With a main card, the credit card's own purchases are not shown, so its repayment is where that
        // money appears: it gets its own category and counts as spending.
        if (type == TxType.CREDIT_CARD_PAYMENT && settings.current().primaryCard != null) return "credit_card"
        return Categories.guess(merchant, type)
    }

    /** A card purchase (mada/visa at a shop) is never "transfers to people", whatever a rule says. */
    private fun purchaseSafe(category: String, type: TxType) = if (category == "transfers" && type.isPurchase) "shopping" else category

    /** Books a transaction after de-duplication. Duplicates are kept (excluded) for the audit trail. */
    suspend fun book(tx: TransactionEntity): Deduplicator.Decision = db.withTransaction {
        val recent = db.transactions().since(tx.occurredAt - 130L * 24 * 3600 * 1000)
        val decision = Deduplicator.decide(tx.toLedger().copy(id = -1, excluded = false), recent.map { it.toLedger().copy(excluded = it.excluded) })
        when (decision) {
            is Deduplicator.Decision.Duplicate -> {
                db.transactions().insert(tx.copy(excluded = true, linkedToId = decision.existingId, needsReview = false, reviewReasons = "duplicate:${decision.reason}"))
            }
            is Deduplicator.Decision.CompletesPending -> {
                val id = db.transactions().insert(tx)
                db.transactions().byId(decision.pendingId)?.let { p ->
                    db.transactions().update(p.copy(excluded = true, linkedToId = id, updatedAt = now()))
                    audit(p.id, "superseded_by", null, id.toString(), "system")
                }
            }
            is Deduplicator.Decision.Cancels -> {
                val id = db.transactions().insert(tx.copy(linkedToId = decision.purchaseId))
                audit(decision.purchaseId, "cancelled_by", null, id.toString(), "system")
            }
            Deduplicator.Decision.New -> {
                db.transactions().insert(tx)
                linkObligation(tx)
            }
        }
        decision
    }

    private suspend fun linkObligation(tx: TransactionEntity) {
        if (tx.needsReview || tx.excluded) return
        val type = runCatching { TxType.valueOf(tx.type) }.getOrNull() ?: return
        if (EffectRules.effect(tx.toLedger()) != app.tibyan.engine.accounting.Effect.EXPENSE) return
        val text = listOfNotNull(tx.merchant, tx.beneficiary).joinToString(" ").lowercase()
        if (text.isBlank() && type != TxType.INSTALLMENT) return
        val ob = db.planning().activeObligations().firstOrNull { o ->
            val kw = o.matchKeyword?.lowercase()?.takeIf { it.isNotBlank() } ?: return@firstOrNull false
            text.contains(kw) && kotlin.math.abs(o.installmentMinor - tx.amountMinor) <= o.installmentMinor / 10
        } ?: return
        db.planning().upsertObligation(
            ob.copy(
                paidMinor = ob.paidMinor + tx.amountMinor,
                lastPaidAt = tx.occurredAt,
                remainingCount = ob.remainingCount?.let { (it - 1).coerceAtLeast(0) },
            )
        )
    }

    /** Applies a user edit, writes the audit log and, when the category changes, learns a merchant rule. */
    suspend fun edit(old: TransactionEntity, new: TransactionEntity, learn: Boolean = true) = db.withTransaction {
        val updated = new.copy(updatedAt = now(), needsReview = false, manual = true)
        db.transactions().update(updated)
        fun d(field: String, a: Any?, b: Any?) = if (a != b) Triple(field, a?.toString(), b?.toString()) else null
        listOfNotNull(
            d("amount", old.amountMinor, new.amountMinor), d("type", old.type, new.type), d("status", old.status, new.status),
            d("merchant", old.merchant, new.merchant), d("category", old.category, new.category),
            d("account", old.accountId, new.accountId), d("occurredAt", old.occurredAt, new.occurredAt),
            d("excluded", old.excluded, new.excluded), d("note", old.note, new.note),
        ).forEach { (f, a, b) -> audit(old.id, f, a, b, "user") }
        if (learn && new.category != null && new.category != old.category && new.merchant != null) {
            val key = Categories.merchantKey(new.merchant)
            val existing = db.rules().byKey(key)
            db.rules().upsert(
                MerchantRuleEntity(id = existing?.id ?: 0, merchantKey = key, displayName = new.merchant, category = new.category)
            )
            applyRule(key, new.category)
        }
    }

    /** Applies one learned rule to every automatic transaction of that merchant (all branches). */
    private suspend fun applyRule(key: String, category: String) {
        db.transactions().all()
            .filter { !it.manual && it.merchant != null && Categories.merchantKey(it.merchant) == key && it.category != category }
            .forEach { t ->
                val c = purchaseSafe(category, runCatching { TxType.valueOf(t.type) }.getOrDefault(TxType.UNKNOWN))
                if (c != t.category) db.transactions().update(t.copy(category = c, updatedAt = now()))
            }
    }

    /** Distinct merchants of counted expenses that are still uncategorised / "other", most frequent first. */
    suspend fun unclassifiedMerchants(): List<Pair<String, Int>> =
        db.transactions().all()
            // Only real spending: wallet top-ups and internal moves have no category by design.
            .filter { !it.excluded && it.merchant != null && (it.category == null || it.category == "other") && EffectRules.effect(it.toLedger().copy(excluded = false)) == app.tibyan.engine.accounting.Effect.EXPENSE }
            .groupBy { Categories.merchantKey(it.merchant!!) }
            .map { (_, v) -> v.first().merchant!!.replace(Regex("[\\s#-]*\\d+$"), "").trim() to v.size }
            .sortedByDescending { it.second }

    data class RuleImport(val applied: Int, val unknownCategory: List<String>, val skipped: Int)

    /**
     * Imports lines like "PANDA => grocery", "OPENAI | الاشتراكات الرقمية" or "جرير: shopping".
     * Category may be the id or the Arabic/English name. Each becomes an editable learned rule.
     */
    suspend fun importRules(text: String): RuleImport = db.withTransaction {
        val cats = db.categories().all().filter { it.mergedInto == null }
        fun norm(x: String) = app.tibyan.engine.sms.TextNormalizer.fold(x).trim()
        val byName = cats.flatMap { c -> listOf(c.id to c.id, c.nameAr to c.id, c.nameEn to c.id) }.associate { norm(it.first) to it.second }
        var applied = 0; var skipped = 0
        val unknown = mutableListOf<String>()
        for (raw in text.lines()) {
            val line = raw.trim().trimStart('-', '•', '*').trim()
            val parts = line.split("=>", "|", "\t", ":", "←", "->").map { it.trim() }.filter { it.isNotEmpty() }
            if (parts.size < 2) { if (line.isNotEmpty()) skipped++; continue }
            val merchant = parts.first()
            val catId = byName[norm(parts.last())] ?: run { unknown += parts.last(); null } ?: continue
            val key = Categories.merchantKey(merchant)
            if (key.isEmpty()) { skipped++; continue }
            val existing = db.rules().byKey(key)
            db.rules().upsert(MerchantRuleEntity(id = existing?.id ?: 0, merchantKey = key, displayName = merchant, category = catId))
            applyRule(key, catId)
            applied++
        }
        RuleImport(applied, unknown.distinct(), skipped)
    }

    suspend fun confirm(tx: TransactionEntity) {
        db.transactions().update(tx.copy(needsReview = false, updatedAt = now()))
        audit(tx.id, "confirmed", null, "true", "user")
        linkObligation(tx.copy(needsReview = false))
    }

    suspend fun addManual(tx: TransactionEntity) {
        val id = db.transactions().insert(tx.copy(manual = true, confidence = 1.0))
        audit(id, "created", null, "manual", "user")
    }

    private suspend fun audit(txId: Long, field: String, old: String?, new: String?, actor: String) =
        db.audit().insert(AuditEntity(transactionId = txId, field = field, oldValue = old, newValue = new, actor = actor))

    /**
     * One-step "my balance now is X": picks the main current account (the main card's bank, else the most
     * used bank account), folds that bank's other current accounts into it so salary and spending land in
     * one place, and records X as a confirmed balance at this moment. Credit cards/BNPL are untouched.
     */
    suspend fun setCurrentBalance(minor: Long): AccountEntity = db.withTransaction {
        val usage = db.transactions().all().groupingBy { it.accountId }.eachCount()
        val current = db.accounts().all().filter { it.mergedIntoId == null && it.kind == AccountKind.BANK }
        val card = settings.current().primaryCard
        val ownerInst = card?.let { c -> db.transactions().cardUsage().owners().firstOrNull { it.last4 == c }?.institutionId }
        val inst = ownerInst ?: current.groupBy { it.institutionId }.maxByOrNull { (_, l) -> l.sumOf { usage[it.id] ?: 0 } }?.key
            ?: error("no bank account")
        // Accounts of other cards (their own card number) are never folded into the main account.
        val bank = current.filter { it.institutionId == inst && (it.cardLast4 == null || card == null || it.cardLast4 == card) }
        val target = bank.maxBy { (if (card != null && it.cardLast4 == card) 1_000_000 else 0) + (usage[it.id] ?: 0) }
        bank.filter { it.id != target.id }.forEach { mergeAccounts(it, target) }
        // The typed balance already reflects every message received so far (some carry a clock slightly ahead).
        val at = maxOf(System.currentTimeMillis(), db.transactions().all().maxOfOrNull { it.occurredAt } ?: 0L)
        settings.update { it.copy(anchorBalanceMinor = minor, anchorAt = at) }
        val updated = target.copy(
            name = if (bank.size > 1) target.institutionName else target.name, confirmed = true, hidden = false,
            reportedBalanceMinor = minor, reportedBalanceAt = System.currentTimeMillis(), balanceType = "MANUAL",
        )
        db.accounts().update(updated)
        updated
    }

    suspend fun primaryCard(): String? = settings.current().primaryCard

    suspend fun mergeAccounts(from: AccountEntity, into: AccountEntity) = db.withTransaction {
        db.transactions().reassignAccount(from.id, into.id)
        db.accounts().update(from.copy(mergedIntoId = into.id))
    }

    // ------------------------------------------------------------------ analytics

    fun cycleConfig(s: AppSettings) = SalaryCycleConfig(s.payDay, s.shiftWeekendEarlier)

    /**
     * What counts when a main card is chosen: transactions made with that card, plus card-less transactions
     * (transfers, installments, bills) on the card's own account. Other cards never count, even when they
     * belong to the same bank account.
     */
    /**
     * The main ACCOUNT chosen through its card. In scope: everything booked on that bank's current
     * account(s) (debit purchases, salary, transfers, installments, bills) plus repayments of that bank's
     * credit cards (money leaving the current account). Credit-card purchases and other banks/wallets are out.
     */
    data class Scope(val card: String?, val accountIds: Set<Long>, val creditIds: Set<Long> = emptySet()) {
        val all get() = card == null
        fun includes(t: TransactionEntity) = all ||
            // On the main account, but never purchases made with another card.
            (t.accountId != null && t.accountId in accountIds && (t.cardLast4 == null || t.cardLast4 == card || t.type == "CREDIT_CARD_PAYMENT")) ||
            (t.accountId != null && t.accountId in creditIds && (t.type == "CREDIT_CARD_PAYMENT" || (t.type == "INTERNAL_TRANSFER" && t.merchant == null)))
    }

    suspend fun scope(): Scope {
        val card = settings.current().primaryCard ?: return Scope(null, emptySet())
        val owner = db.transactions().cardUsage().owners().firstOrNull { it.last4 == card }?.institutionId
        val accts = db.accounts().all().filter { owner == null || it.institutionId == owner }
        val current = accts.filter { it.kind == AccountKind.BANK || it.kind == AccountKind.WALLET || it.kind == AccountKind.CASH }
        // Same bank, but another card's own account (it has its card number) is never part of the main card.
        val ids = if (owner != null) current.filter { it.cardLast4 == null || it.cardLast4 == card }.map { it.id }.toSet()
        else accts.filter { it.cardLast4 == card }.flatMap { listOfNotNull(it.id, it.mergedIntoId) }.toSet()
        val credit = accts.filter { it.kind == AccountKind.CREDIT_CARD }.map { it.id }.toSet()
        return Scope(card, ids, credit)
    }

    /**
     * Cash effect of one row on the main account (or, with no main account, on all the user's accounts):
     * + money in, − money out, 0 not this account's money.
     */
    fun flow(t: TransactionEntity, sc: Scope, creditIdsAll: Set<Long>): Long {
        if (sc.all) return cashEffect(t.toLedger(), creditIdsAll)
        if (t.excluded || t.needsReview || t.status != "COMPLETED" || !sc.includes(t)) return 0
        val amt = t.amountMinor
        if (t.accountId != null && t.accountId in sc.accountIds) return when (t.type) {
            "SALARY", "DEPOSIT", "TRANSFER_IN", "CASH_DEPOSIT", "REFUND", "REVERSAL" -> amt
            "INTERNAL_TRANSFER" -> when {
                t.reviewReasons.contains("own_in") -> amt          // arrived from another of the user's accounts/wallets
                t.reviewReasons.contains("own_out") -> -amt
                t.cardLast4 != null -> -amt                        // wallet top-up paid with this account's card
                else -> 0                                          // between sub-accounts of the same current account
            }
            "BALANCE_ONLY", "UNKNOWN" -> 0
            else -> -(amt + t.feesMinor)                           // purchases, transfers out, bills, installments, fees, repayments, ATM
        }
        if (t.accountId != null && t.accountId in sc.creditIds) return when {
            t.type == "CREDIT_CARD_PAYMENT" -> -amt                 // repayment leaves the current account
            t.type == "INTERNAL_TRANSFER" && t.merchant == null -> amt   // «تحويل من بطاقة … الى حساب»
            else -> 0
        }
        return 0
    }

    private suspend fun scopedSince(fromMillis: Long): List<TransactionEntity> {
        val sc = scope()
        return db.transactions().since(fromMillis).filter(sc::includes)
    }

    suspend fun snapshot(now: LocalDateTime = LocalDateTime.now(RIYADH)): Snapshot {
        val s = settings.current()
        val cfg = cycleConfig(s)
        val today = now.toLocalDate()
        val sc = scope()
        val all = scopedSince(today.minusMonths(14).atStartOfDay().toMillis()).map { it.toLedger() }
        // The salary and the cash it pays for are never filtered by the main card: card repayments, transfers
        // and installments all leave the salary account whatever card number they mention.
        val allCashRows = db.transactions().since(today.minusMonths(14).atStartOfDay().toMillis())
        val allCash = allCashRows.map { it.toLedger() }
        // The cycle starts on the day the salary actually arrived (early or late), else on the configured pay day.
        val thisPay = SalaryCycle.payDateFor(today.year, today.monthValue, cfg)
        val early = if (!today.isBefore(thisPay.minusDays(7))) findSalary(allCash, thisPay.minusDays(7), today) else null
        val salary: LedgerTx?
        val cycleStart: LocalDate
        val nextPay: LocalDate
        if (early != null) {
            salary = early
            cycleStart = early.occurredAt.toLocalDate()
            val n = thisPay.plusMonths(1)
            nextPay = SalaryCycle.payDateFor(n.year, n.monthValue, cfg)
        } else {
            val expected = SalaryCycle.currentCycleStart(today, cfg)
            salary = findSalary(allCash, expected.minusDays(7), expected.plusDays(10))
            cycleStart = salary?.occurredAt?.toLocalDate() ?: expected
            nextPay = if (today.isBefore(thisPay)) thisPay else SalaryCycle.payDateFor(thisPay.plusMonths(1).year, thisPay.plusMonths(1).monthValue, cfg)
        }

        val accounts = db.accounts().all().filter { it.mergedIntoId == null && !it.hidden && (sc.all || it.id in sc.accountIds) }
        // Only balances the user has confirmed count as spendable money. Auto-discovered accounts may be
        // duplicates, closed accounts, credit limits or financing figures, so they never inflate the budget.
        val withBalance = accounts.filter { it.reportedBalanceMinor != null }
        val uncounted = mutableListOf<Pair<AccountEntity, String>>()
        val liquidAccounts = withBalance.filter { a ->
            val reason = when {
                a.kind !in listOf(AccountKind.BANK, AccountKind.WALLET, AccountKind.CASH) -> "ليس مالًا سائلًا (${a.kind.name})"
                a.balanceType == "CREDIT_AVAILABLE" -> "حد ائتماني أو تمويل وليس رصيدًا"
                !a.confirmed -> "حساب مكتشف لم تؤكده بعد"
                else -> null
            }
            if (reason != null) uncounted += a to reason
            reason == null
        }
        // Running balance: the confirmed (or SMS-reported) balance plus every booked movement after it.
        val sinceMin = liquidAccounts.mapNotNull { it.reportedBalanceAt }.minOrNull() ?: 0L
        val later = if (liquidAccounts.isEmpty()) emptyList() else db.transactions().since(sinceMin)
        val running = liquidAccounts.associate { a -> a.id to runningBalance(a, later) }
        val liquid = if (liquidAccounts.isEmpty()) null else running.values.sum()

        val todaySummary = Summaries.summarize(all, today.atStartOfDay(), today.plusDays(1).atStartOfDay())
        val month = Summaries.summarize(all, today.withDayOfMonth(1).atStartOfDay(), today.withDayOfMonth(1).plusMonths(1).atStartOfDay())
        val cycle = Summaries.summarize(all, cycleStart.atStartOfDay(), nextPay.atStartOfDay())

        val obligations = db.planning().activeObligations()
        val upcoming = obligations.mapNotNull { o ->
            val due = o.dueDay?.let { nextDue(today, it) } ?: return@mapNotNull null
            val paidThisCycle = o.lastPaidAt?.let { !it.toLdt().toLocalDate().isBefore(cycleStart) } ?: false
            if (paidThisCycle) null else o to due
        }.sortedBy { it.second }
        val unpaid = upcoming.filter { it.second.isBefore(nextPay) || it.second == nextPay }.sumOf { it.first.installmentMinor }
        val days = SalaryCycle.daysRemaining(today, nextPay)
        // One method: if the user typed a balance once, remaining = that balance + every cash movement since
        // (same cash rules as the salary view). Otherwise, until then, this cycle's salary cash.
        val creditIdsAll = creditAccountIds()
        // The starting point is the newest of: a balance the user typed, or the balance the bank itself reported
        // in a message about the main account (only when that account is the bank's single current account,
        // so the figure is unambiguous). Every cash movement after that point is then added or subtracted.
        val smsAnchor: Pair<Long, Long>? = if (sc.all) null else db.accounts().all()
            .filter { it.id in sc.accountIds && it.mergedIntoId == null && it.kind == AccountKind.BANK }
            .singleOrNull()?.takeIf { it.reportedBalanceMinor != null && it.reportedBalanceAt != null && it.balanceType != "CREDIT_AVAILABLE" }
            ?.let { it.reportedBalanceMinor!! to it.reportedBalanceAt!! }
        val manualAnchor = if (s.anchorBalanceMinor != null && s.anchorAt != null) s.anchorBalanceMinor to s.anchorAt else null
        val anchor = listOfNotNull(smsAnchor, manualAnchor).maxByOrNull { it.second }
        val anchorFromSms = anchor != null && anchor === smsAnchor
        val anchored: Long? = anchor?.let { (bal, at) -> bal + allCashRows.filter { it.occurredAt > at }.sumOf { flow(it, sc, creditIdsAll) } }
        val liquidNow = anchored ?: liquid
        val useSalary = liquidNow == null
        // Salary mode is a cash view: what came in since the salary minus what actually left the user's
        // bank/wallet accounts. Credit-card/BNPL purchases are debt (counted when the card is repaid);
        // card repayments are cash leaving the salary.
        val creditIds = db.accounts().all().filter { it.kind == AccountKind.CREDIT_CARD || it.kind == AccountKind.BNPL }.map { it.id }.toSet()
        val inCycle = allCashRows.filter { val d = it.occurredAt.toLdt().toLocalDate(); !d.isBefore(cycleStart) && d.isBefore(nextPay) }
        var cashIn = 0L; var cashOut = 0L
        for (t in inCycle) {
            val c = flow(t, sc, creditIds)
            // Refunds/reversals reduce what went out; they are not income.
            val isCredit = t.type == "REFUND" || t.type == "REVERSAL"
            if (c > 0 && !isCredit) cashIn += c else cashOut -= c
        }
        val base: Long? = if (useSalary) (if (cashIn > 0) cashIn - cashOut else null) else liquidNow
        val budget = base?.let {
            BudgetCalculator.compute(
                BudgetInput(it, unpaid, s.savingsReserveMinor, s.emergencyReserveMinor, 0, days, todaySummary.netExpenseMinor)
            )
        }
        return Snapshot(
            today, liquidNow, liquidAccounts.size, budget, nextPay, cycleStart, todaySummary.netExpenseMinor, month, cycle, unpaid, upcoming,
            s.savingsReserveMinor + s.emergencyReserveMinor, liquidAccounts, uncounted, sc.card,
            mode = if (useSalary) "salary" else "balance", salaryMinor = salary?.amountMinor, salaryDate = salary?.occurredAt?.toLocalDate(),
            cashInMinor = cashIn, cashOutMinor = cashOut, runningBalances = running,
            carryOverMinor = liquidNow?.let { it - (cashIn - cashOut) }, anchored = anchored != null, anchorFromSms = anchorFromSms,
        )
    }

    /** Salary cash view: + money into the user's bank/wallet accounts, − money out, 0 not cash. */
    fun cashEffect(t: LedgerTx, creditIds: Set<Long>): Long {
        val onCredit = t.accountId in creditIds
        return when (app.tibyan.engine.accounting.EffectRules.effect(t)) {
            app.tibyan.engine.accounting.Effect.INCOME -> if (!onCredit) t.amountMinor else 0
            app.tibyan.engine.accounting.Effect.EXPENSE -> if (!onCredit) -(t.amountMinor + t.feesMinor) else 0
            app.tibyan.engine.accounting.Effect.EXPENSE_CREDIT -> if (!onCredit) t.amountMinor else 0
            app.tibyan.engine.accounting.Effect.NEUTRAL_MOVE -> when {
                t.type == TxType.CREDIT_CARD_PAYMENT -> -t.amountMinor
                // Money moved FROM a credit card into the user's own account/wallet («تحويل من بطاقة … الى حساب»,
                // wallet top-up paid by credit card): it is now spendable cash (and a card debt).
                t.type == TxType.INTERNAL_TRANSFER && onCredit -> t.amountMinor
                else -> 0
            }
            else -> 0
        }
    }

    suspend fun creditAccountIds(): Set<Long> =
        db.accounts().all().filter { it.kind == AccountKind.CREDIT_CARD || it.kind == AccountKind.BNPL }.map { it.id }.toSet()

    /** Sign of a booked row on its account's balance (+ in, − out, 0 unknown direction). */
    private fun balanceSign(t: TransactionEntity): Int {
        if (t.excluded || t.needsReview || t.status != "COMPLETED") return 0
        return when (t.type) {
            "SALARY", "DEPOSIT", "TRANSFER_IN", "CASH_DEPOSIT", "REFUND", "REVERSAL" -> 1
            "BALANCE_ONLY", "UNKNOWN" -> 0
            // Moves between own accounts: paid with a card = money left this account; otherwise direction unknown.
            "INTERNAL_TRANSFER" -> if (t.cardLast4 != null) -1 else 0
            else -> -1
        }
    }

    private fun runningBalance(a: AccountEntity, txs: List<TransactionEntity>): Long {
        val base = a.reportedBalanceMinor ?: 0
        val at = a.reportedBalanceAt ?: return base
        return base + txs.filter { it.accountId == a.id && it.occurredAt > at }.sumOf { t ->
            val sign = balanceSign(t)
            sign * t.amountMinor - (if (sign < 0) t.feesMinor else 0)
        }
    }

    /**
     * The salary in a date window: a transaction typed SALARY, otherwise the largest incoming payment of at
     * least 1,500 SAR that repeats (±15%) about a month earlier — salary messages don't always say "راتب".
     */
    private fun findSalary(all: List<LedgerTx>, from: LocalDate, to: LocalDate): LedgerTx? {
        val income = all.filter { app.tibyan.engine.accounting.EffectRules.effect(it) == app.tibyan.engine.accounting.Effect.INCOME }
        val window = income.filter { val d = it.occurredAt.toLocalDate(); !d.isBefore(from) && !d.isAfter(to) }
        window.filter { it.type == TxType.SALARY }.maxByOrNull { it.amountMinor }?.let { return it }
        return window.filter { it.amountMinor >= 150_000 }.filter { c ->
            income.any { p ->
                val gap = java.time.temporal.ChronoUnit.DAYS.between(p.occurredAt.toLocalDate(), c.occurredAt.toLocalDate())
                gap in 20..40 && kotlin.math.abs(p.amountMinor - c.amountMinor) <= c.amountMinor * 15 / 100
            }
        }.maxByOrNull { it.amountMinor }
    }

    private fun nextDue(today: LocalDate, day: Int): LocalDate {
        val d = today.withDayOfMonth(minOf(day, today.lengthOfMonth()))
        if (!d.isBefore(today)) return d
        val n = today.plusMonths(1)
        return n.withDayOfMonth(minOf(day, n.lengthOfMonth()))
    }

    suspend fun summary(from: LocalDateTime, to: LocalDateTime): PeriodSummary {
        val sc = scope()
        return Summaries.summarize(db.transactions().between(from.toMillis(), to.toMillis()).filter(sc::includes).map { it.toLedger() }, from, to)
    }

    /** Net spending per day (purchases etc. minus refunds), main-card scope, [from]..[to] inclusive. */
    suspend fun dailySpending(from: LocalDate, to: LocalDate): Map<LocalDate, Long> {
        val sc = scope()
        val out = HashMap<LocalDate, Long>()
        db.transactions().between(from.atStartOfDay().toMillis(), to.plusDays(1).atStartOfDay().toMillis()).filter(sc::includes).forEach { t ->
            val l = t.toLedger()
            val d = t.occurredAt.toLdt().toLocalDate()
            val v = when (app.tibyan.engine.accounting.EffectRules.effect(l)) {
                app.tibyan.engine.accounting.Effect.EXPENSE -> l.amountMinor + l.feesMinor
                app.tibyan.engine.accounting.Effect.EXPENSE_CREDIT -> -l.amountMinor
                app.tibyan.engine.accounting.Effect.NEUTRAL_MOVE -> if (l.category == "credit_card") l.amountMinor + l.feesMinor else l.feesMinor
                else -> 0L
            }
            if (v != 0L) out[d] = (out[d] ?: 0) + v
        }
        return out
    }

    suspend fun recurring(): List<RecurringPattern> =
        RecurringDetector.detectExpenses(scopedSince(LocalDate.now(RIYADH).minusMonths(14).atStartOfDay().toMillis()).map { it.toLedger() })

    suspend fun ledgerSince(from: LocalDateTime): List<LedgerTx> =
        scopedSince(from.toMillis()).map { it.toLedger() }

    data class CycleReport(val from: LocalDate, val to: LocalDate, val spentMinor: Long, val previousMinor: Long?, val top: List<Pair<String, Long>>, val text: String)

    /** The salary cycle that just ended (the month before the last salary) compared with the one before it. */
    suspend fun cycleReport(): CycleReport? {
        val snap = snapshot()
        val end = snap.cycleStart
        val start = end.minusMonths(1)
        val sc = scope()
        // A single payment bigger than the salary (or 5,000 SAR) is not ordinary spending: it is shown on its
        // own and left out of the month-to-month comparison, so one big transfer doesn't distort it.
        val threshold = maxOf(snap.salaryMinor ?: 0L, 500_000L)
        suspend fun load(a: LocalDate, b: LocalDate): Pair<PeriodSummary, List<TransactionEntity>> {
            val rows = db.transactions().between(a.atStartOfDay().toMillis(), b.atStartOfDay().toMillis()).filter(sc::includes)
            val sum = Summaries.summarize(rows.map { it.toLedger() }, a.atStartOfDay(), b.atStartOfDay())
            val big = rows.filter { t ->
                app.tibyan.engine.accounting.EffectRules.effect(t.toLedger()) == app.tibyan.engine.accounting.Effect.EXPENSE && t.amountMinor + t.feesMinor > threshold
            }
            return sum to big
        }
        val (last, lastBig) = load(start, end)
        if (last.count == 0) return null
        val (beforeSum, beforeBig) = load(start.minusMonths(1), start)
        val before = beforeSum.takeIf { it.count > 0 }
        val usual = { s: PeriodSummary, big: List<TransactionEntity> -> (s.netExpenseMinor - big.sumOf { it.amountMinor + it.feesMinor }).coerceAtLeast(0) }
        val lastUsual = usual(last, lastBig)
        val names = db.categories().all().associate { it.id to it.nameAr }
        val top = last.byCategory.filterValues { it > 0 }.entries.sortedByDescending { it.value }.take(3).map { (names[it.key] ?: it.key) to it.value }
        val f = { m: Long -> app.tibyan.ui.components.Fmt.sar(m, false, true) }
        val text = buildString {
            append("الشهر اللي راح صرفت ${f(last.netExpenseMinor)}")
            if (lastBig.isNotEmpty()) append("، منها ${f(lastBig.sumOf { it.amountMinor + it.feesMinor })} مبلغ كبير لمرة وحدة")
            before?.let {
                val d = lastUsual - usual(it, beforeBig)
                append(if (beforeBig.isNotEmpty() || lastBig.isNotEmpty()) ". بدون المبالغ الكبيرة: " else ". ")
                append(if (d > 0) "صرفك أكثر من الشهر اللي قبله بـ ${f(d)}" else if (d < 0) "صرفك أقل من الشهر اللي قبله بـ ${f(-d)} 👏" else "نفس الشهر اللي قبله")
                if (beforeBig.isNotEmpty()) append(" (الشهر اللي قبله كان فيه ${beforeBig.size} مبلغ كبير بمجموع ${f(beforeBig.sumOf { b -> b.amountMinor + b.feesMinor })})")
            }
            append(".")
            if (top.isNotEmpty()) append(" أكبر البنود: " + top.joinToString("، ") { "${it.first} ${f(it.second)}" } + ".")
        }
        return CycleReport(start, end, last.netExpenseMinor, before?.netExpenseMinor, top, text)
    }

    data class Installment(
        val name: String, val lastMinor: Long, val lastAt: LocalDateTime, val paymentsIn120Days: Int,
        val nextDue: LocalDate?, val paidThisCycle: Boolean, val remainingMinor: Long?,
    )

    /** Installments (financing, Tabby, Tamara…) grouped by lender, newest first, with the next expected date. */
    suspend fun installments(): List<Installment> {
        val today = LocalDate.now(RIYADH)
        val cycleStart = snapshot().cycleStart
        val rows = scopedSince(today.minusDays(120).atStartOfDay().toMillis())
            .filter { !it.excluded && !it.needsReview && (it.type == "INSTALLMENT" || it.category == "installments") }
        return rows.groupBy { lenderName(it) }.map { (name, l) ->
            val sorted = l.sortedBy { it.occurredAt }
            val last = sorted.last()
            val gaps = sorted.zipWithNext { a, b -> java.time.Duration.ofMillis(b.occurredAt - a.occurredAt).toDays() }.filter { it in 10..45 }
            val interval = gaps.sorted().getOrNull(gaps.size / 2) ?: 30L
            val lastDay = last.occurredAt.toLdt().toLocalDate()
            val remaining = last.sourceMessageId?.let { db.messages().byId(it)?.body }?.let { body ->
                Regex("(?:المبلغ المتبقي|المتبقي|Remaining)\\s*[:：]?\\s*([0-9٠-٩][0-9٠-٩,\\.]*)").find(app.tibyan.engine.sms.TextNormalizer.normalize(body))
                    ?.groupValues?.get(1)?.replace(",", "")?.toBigDecimalOrNull()?.movePointRight(2)?.toLong()
            }
            Installment(name, last.amountMinor + last.feesMinor, last.occurredAt.toLdt(), l.size,
                lastDay.plusDays(interval).takeIf { remaining != 0L }, !lastDay.isBefore(cycleStart), remaining)
        }.sortedByDescending { it.lastMinor }
    }

    private fun lenderName(t: TransactionEntity): String {
        val m = (t.merchant ?: t.counterparty ?: "").lowercase()
        return when {
            "tabby" in m || "تابي" in m -> "تابي"
            "tamara" in m || "تمارا" in m -> "تمارا"
            "emkan" in m || "امكان" in m || "إمكان" in m -> "إمكان"
            t.merchant == null -> "قسط تمويل"
            else -> t.merchant
        }
    }

    /**
     * One movement between the user's own accounts arrives as two messages (e.g. the bank's "paid barq" and
     * barq's "money added"). For the all-accounts list keep one row per movement: the side on the main
     * account when there is one, else the earlier message. Rows are matched by same amount, different
     * account, within 20 minutes, and both must be internal moves.
     */
    fun collapseMirrors(rows: List<TransactionEntity>, sc: Scope): List<TransactionEntity> {
        val internal = rows.filter { it.type == "INTERNAL_TRANSFER" }.sortedBy { it.occurredAt }
        val hidden = HashSet<Long>()
        val used = HashSet<Long>()
        for (a in internal) {
            if (a.id in used) continue
            val b = internal.firstOrNull { it.id != a.id && it.id !in used && it.amountMinor == a.amountMinor && it.accountId != a.accountId &&
                kotlin.math.abs(it.occurredAt - a.occurredAt) <= 20 * 60_000 } ?: continue
            used += a.id; used += b.id
            val keep = when {
                !sc.all && sc.includes(a) -> a
                !sc.all && sc.includes(b) -> b
                else -> a
            }
            hidden += if (keep === a) b.id else a.id
        }
        return if (hidden.isEmpty()) rows else rows.filter { it.id !in hidden }
    }

    data class Forecast(
        val months: Int, val monthlyIncomeMinor: Long, val monthlyExpenseMinor: Long,
        /** Very large single payments left out of the monthly average (shown so the user can check them). */
        val oneOffs: List<TransactionEntity> = emptyList(),
    ) {
        val monthlyNetMinor get() = monthlyIncomeMinor - monthlyExpenseMinor
    }

    /**
     * Typical month from the last complete salary cycles (2–3) on the main account; null with less data.
     * A single payment bigger than a month's income (a transfer to savings, a car, a misread message…) is
     * not a monthly habit: it is left out of the average and listed, and the median month is used, so one
     * such event cannot multiply the forecast.
     */
    suspend fun forecast(): Forecast? {
        val end = snapshot().cycleStart
        val sc = scope()
        val ranges = (1..3).map { k -> end.minusMonths(k.toLong()).atStartOfDay() to end.minusMonths(k - 1L).atStartOfDay() }
        val rows = ranges.map { (a, b) -> db.transactions().between(a.toMillis(), b.toMillis()).filter(sc::includes) }
        val sums = ranges.zip(rows).map { (r, l) -> Summaries.summarize(l.map { it.toLedger() }, r.first, r.second) }
        val cycles = sums.withIndex().takeWhile { it.value.count > 0 }.map { it.index }
        if (cycles.size < 2) return null
        val income = cycles.sumOf { sums[it].incomeMinor } / cycles.size
        val threshold = maxOf(income, 500_000L)            // at least 5,000 SAR
        val big = cycles.flatMap { i -> rows[i] }.filter { t ->
            app.tibyan.engine.accounting.EffectRules.effect(t.toLedger()) == app.tibyan.engine.accounting.Effect.EXPENSE &&
                t.amountMinor + t.feesMinor > threshold
        }
        val bigIds = big.map { it.id }.toSet()
        val perCycle = cycles.map { i -> (sums[i].netExpenseMinor - rows[i].filter { it.id in bigIds }.sumOf { it.amountMinor + it.feesMinor }).coerceAtLeast(0) }.sorted()
        val typical = if (perCycle.size % 2 == 1) perCycle[perCycle.size / 2] else (perCycle[perCycle.size / 2 - 1] + perCycle[perCycle.size / 2]) / 2
        return Forecast(cycles.size, income, typical, big.sortedByDescending { it.amountMinor })
    }

    /** How much a category may be trimmed in the monthly plan. */
    enum class PlanKind(val maxCut: Int, val label: String) { FIXED(0, "ثابت"), ESSENTIAL(10, "أساسي"), FLEXIBLE(40, "مرن") }

    data class PlanLine(val category: String, val name: String, val kind: PlanKind, val lastMinor: Long, val planMinor: Long, val spentNowMinor: Long)

    data class SpendingPlan(
        val from: LocalDate, val to: LocalDate, val incomeMinor: Long, val lastSpentMinor: Long, val targetMinor: Long,
        /** What the plan lets the user spend this cycle (all categories). */
        val planTotalMinor: Long,
        /** Savings the plan reaches; less than the target when the target is not realistic. */
        val reachableMinor: Long,
        /** Extra money beyond the target if the user simply repeats last cycle. */
        val extraMinor: Long,
        val dailyFlexibleMinor: Long, val days: Int,
        val lines: List<PlanLine>,
        val oneOffs: List<TransactionEntity>,
    ) {
        val reachesTarget get() = reachableMinor >= targetMinor
    }

    /**
     * The ideal spending for the current salary cycle, built from the previous one: fixed payments stay,
     * essentials may lose up to 10%, flexible spending up to 40%, cut in proportion to their size until the
     * saving target fits in the income. Single payments bigger than the income are left out (not a habit).
     */
    suspend fun spendingPlan(targetMinor: Long): SpendingPlan? {
        val snap = snapshot()
        val start = snap.cycleStart
        val prevFrom = start.minusMonths(1)
        val sc = scope()
        val rows = db.transactions().between(prevFrom.atStartOfDay().toMillis(), start.atStartOfDay().toMillis()).filter(sc::includes)
        val last = Summaries.summarize(rows.map { it.toLedger() }, prevFrom.atStartOfDay(), start.atStartOfDay())
        if (last.count == 0) return null
        val income = snap.salaryMinor ?: last.incomeMinor
        if (income <= 0) return null
        val threshold = maxOf(income, 500_000L)
        val big = rows.filter { t ->
            app.tibyan.engine.accounting.EffectRules.effect(t.toLedger()) == app.tibyan.engine.accounting.Effect.EXPENSE &&
                t.amountMinor + t.feesMinor > threshold
        }
        val byCat = last.byCategory.toMutableMap()
        big.forEach { t -> val c = t.category ?: "other"; byCat[c] = ((byCat[c] ?: 0) - t.amountMinor - t.feesMinor).coerceAtLeast(0) }
        val names = db.categories().all().associate { it.id to it.nameAr }
        val now = snap.cycleSummary.byCategory
        val base = byCat.filterValues { it > 0 }.map { (c, v) -> c to v }
        val lastTotal = base.sumOf { it.second }
        val need = (lastTotal + targetMinor - income).coerceAtLeast(0)
        val capacity = base.associate { (c, v) -> c to v * planKind(c).maxCut / 100 }
        // Flexible first, then essentials, each in proportion to what it can give.
        val cut = HashMap<String, Long>()
        var rest = need
        for (k in listOf(PlanKind.FLEXIBLE, PlanKind.ESSENTIAL)) {
            if (rest <= 0) break
            val group = capacity.filter { planKind(it.key) == k && it.value > 0 }
            val cap = group.values.sum()
            if (cap <= 0) continue
            val take = minOf(rest, cap)
            group.forEach { (c, v) -> cut[c] = v * take / cap }
            rest -= group.keys.sumOf { cut[it] ?: 0 }
        }
        val lines = base.map { (c, v) -> PlanLine(c, names[c] ?: c, planKind(c), v, v - (cut[c] ?: 0), now[c] ?: 0) }
            .sortedWith(compareBy<PlanLine> { it.kind.ordinal }.thenByDescending { it.lastMinor })
        val planTotal = lines.sumOf { it.planMinor }
        val reachable = (income - planTotal).coerceAtLeast(0)
        val days = java.time.temporal.ChronoUnit.DAYS.between(start, snap.nextPayDate).toInt().coerceAtLeast(1)
        val flexible = lines.filter { it.kind != PlanKind.FIXED }.sumOf { it.planMinor }
        return SpendingPlan(start, snap.nextPayDate, income, lastTotal, targetMinor, planTotal, minOf(reachable, maxOf(targetMinor, reachable)),
            (reachable - targetMinor).coerceAtLeast(0), flexible / days, days, lines, big)
    }

    private fun planKind(c: String) = when (c) {
        "installments", "obligations", "rent", "credit_card", "electricity", "water", "internet", "telecom", "insurance", "government", "bank_fees", "education" -> PlanKind.FIXED
        "grocery", "fuel", "health", "transport", "home", "car_maintenance", "digital_subscriptions" -> PlanKind.ESSENTIAL
        else -> PlanKind.FLEXIBLE
    }

    /** Spending of the last [n] salary cycles on the main account, oldest first (the current cycle last). */
    suspend fun cycleTrend(n: Int = 6): List<Pair<LocalDate, Long>> {
        val start = snapshot().cycleStart
        return (n - 1 downTo 0).map { k ->
            val from = start.minusMonths(k.toLong())
            val to = if (k == 0) LocalDate.now(RIYADH).plusDays(1) else start.minusMonths(k - 1L)
            from to summary(from.atStartOfDay(), to.atStartOfDay()).netExpenseMinor
        }.dropWhile { it.second == 0L }
    }

    private fun now() = System.currentTimeMillis()
}
