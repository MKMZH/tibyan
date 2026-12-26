package app.tibyan.engine.accounting

import app.tibyan.engine.sms.TxStatus
import app.tibyan.engine.sms.TxType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

class AccountingTest {
    private val t0 = LocalDateTime.of(2026, 12, 1, 10, 0)
    private fun tx(
        id: Long, type: TxType, amount: Long, minutes: Long = 0, status: TxStatus = TxStatus.COMPLETED,
        card: String? = "4821", merchant: String? = "SHOP", ref: String? = null, fees: Long = 0, cat: String? = null,
    ) = LedgerTx(id, 1, type, status, amount, fees, t0.plusMinutes(minutes), merchant, ref, card, cat)

    @Test fun smsAndNotificationForSameTxAreDuplicates() {
        val a = tx(1, TxType.PURCHASE_POS, 4550)
        val b = tx(2, TxType.PURCHASE_POS, 4550, minutes = 1)
        assertTrue(Deduplicator.decide(b, listOf(a)) is Deduplicator.Decision.Duplicate)
    }

    @Test fun sameAmountDifferentMerchantIsNotDuplicate() {
        val a = tx(1, TxType.PURCHASE_POS, 2000, merchant = "BAQALA A")
        val b = tx(2, TxType.PURCHASE_POS, 2000, minutes = 2, merchant = "CAFE B")
        assertEquals(Deduplicator.Decision.New, Deduplicator.decide(b, listOf(a)))
    }

    @Test fun sameAmountSameMerchantHoursApartIsNotDuplicate() {
        val a = tx(1, TxType.PURCHASE_POS, 1500, merchant = "CAFE")
        val b = tx(2, TxType.PURCHASE_POS, 1500, minutes = 300, merchant = "CAFE")
        assertEquals(Deduplicator.Decision.New, Deduplicator.decide(b, listOf(a)))
    }

    @Test fun sameReferenceIsDuplicate() {
        val a = tx(1, TxType.TRANSFER_OUT, 100000, ref = "TRF1", card = null)
        val b = tx(2, TxType.TRANSFER_OUT, 100000, minutes = 600, ref = "TRF1", card = null)
        assertEquals(Deduplicator.Decision.Duplicate(1, "same_reference"), Deduplicator.decide(b, listOf(a)))
    }

    @Test fun pendingThenCompletedIsCountedOnce() {
        val p = tx(1, TxType.PURCHASE_POS, 40000, status = TxStatus.PENDING, merchant = "HILTON")
        val c = tx(2, TxType.PURCHASE_POS, 41200, minutes = 60 * 48, merchant = "HILTON")
        assertEquals(Deduplicator.Decision.CompletesPending(1), Deduplicator.decide(c, listOf(p)))
        val s = Summaries.summarize(listOf(p.copy(linkedToId = 2), c), t0.minusDays(1), t0.plusDays(5))
        assertEquals(41200, s.expenseMinor)
    }

    @Test fun purchaseThenRefundNetsToZero() {
        val buy = tx(1, TxType.PURCHASE_POS, 4550, cat = "cafes")
        val ref = tx(2, TxType.REFUND, 4550, minutes = 60 * 24, cat = "cafes")
        assertEquals(Deduplicator.Decision.Cancels(1), Deduplicator.decide(ref, listOf(buy)))
        val s = Summaries.summarize(listOf(buy, ref), t0.minusDays(1), t0.plusDays(5))
        assertEquals(0, s.netExpenseMinor)
        assertEquals(0L, s.byCategory["cafes"])
    }

    @Test fun declinedNotCounted() {
        val s = Summaries.summarize(listOf(tx(1, TxType.PURCHASE_POS, 23000, status = TxStatus.DECLINED)), t0.minusDays(1), t0.plusDays(1))
        assertEquals(0, s.expenseMinor)
    }

    @Test fun internalTransferAndCardRepaymentAreNotExpenses() {
        val txs = listOf(
            tx(1, TxType.PURCHASE_POS, 30000, card = "9012"),
            tx(2, TxType.CREDIT_CARD_PAYMENT, 30000, minutes = 1000, card = "9012"),
            tx(3, TxType.INTERNAL_TRANSFER, 200000, minutes = 2000, card = null),
        )
        val s = Summaries.summarize(txs, t0.minusDays(1), t0.plusDays(5))
        assertEquals(30000, s.expenseMinor)
    }

