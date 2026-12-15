package app.tibyan.engine.accounting

import app.tibyan.engine.sms.TxStatus
import app.tibyan.engine.sms.TxType
import java.time.LocalDate
import java.time.temporal.ChronoUnit

data class RecurringPattern(
    val key: String,
    val label: String,
    val averageMinor: Long,
    val lastMinor: Long,
    val intervalDays: Int,
    val lastDate: LocalDate,
    val nextExpected: LocalDate,
    val occurrences: Int,
    /** true = 3+ regular occurrences; false = "possible" (2 occurrences), shown as unconfirmed. */
    val confirmed: Boolean,
    val priceChanged: Boolean,
) {
    val annualCostMinor get() = averageMinor * 365 / intervalDays
}

/**
 * Detects subscriptions and other periodic payments from history. A single payment is never treated as a
 * confirmed subscription.
 */
object RecurringDetector {
    private val periods = listOf(7, 30, 91, 365)

    fun detectExpenses(txs: List<LedgerTx>): List<RecurringPattern> =
        detect(txs.filter { EffectRules.effect(it) == Effect.EXPENSE && it.merchant != null && it.type != TxType.TRANSFER_OUT }) {
            it.merchant!!.lowercase().filter(Char::isLetterOrDigit)
        }

    /** Salary-like income: same source, monthly, similar amount. */
    fun detectIncome(txs: List<LedgerTx>): List<RecurringPattern> =
        detect(txs.filter { EffectRules.effect(it) == Effect.INCOME }) { (it.merchant ?: it.type.name).lowercase() }

    private fun detect(txs: List<LedgerTx>, keyOf: (LedgerTx) -> String): List<RecurringPattern> {
        val out = mutableListOf<RecurringPattern>()
        for ((key, group) in txs.filter { it.status == TxStatus.COMPLETED }.groupBy(keyOf)) {
            val sorted = group.sortedBy { it.occurredAt }
            if (sorted.size < 2) continue
            val gaps = sorted.zipWithNext { a, b -> ChronoUnit.DAYS.between(a.occurredAt.toLocalDate(), b.occurredAt.toLocalDate()).toInt() }
            val period = periods.firstOrNull { p -> gaps.all { g -> kotlin.math.abs(g - p) <= tolerance(p) } } ?: continue
            val amounts = sorted.map { it.amountMinor }
            val avg = amounts.sum() / amounts.size
            // Amounts must be broadly similar (within 25% of average) to be the same commitment.
            if (amounts.any { kotlin.math.abs(it - avg) > avg / 4 }) continue
            val last = sorted.last()
            out += RecurringPattern(
                key = key,
                label = last.merchant ?: key,
                averageMinor = avg,
                lastMinor = last.amountMinor,
                intervalDays = period,
                lastDate = last.occurredAt.toLocalDate(),
                nextExpected = last.occurredAt.toLocalDate().plusDays(period.toLong()),
                occurrences = sorted.size,
                confirmed = sorted.size >= 3,
                priceChanged = amounts.size >= 2 && amounts[amounts.size - 1] != amounts[amounts.size - 2],
            )
        }
        return out.sortedByDescending { it.annualCostMinor }
    }

    private fun tolerance(period: Int) = when (period) { 7 -> 1; 30 -> 4; 91 -> 7; else -> 15 }
}
