package app.tibyan.notify

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import app.tibyan.MainActivity
import app.tibyan.R

/**
 * Local notifications only. By default no amounts or bank details are shown, and notifications are
 * VISIBILITY_PRIVATE so the lock screen shows only a generic line.
 */
object Notifier {
    private const val CH_TX = "transactions"
    private const val CH_BUDGET = "budget"
    private const val CH_DAILY = "daily_summary"

    fun createChannels(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH_TX, "العمليات المالية", NotificationManager.IMPORTANCE_DEFAULT))
        nm.createNotificationChannel(NotificationChannel(CH_BUDGET, "تنبيهات الميزانية", NotificationManager.IMPORTANCE_HIGH))
        nm.createNotificationChannel(NotificationChannel(CH_DAILY, "الملخص اليومي", NotificationManager.IMPORTANCE_LOW))
    }

    /**
     * After a purchase/income on the main account: what happened and what is left today. Amounts show only
     * on an unlocked phone (VISIBILITY_PRIVATE + a generic public version for the lock screen).
     */
    fun spending(context: Context, title: String, text: String, overBudget: Boolean) =
        post(context, if (overBudget) CH_BUDGET else CH_TX, if (overBudget) 1002 else 1001, title, text)

    fun dailySummary(context: Context, text: String) = post(context, CH_DAILY, 1003, "ملخص يومك", text)

    fun salaryReport(context: Context, text: String) = post(context, CH_DAILY, 1004, "نزل الراتب 🎉", text)

    private fun post(context: Context, channel: String, id: Int, title: String, text: String) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val pi = PendingIntent.getActivity(
            context, id, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val public = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_launcher_fg).setContentTitle("تِبيان").setContentText("تحديث مالي جديد").build()
        val n = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_launcher_fg)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(public)
            .setContentIntent(pi)
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(context).notify(id, n)
    }

    fun newTransactions(context: Context, booked: Int, review: Int) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val text = buildString {
            if (booked > 0) append("تم تسجيل $booked عملية جديدة")
            if (review > 0) { if (isNotEmpty()) append(" • "); append("$review تحتاج إلى مراجعة") }
        }
        val pi = PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val public = NotificationCompat.Builder(context, CH_TX)
            .setSmallIcon(R.drawable.ic_launcher_fg).setContentTitle("تِبيان").setContentText("تحديث مالي جديد").build()
        val n = NotificationCompat.Builder(context, CH_TX)
            .setSmallIcon(R.drawable.ic_launcher_fg)
            .setContentTitle("تِبيان")
            .setContentText(text)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(public)
            .setContentIntent(pi)
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(context).notify(1001, n)
    }
}
