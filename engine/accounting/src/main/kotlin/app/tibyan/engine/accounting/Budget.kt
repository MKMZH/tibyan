package app.tibyan.engine.accounting

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** Salary-cycle configuration. Cycles need not follow the calendar month. */
data class SalaryCycleConfig(
    val payDay: Int = 27,
    /** Weekend rule: Friday → Thursday (earlier), Saturday → Sunday (later). */
    val shiftWeekendEarlier: Boolean = true,
)

object SalaryCycle {
    fun payDateFor(year: Int, month: Int, cfg: SalaryCycleConfig): LocalDate {
        val first = LocalDate.of(year, month, 1)
        var d = first.withDayOfMonth(minOf(cfg.payDay, first.lengthOfMonth()))
        if (cfg.shiftWeekendEarlier) {
            if (d.dayOfWeek == DayOfWeek.FRIDAY) d = d.minusDays(1)
            else if (d.dayOfWeek == DayOfWeek.SATURDAY) d = d.plusDays(1)
        }
        return d
    }

    /** Next expected pay date strictly after [today], unless today is the pay date and salary hasn't arrived. */
    fun nextPayDate(today: LocalDate, cfg: SalaryCycleConfig, salaryReceivedThisCycle: Boolean = true): LocalDate {
        val thisMonth = payDateFor(today.year, today.monthValue, cfg)
        if (today.isBefore(thisMonth) || (today == thisMonth && !salaryReceivedThisCycle)) return thisMonth
        val n = today.plusMonths(1)
        return payDateFor(n.year, n.monthValue, cfg)
    }

    fun currentCycleStart(today: LocalDate, cfg: SalaryCycleConfig): LocalDate {
        val thisMonth = payDateFor(today.year, today.monthValue, cfg)
        if (!today.isBefore(thisMonth)) return thisMonth
        val p = today.minusMonths(1)
        return payDateFor(p.year, p.monthValue, cfg)
    }

    /** Days left including today, minimum 1 (avoids dividing by zero on pay day). */
    fun daysRemaining(today: LocalDate, next: LocalDate) = ChronoUnit.DAYS.between(today, next).coerceAtLeast(1)
}

data class BudgetInput(
    /** Confirmed liquid money in bank accounts, wallets and cash (not credit limits). */
    val liquidMinor: Long,
    /** Obligations due before next salary that are still unpaid. */
    val unpaidObligationsMinor: Long,
    val savingsReserveMinor: Long,
    val emergencyReserveMinor: Long,
    val otherReservedMinor: Long,
    val daysUntilSalary: Long,
    val spentTodayMinor: Long,
)

data class BudgetResult(
    val freeToSpendMinor: Long,
    val dailyBudgetMinor: Long,
    val remainingTodayMinor: Long,
    val deficitMinor: Long,
    val days: Long,
) {
    val isDeficit get() = deficitMinor > 0
}

object BudgetCalculator {
    /**
     * free = liquid − unpaid obligations − reserves. Already-paid obligations must not be in
     * [BudgetInput.unpaidObligationsMinor] (they already left the balance), so nothing is deducted twice.
     * Daily = free ÷ days. Today's spending is added back before dividing, since it is already out of
     * [BudgetInput.liquidMinor]; this keeps today's allowance stable during the day.
     */
    fun compute(i: BudgetInput): BudgetResult {
        val days = i.daysUntilSalary.coerceAtLeast(1)
        val free = i.liquidMinor - i.unpaidObligationsMinor - i.savingsReserveMinor - i.emergencyReserveMinor - i.otherReservedMinor
        if (free + i.spentTodayMinor <= 0) {
            return BudgetResult(free, 0, 0, -free.coerceAtMost(0), days)
        }
        val daily = Math.floorDiv(free + i.spentTodayMinor, days)
        return BudgetResult(
            freeToSpendMinor = free,
            dailyBudgetMinor = daily,
            remainingTodayMinor = daily - i.spentTodayMinor,
            deficitMinor = if (free < 0) -free else 0,
            days = days,
        )
    }
}
