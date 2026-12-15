package app.tibyan.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import app.tibyan.MainActivity
import app.tibyan.R
import app.tibyan.data.LedgerRepository
import app.tibyan.ui.components.Fmt

/**
 * Home-screen widget: remaining until salary and today's budget. It shows only what was last computed
 * (cached in private prefs, refreshed after each processed message, daily, and when the app opens), so
 * it never needs to open the encrypted database itself. With "hide amounts" on, figures are masked.
 */
class BudgetWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = render(context, manager, ids)

    companion object {
        private const val PREFS = "tibyan_widget"

        suspend fun refresh(context: Context, ledger: LedgerRepository, hide: Boolean) {
            val s = runCatching { ledger.snapshot() }.getOrNull() ?: return
            val b = s.budget
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString("remaining", b?.let { Fmt.sar(it.freeToSpendMinor, false, false) } ?: "—")
                .putString("today", b?.let { Fmt.sar(it.remainingTodayMinor, false, false) } ?: "—")
                .putString("days", b?.let { "${it.days} يوم للراتب" } ?: "")
                .putBoolean("hide", hide)
                .apply()
            val m = AppWidgetManager.getInstance(context)
            render(context, m, m.getAppWidgetIds(ComponentName(context, BudgetWidget::class.java)))
        }

        private fun render(context: Context, manager: AppWidgetManager, ids: IntArray) {
            if (ids.isEmpty()) return
            val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val hide = p.getBoolean("hide", false)
            val open = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            ids.forEach { id ->
                val v = RemoteViews(context.packageName, R.layout.widget_budget)
                v.setTextViewText(R.id.w_remaining, if (hide) "••••" else p.getString("remaining", "افتح التطبيق"))
                v.setTextViewText(R.id.w_today, if (hide) "اليوم ••••" else "اليوم: " + p.getString("today", "—"))
                v.setTextViewText(R.id.w_days, p.getString("days", ""))
                v.setOnClickPendingIntent(R.id.w_root, open)
                manager.updateAppWidget(id, v)
            }
        }
    }
}