    @Test fun cashWithdrawalIsAMoveButAtmFeeIsExpense() {
        val s = Summaries.summarize(listOf(tx(1, TxType.CASH_WITHDRAWAL, 50000, fees = 500)), t0.minusDays(1), t0.plusDays(1))
        assertEquals(500, s.expenseMinor)
    }

    @Test fun internationalFeesIncludedInExpense() {
        val s = Summaries.summarize(listOf(tx(1, TxType.PURCHASE_INTERNATIONAL, 18938, fees = 473)), t0.minusDays(1), t0.plusDays(1))
        assertEquals(19411, s.expenseMinor)
    }

    @Test fun budgetFormula() {
        val r = BudgetCalculator.compute(BudgetInput(1_000_000, 200_000, 100_000, 50_000, 0, 13, 0))
        assertEquals(650_000, r.freeToSpendMinor)
        assertEquals(50_000, r.dailyBudgetMinor)
    }

    @Test fun overspendingRecalculatesRemainingDays() {
        // Day started with 6,500 SAR free over 13 days (500/day); user spent 800 today.
        val today = BudgetCalculator.compute(BudgetInput(570_000, 0, 0, 0, 0, 13, 80_000))
        assertEquals(50_000, today.dailyBudgetMinor)
        assertEquals(-30_000, today.remainingTodayMinor)
        // Tomorrow the overspend is spread over the remaining 12 days.
        val tomorrow = BudgetCalculator.compute(BudgetInput(570_000, 0, 0, 0, 0, 12, 0))
        assertEquals(47_500, tomorrow.dailyBudgetMinor)
    }

    @Test fun deficitShownWhenObligationsExceedMoney() {
        val r = BudgetCalculator.compute(BudgetInput(100_000, 150_000, 0, 0, 0, 10, 0))
        assertTrue(r.isDeficit)
        assertEquals(50_000, r.deficitMinor)
        assertEquals(0, r.dailyBudgetMinor)
    }

    @Test fun payDayShiftsOffWeekend() {
        // 27 Dec 2026 Sunday -> unchanged; 27 Feb 2027 Saturday -> Sunday 28th; 27 Aug 2027 Friday -> Thursday 26th.
        assertEquals(LocalDate.of(2026, 12, 27), SalaryCycle.payDateFor(2026, 12, SalaryCycleConfig()))
        assertEquals(LocalDate.of(2027, 2, 28), SalaryCycle.payDateFor(2027, 2, SalaryCycleConfig()))
        assertEquals(LocalDate.of(2027, 8, 26), SalaryCycle.payDateFor(2027, 8, SalaryCycleConfig()))
    }

    @Test fun subscriptionNeedsRepeatedEvidence() {
        val one = listOf(tx(1, TxType.PURCHASE_ONLINE, 2699, merchant = "NETFLIX"))
        assertTrue(RecurringDetector.detectExpenses(one).isEmpty())
        val three = (0..2).map { tx(it.toLong(), TxType.PURCHASE_ONLINE, if (it == 2) 3299 else 2699, minutes = it * 30L * 24 * 60, merchant = "NETFLIX") }
        val r = RecurringDetector.detectExpenses(three).single()
        assertEquals(30, r.intervalDays)
        assertTrue(r.confirmed)
        assertTrue(r.priceChanged)
    }

    @Test fun cardRepaymentCountsOnlyUnderItsCategory() {
        val plain = tx(1, TxType.CREDIT_CARD_PAYMENT, 50_000, merchant = null)
        val tagged = tx(2, TxType.CREDIT_CARD_PAYMENT, 30_000, minutes = 5, merchant = null, cat = "credit_card")
        val s = Summaries.summarize(listOf(plain, tagged), t0.minusDays(1), t0.plusDays(1))
        assertEquals(30_000L, s.expenseMinor)
        assertEquals(30_000L, s.byCategory["credit_card"])
    }
}
