package app.tibyan.work

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import app.tibyan.data.IngestionPipeline
import app.tibyan.data.RIYADH
import app.tibyan.data.SettingsRepository
import app.tibyan.engine.sms.RawMessage
import app.tibyan.notify.Notifier
import app.tibyan.sms.SmsInboxReader
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.time.Instant
import java.time.LocalDateTime

object Work {
    const val IMPORT = "sms_import"
    const val PROCESS = "process_queue"

    fun startImport(context: Context, onlyWhileCharging: Boolean = false) {
        val req = OneTimeWorkRequestBuilder<ImportWorker>()
            .setConstraints(Constraints.Builder().setRequiresCharging(onlyWhileCharging).setRequiresBatteryNotLow(true).build())
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(IMPORT, ExistingWorkPolicy.KEEP, req)
    }

    fun stopImport(context: Context) = WorkManager.getInstance(context).cancelUniqueWork(IMPORT)

    const val REANALYZE = "reanalyze_after_update"

    /** After an app update, re-run every stored message through the new engine (keeps user edits). */
    fun reanalyze(context: Context) {
        WorkManager.getInstance(context).enqueueUniqueWork(REANALYZE, ExistingWorkPolicy.KEEP, OneTimeWorkRequestBuilder<ReanalyzeWorker>().build())
    }

    const val DAILY = "daily_summary"

    /** Daily summary at about 9:30 pm Riyadh time. */
    fun scheduleDaily(context: Context) {
        val now = java.time.ZonedDateTime.now(app.tibyan.data.RIYADH)
        var at = now.toLocalDate().atTime(21, 30).atZone(app.tibyan.data.RIYADH)
        if (!at.isAfter(now)) at = at.plusDays(1)
        val req = PeriodicWorkRequestBuilder<DailySummaryWorker>(24, java.util.concurrent.TimeUnit.HOURS)
            .setInitialDelay(java.time.Duration.between(now, at).toMinutes(), java.util.concurrent.TimeUnit.MINUTES).build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(DAILY, ExistingPeriodicWorkPolicy.UPDATE, req)
    }

    fun processNow(context: Context) {
        val req = OneTimeWorkRequestBuilder<ProcessQueueWorker>().build()
        WorkManager.getInstance(context).enqueueUniqueWork(PROCESS, ExistingWorkPolicy.APPEND_OR_REPLACE, req)
    }
}

/**
 * Imports historical SMS into the encrypted queue, then processes it. Progress (last imported SMS date)
 * is saved after every page, so stopping, killing the app or rebooting never loses finished work.
 */
@HiltWorker
class ImportWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val pipeline: IngestionPipeline,
    private val settings: SettingsRepository,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val reader = SmsInboxReader(applicationContext)
        val s = settings.current()
        val floor = System.currentTimeMillis() - s.importFromDays * 24L * 3600 * 1000
        var cursor = maxOf(s.lastImportedSmsDate, floor)
        val total = reader.count(cursor)
        var read = 0
        while (!isStopped) {
            val page = reader.page(cursor, 300)
            if (page.isEmpty()) break
            for (r in page) {
                pipeline.enqueue(RawMessage(r.sender, r.body, LocalDateTime.ofInstant(Instant.ofEpochMilli(r.date), RIYADH), RawMessage.Source.SMS))
            }
            cursor = page.last().date
            settings.update { it.copy(lastImportedSmsDate = cursor) }
            read += page.size
            setProgress(workDataOf("read" to read, "total" to total, "phase" to "reading"))
        }
        val outcome = pipeline.processQueue { done -> setProgress(workDataOf("read" to read, "total" to total, "processed" to done, "phase" to "analyzing")) }
        settings.update { it.copy(analyzedVersion = app.tibyan.BuildConfig.VERSION_CODE) }
        return Result.success(workDataOf("booked" to outcome.booked, "review" to outcome.review, "ignored" to outcome.ignored, "duplicates" to outcome.duplicates, "read" to read))
    }
}

@HiltWorker
class ProcessQueueWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val pipeline: IngestionPipeline,
    private val settings: SettingsRepository,
    private val ledger: app.tibyan.data.LedgerRepository,
    private val db: app.tibyan.data.db.TibyanDatabase,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val started = System.currentTimeMillis()
        val out = pipeline.processQueue()
        val s = settings.current()
        if (s.notifyNewTransactions && (out.booked > 0 || out.review > 0)) {
            // Live messages (a few at a time): tell what happened and what is left. Bulk imports: a count only.
            if (out.booked in 1..5 && !LiveAlerts.notify(applicationContext, ledger, db, started)) {
                Notifier.newTransactions(applicationContext, out.booked, out.review)
            } else if (out.booked !in 1..5) Notifier.newTransactions(applicationContext, out.booked, out.review)
        }
        app.tibyan.widget.BudgetWidget.refresh(applicationContext, ledger, s.hideAmounts)
        LiveAlerts.salaryReportIfNew(applicationContext, ledger, settings)
        return Result.success()
    }
}

