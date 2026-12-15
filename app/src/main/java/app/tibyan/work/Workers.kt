package app.tibyan.work

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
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
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val out = pipeline.processQueue()
        val s = settings.current()
        if (s.notifyNewTransactions && (out.booked > 0 || out.review > 0)) {
            Notifier.newTransactions(applicationContext, out.booked, out.review)
        }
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
