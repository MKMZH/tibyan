package app.tibyan.sms

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Telephony
import androidx.core.content.ContextCompat
import app.tibyan.data.IngestionPipeline
import app.tibyan.data.RIYADH
import app.tibyan.engine.sms.RawMessage
import app.tibyan.work.Work
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDateTime
import javax.inject.Inject

object SmsAccess {
    fun canRead(context: Context) =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_SMS) == PackageManager.PERMISSION_GRANTED

    fun canReceive(context: Context) =
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECEIVE_SMS) == PackageManager.PERMISSION_GRANTED
}

/**
 * New SMS: the message is written to the durable encrypted queue immediately (cheap), then a WorkManager
 * job parses it. No AI model runs inside the broadcast.
 */
@AndroidEntryPoint
class SmsReceiver : BroadcastReceiver() {
    @Inject lateinit var pipeline: IngestionPipeline

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return
        val parts = Telephony.Sms.Intents.getMessagesFromIntent(intent) ?: return
        // Multi-part messages arrive as several PDUs from the same sender.
        val grouped = parts.groupBy { it.originatingAddress ?: "" }
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                for ((sender, msgs) in grouped) {
                    val body = msgs.joinToString("") { it.messageBody ?: "" }
                    val ts = msgs.first().timestampMillis
                    pipeline.enqueue(RawMessage(sender, body, LocalDateTime.ofInstant(Instant.ofEpochMilli(ts), RIYADH)))
                }
                Work.processNow(context)
            } finally {
                pending.finish()
            }
        }
    }
}

/** Reads historical SMS from the system inbox in pages (oldest first) so imports can resume. */
class SmsInboxReader(private val context: Context) {
    data class Row(val date: Long, val sender: String, val body: String)

    fun count(sinceMillis: Long): Int {
        if (!SmsAccess.canRead(context)) return 0
        context.contentResolver.query(
            Telephony.Sms.Inbox.CONTENT_URI, arrayOf(Telephony.Sms._ID),
            "${Telephony.Sms.DATE} > ?", arrayOf(sinceMillis.toString()), null,
        )?.use { return it.count }
        return 0
    }

    fun page(afterDate: Long, limit: Int): List<Row> {
        if (!SmsAccess.canRead(context)) return emptyList()
        val out = ArrayList<Row>(limit)
        context.contentResolver.query(
            Telephony.Sms.Inbox.CONTENT_URI,
            arrayOf(Telephony.Sms.DATE, Telephony.Sms.ADDRESS, Telephony.Sms.BODY),
            "${Telephony.Sms.DATE} > ?", arrayOf(afterDate.toString()),
            "${Telephony.Sms.DATE} ASC",
        )?.use { c ->
            while (c.moveToNext() && out.size < limit) {
                out += Row(c.getLong(0), c.getString(1) ?: "", c.getString(2) ?: "")
            }
        }
        return out
    }
}
