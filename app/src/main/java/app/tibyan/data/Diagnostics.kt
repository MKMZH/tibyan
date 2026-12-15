package app.tibyan.data

import app.tibyan.BuildConfig
import app.tibyan.data.db.TibyanDatabase
import app.tibyan.data.db.TransactionEntity
import app.tibyan.data.db.owners
import app.tibyan.engine.accounting.Effect
import app.tibyan.engine.accounting.EffectRules
import app.tibyan.engine.sms.Currencies
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Plain-text report of how the Home figures were computed, for troubleshooting. Contains amounts,
 * dates, merchants, card last-4 and bank names; masks people's names (beneficiaries/senders); never
 * includes message bodies, OTPs or full account numbers. Shown to the user before sharing.
 */
@Singleton
class Diagnostics @Inject constructor(
    private val db: TibyanDatabase,
    private val ledger: LedgerRepository,
    private val settings: SettingsRepository,
) {
    private val dt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
    private fun m(x: Long) = Currencies.format(x, "SAR")
    /** Keeps message structure and amounts; masks long numbers and any text after person-name labels. */
    private fun redact(body: String): String = body.lines().joinToString(" ⏎ ") { line ->
        val l = line.replace(Regex("\\d{5,}"), "#####")
        val label = Regex("^(\\s*(?:الى|إلى|من|لـ|المستفيد|المرسل|to|from)\\s*[:：]?\\s*)(.*)$", RegexOption.IGNORE_CASE).find(l)
        if (label != null && label.groupValues[2].any { it.isLetter() } && label.groupValues[2].none { it.isDigit() }) label.groupValues[1] + "***" else l
    }

    private fun mask(name: String?) = name?.trim()?.takeIf { it.isNotEmpty() }?.let { it.first() + "***" }

    suspend fun report(): String {
        val s = settings.current()
        val sn = ledger.snapshot()
        val sc = ledger.scope()
        val accounts = db.accounts().all()
        val accById = accounts.associateBy { it.id }
        val from = sn.cycleStart.atStartOfDay()
        val to = sn.nextPayDate.atStartOfDay()
        val cycleTx = db.transactions().between(from.toMillis(), to.toMillis()).sortedBy { it.occurredAt }
        val inScope = cycleTx.filter(sc::includes)

        fun inst(t: TransactionEntity) = t.accountId?.let { accById[it] }?.let { a -> a.institutionName + (a.accountSuffix?.let { " acc•$it" } ?: "") } ?: "-"
        fun effect(t: TransactionEntity) = EffectRules.effect(t.toLedger().copy(excluded = false))
        fun line(t: TransactionEntity) = listOf(
            t.occurredAt.toLdt().format(dt), t.type, t.status, m(t.amountMinor) + (if (t.feesMinor > 0) "+fee ${m(t.feesMinor)}" else ""),
            t.merchant ?: mask(t.beneficiary)?.let { "→$it" } ?: mask(t.counterparty)?.let { "←$it" } ?: "-",
            t.category ?: "-", t.cardLast4?.let { "card•$it" } ?: "no-card", inst(t),
            buildList { if (t.excluded) add("EXCLUDED"); if (t.needsReview) add("REVIEW"); if (t.manual) add("EDITED") }.joinToString(","),
        ).joinToString(" | ")

        return buildString {
            appendLine("=== TIBYAN diagnostics ${BuildConfig.VERSION_NAME} • ${LocalDateTime.now(RIYADH).format(dt)} ===")
            appendLine("mode=${s.budgetMode} payDay=${s.payDay} shiftWeekend=${s.shiftWeekendEarlier} mainCard=${s.primaryCard ?: "ALL"} savingsReserve=${m(s.savingsReserveMinor)} emergency=${m(s.emergencyReserveMinor)}")
            appendLine()
            appendLine("--- calculation ---")
            appendLine("salary=${sn.salaryMinor?.let(::m) ?: "NOT FOUND"} salaryDate=${sn.salaryDate} cycle=${sn.cycleStart} → ${sn.nextPayDate}")
            appendLine("cycle income=${m(sn.cycleSummary.incomeMinor)} expense=${m(sn.cycleSummary.expenseMinor)} refunds=${m(sn.cycleSummary.creditsMinor)} netExpense=${m(sn.cycleSummary.netExpenseMinor)}")
            appendLine("unpaidObligations=${m(sn.unpaidObligationsMinor)} reserves=${m(sn.savingsReservedMinor)} today=${m(sn.todaySpentMinor)}")
            sn.budget?.let { appendLine("free=${m(it.freeToSpendMinor)} daily=${m(it.dailyBudgetMinor)} days=${it.days} deficit=${m(it.deficitMinor)}") }
            appendLine("scope: ${if (sc.all) "all cards" else "card ${sc.card}, accounts ${sc.accountIds}"} • in-scope ${inScope.size} of ${cycleTx.size} cycle rows")
            appendLine()
            appendLine("--- REMAINING (cash view, ${if (sc.all) "all accounts" else "main account of card ${sc.card}"}) ---")
            appendLine("cashIn=${m(sn.cashInMinor)} cashOut=${m(sn.cashOutMinor)} → ${m(sn.cashInMinor - sn.cashOutMinor)}")
            val credit = ledger.creditAccountIds()
            cycleTx.forEach { t ->
                val c = ledger.flow(t, sc, credit)
                if (c != 0L) appendLine((if (c > 0) "+" else "−") + m(kotlin.math.abs(c)) + "  ⟵ " + line(t))
            }
            appendLine()
            appendLine("--- message text of payment/transfer rows (digits of 5+ and names masked) ---")
            cycleTx.filter { it.type in setOf("CREDIT_CARD_PAYMENT", "INTERNAL_TRANSFER", "BILL_PAYMENT", "INSTALLMENT", "TRANSFER_IN", "TRANSFER_OUT", "DEPOSIT", "SALARY") }
                .forEach { t ->
                    val body = t.sourceMessageId?.let { db.messages().byId(it)?.body } ?: return@forEach
                    appendLine("[${t.occurredAt.toLdt().format(dt)} ${t.type} ${m(t.amountMinor)}] " + redact(body))
                }
            appendLine()
            appendLine("--- cycle spending by category (in scope) ---")
            sn.cycleSummary.byCategory.entries.sortedByDescending { it.value }.forEach { appendLine("${it.key}: ${m(it.value)}") }
            appendLine()
            appendLine("--- cycle spending by type (in scope, counted) ---")
            inScope.filter { effect(it) == Effect.EXPENSE && !it.excluded && !it.needsReview }.groupBy { it.type }
                .forEach { (k, v) -> appendLine("$k: ${v.size} rows, ${m(v.sumOf { it.amountMinor + it.feesMinor })}") }
            appendLine()
            appendLine("--- INCOME rows in cycle (in scope) ---")
            inScope.filter { effect(it) == Effect.INCOME }.forEach { appendLine(line(it)) }
            appendLine()
            appendLine("--- EXPENSE / REFUND rows in cycle (in scope) ---")
            inScope.filter { effect(it) == Effect.EXPENSE || effect(it) == Effect.EXPENSE_CREDIT }.forEach { appendLine(line(it)) }
            appendLine()
            appendLine("--- NOT counted as spending in cycle (internal moves, card repayment, cash, declined, pending, other scope) ---")
            cycleTx.filter { it !in inScope || effect(it) == Effect.NEUTRAL_MOVE || effect(it) == Effect.NONE }.forEach {
                appendLine((if (it !in inScope) "[out-of-scope] " else "") + line(it))
            }
            appendLine()
            appendLine("--- previous salaries / large incoming (last 4 months) ---")
            db.transactions().since(sn.cycleStart.minusMonths(4).atStartOfDay().toMillis())
                .filter { effect(it) == Effect.INCOME && (it.type == "SALARY" || it.amountMinor >= 150_000) }
                .sortedBy { it.occurredAt }.forEach { appendLine(line(it)) }
            appendLine()
            appendLine("--- cards (owner bank) ---")
            db.transactions().cardUsage().owners().forEach { appendLine("card•${it.last4}: ${it.institutionName} (${it.n} rows)") }
            appendLine()
            appendLine("--- accounts ---")
            val usage = db.transactions().all().groupingBy { it.accountId }.eachCount()
            accounts.forEach { a ->
                appendLine(
                    "#${a.id} ${a.institutionName} ${a.kind} card=${a.cardLast4 ?: "-"} acc=${a.accountSuffix ?: "-"} confirmed=${a.confirmed} hidden=${a.hidden}" +
                        " merged=${a.mergedIntoId ?: "-"} rows=${usage[a.id] ?: 0}"
                )
            }
        }
    }
}
