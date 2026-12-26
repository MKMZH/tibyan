package app.tibyan.engine.accounting

import app.tibyan.engine.sms.TxStatus
import app.tibyan.engine.sms.TxType
import java.time.LocalDateTime

/** A booked transaction as the accounting engine sees it. Amounts are positive halalas (SAR minor units). */
data class LedgerTx(
    val id: Long,
    val accountId: Long?,
    val type: TxType,
    val status: TxStatus,
    val amountMinor: Long,
    val feesMinor: Long = 0,
    val occurredAt: LocalDateTime,
    val merchant: String? = null,
    val reference: String? = null,
    val cardLast4: String? = null,
    val category: String? = null,
    /** Set when another transaction supersedes or cancels this one (pending->completed, reversal, duplicate). */
    val linkedToId: Long? = null,
    val excluded: Boolean = false,
)

/** How a transaction affects income/expense totals. */
enum class Effect {
    INCOME,
    EXPENSE,
    /** Credit that cancels an earlier expense (refunds, reversals). Reduces net spending. */
    EXPENSE_CREDIT,
    /** Money moving between the user's own pockets: internal transfer, ATM withdrawal into cash, card repayment. */
    NEUTRAL_MOVE,
    /** Not counted at all: declined, pending, balance-only, excluded/duplicate. */
    NONE,
}

object EffectRules {
    fun effect(tx: LedgerTx): Effect {
        if (tx.excluded || tx.status == TxStatus.DECLINED || tx.status == TxStatus.PENDING) return Effect.NONE
        return when (tx.type) {
            TxType.SALARY, TxType.DEPOSIT, TxType.TRANSFER_IN, TxType.CASH_DEPOSIT -> Effect.INCOME
            TxType.PURCHASE_POS, TxType.PURCHASE_ONLINE, TxType.PURCHASE_INTERNATIONAL,
            TxType.TRANSFER_OUT, TxType.BILL_PAYMENT, TxType.INSTALLMENT, TxType.SUBSCRIPTION, TxType.FEE -> Effect.EXPENSE
            TxType.REFUND, TxType.REVERSAL -> Effect.EXPENSE_CREDIT
            // Card repayment is not a new expense: the purchases were already counted when made.
            // Cash withdrawal moves money from bank to the cash wallet; cash spending is recorded separately.
            TxType.INTERNAL_TRANSFER, TxType.CREDIT_CARD_PAYMENT, TxType.CASH_WITHDRAWAL -> Effect.NEUTRAL_MOVE
            TxType.BALANCE_ONLY, TxType.UNKNOWN -> Effect.NONE
        }
    }

    /** Effect on the balance of the account the message refers to: +1 credit, -1 debit, 0 nothing. */
    fun balanceSign(tx: LedgerTx): Int {
        if (tx.excluded || tx.status == TxStatus.DECLINED) return 0
        return when (tx.type) {
            TxType.SALARY, TxType.DEPOSIT, TxType.TRANSFER_IN, TxType.CASH_DEPOSIT, TxType.REFUND, TxType.REVERSAL -> 1
            TxType.BALANCE_ONLY, TxType.UNKNOWN -> 0
            else -> -1
        }
    }
}

data class PeriodSummary(
    val incomeMinor: Long,
    val expenseMinor: Long,
    val creditsMinor: Long,
    val byCategory: Map<String, Long>,
    val byMerchant: Map<String, Long>,
    val count: Int,
) {
    /** Net spending after refunds/reversals. */
    val netExpenseMinor get() = (expenseMinor - creditsMinor).coerceAtLeast(0)
    val netCashFlowMinor get() = incomeMinor - netExpenseMinor
}

object Summaries {
    fun summarize(txs: List<LedgerTx>, from: LocalDateTime, toExclusive: LocalDateTime): PeriodSummary {
        var income = 0L; var expense = 0L; var credits = 0L; var count = 0
        val cat = HashMap<String, Long>()
        val mer = HashMap<String, Long>()
        for (t in txs) {
            if (t.occurredAt < from || t.occurredAt >= toExclusive) continue
            val total = t.amountMinor + t.feesMinor
            when (EffectRules.effect(t)) {
                Effect.INCOME -> { income += t.amountMinor; count++ }
                Effect.EXPENSE -> {
                    expense += total; count++
                    val c = t.category ?: "other"
                    cat[c] = (cat[c] ?: 0) + total
                    t.merchant?.let { mer[it] = (mer[it] ?: 0) + total }
                }
                Effect.EXPENSE_CREDIT -> {
                    credits += t.amountMinor; count++
                    val c = t.category ?: "other"
                    cat[c] = (cat[c] ?: 0) - t.amountMinor
                    t.merchant?.let { mer[it] = (mer[it] ?: 0) - t.amountMinor }
                }
                // A card repayment the user (or the main-card mode) put under «سداد بطاقة ائتمانية» is spending.
                Effect.NEUTRAL_MOVE if t.category == "credit_card" -> {
                    expense += total; count++
                    cat["credit_card"] = (cat["credit_card"] ?: 0) + total
                    t.merchant?.let { mer[it] = (mer[it] ?: 0) + total }
                }
                Effect.NEUTRAL_MOVE -> {
                    // fees on moves are real expenses (e.g. ATM fee)
                    if (t.feesMinor > 0) { expense += t.feesMinor; cat["bank_fees"] = (cat["bank_fees"] ?: 0) + t.feesMinor }
                    count++
                }
                Effect.NONE -> {}
            }
        }
        return PeriodSummary(income, expense, credits, cat, mer, count)
    }
}
