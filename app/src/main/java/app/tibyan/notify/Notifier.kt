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

    fun createChannels(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH_TX, "العمليات المالية", NotificationManager.IMPORTANCE_DEFAULT))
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