/** Builds the texts of the live notifications from the accounting engine. */
object LiveAlerts {
    private fun sar(minor: Long) = app.tibyan.ui.components.Fmt.sar(minor, false, true)

    /** Returns false when nothing on the main account changed (then the generic count is shown). */
    suspend fun notify(context: Context, ledger: app.tibyan.data.LedgerRepository, db: app.tibyan.data.db.TibyanDatabase, since: Long): Boolean {
        val sc = ledger.scope()
        val credit = ledger.creditAccountIds()
        val fresh = db.transactions().all().filter { it.createdAt >= since && !it.excluded && !it.needsReview }
            .map { it to ledger.flow(it, sc, credit) }.filter { it.second != 0L }
        if (fresh.isEmpty()) return false
        val snap = ledger.snapshot()
        val b = snap.budget
        val (t, f) = fresh.maxBy { it.first.occurredAt }
        val who = t.merchant ?: t.beneficiary ?: t.counterparty
        val what = if (f < 0) "صرفت ${sar(-f)}" + (who?.let { " في $it" } ?: "") else "دخل حسابك ${sar(f)}" + (who?.let { " من $it" } ?: "")
        val more = if (fresh.size > 1) " (+${fresh.size - 1} عملية)" else ""
        val over = b != null && b.remainingTodayMinor < 0
        val tail = when {
            b == null -> ""
            over -> "تجاوزت ميزانية اليوم بـ ${sar(-b.remainingTodayMinor)}. المتبقي حتى الراتب ${sar(b.freeToSpendMinor)}."
            else -> "باقي لك اليوم ${sar(b.remainingTodayMinor)} • حتى الراتب ${sar(b.freeToSpendMinor)}"
        }
        Notifier.spending(context, if (over) "⚠️ تجاوزت ميزانية اليوم" else what + more, if (over) "$what$more\n$tail" else tail, over)
        return true
    }

    /** Once per salary: last cycle's spending vs the one before, biggest items. */
    suspend fun salaryReportIfNew(context: Context, ledger: app.tibyan.data.LedgerRepository, settings: SettingsRepository) {
        val snap = ledger.snapshot()
        val pay = snap.salaryDate ?: return
        val key = pay.toString()
        if (settings.current().lastSalaryReport == key) return
        settings.update { it.copy(lastSalaryReport = key) }
        val r = ledger.cycleReport() ?: return
        val target = settings.current().savingsReserveMinor.takeIf { it > 0 } ?: 50_000L
        val plan = runCatching { ledger.spendingPlan(target) }.getOrNull()
        val tip = plan?.let { "\nخطة هذا الشهر: عشان توفر ${sar(target)} اصرف بحدود ${sar(it.planTotalMinor)}، يعني ${sar(it.dailyFlexibleMinor)} باليوم. التفاصيل في «الميزانيات»." } ?: ""
        Notifier.salaryReport(context, r.text + tip)
    }
}

/** Every evening: today's spending and what is left. */
@HiltWorker
class DailySummaryWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val ledger: app.tibyan.data.LedgerRepository,
    private val settings: SettingsRepository,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        if (!settings.current().notifyDailySummary) return Result.success()
        val s = ledger.snapshot()
        val b = s.budget
        val fmt = { m: Long -> app.tibyan.ui.components.Fmt.sar(m, false, true) }
        val text = buildString {
            append(if (s.todaySpentMinor > 0) "صرفت اليوم ${fmt(s.todaySpentMinor)}." else "ما صرفت شي اليوم 👏")
            if (b != null) append(" باقي حتى الراتب ${fmt(b.freeToSpendMinor)}، يعني ${fmt(b.dailyBudgetMinor)} باليوم لمدة ${b.days} يوم.")
        }
        Notifier.dailySummary(applicationContext, text)
        app.tibyan.widget.BudgetWidget.refresh(applicationContext, ledger, settings.current().hideAmounts)
        return Result.success()
    }
}


@HiltWorker
class ReanalyzeWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val pipeline: IngestionPipeline,
    private val settings: SettingsRepository,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        pipeline.resetForReanalysis()
        pipeline.processQueue()
        settings.update { it.copy(analyzedVersion = app.tibyan.BuildConfig.VERSION_CODE) }
        return Result.success()
    }
}
