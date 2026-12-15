package app.tibyan.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import app.tibyan.MainActivity
import app.tibyan.R
import app.tibyan.data.LedgerRepository
import app.tibyan.ui.components.Fmt

/**
 * Home-screen widget: remaining until salary and today's budget, with a quick-add button.
 * It shows the figures last computed by the app (cached in private prefs, refreshed after each processed
 * message, daily, and whenever the app shows Home), so it never opens the encrypted database itself.
 * Each placed widget has its own look (theme, what to show, quick-add button) set in [WidgetConfigActivity].
 */
class BudgetWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = render(context, manager, ids)

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, newOptions: Bundle) =
        render(context, manager, intArrayOf(id))

    override fun onDeleted(context: Context, ids: IntArray) {
        val e = WidgetPrefs.prefs(context).edit()
        ids.forEach { id -> listOf("theme", "show", "quick").forEach { e.remove("w_${id}_$it") } }
        e.apply()
    }

    companion object {
        const val ACTION_QUICK_ADD = "app.tibyan.action.QUICK_ADD"

        suspend fun refresh(context: Context, ledger: LedgerRepository, hide: Boolean) {
            val s = runCatching { ledger.snapshot() }.getOrNull() ?: return
            val b = s.budget
            WidgetPrefs.prefs(context).edit()
                .putBoolean("has", b != null)
                .putLong("remaining", b?.freeToSpendMinor ?: 0)
                .putLong("today", b?.remainingTodayMinor ?: 0)
                .putLong("spentToday", s.todaySpentMinor)
                .putLong("days", b?.days ?: 0L)
                .putBoolean("hide", hide)
                .apply()
            update(context)
        }

        fun update(context: Context) {
            val m = AppWidgetManager.getInstance(context)
            render(context, m, m.getAppWidgetIds(ComponentName(context, BudgetWidget::class.java)))
        }

        private fun sar(m: Long) = Fmt.sar(m, false, false)

        fun render(context: Context, manager: AppWidgetManager, ids: IntArray) {
            if (ids.isEmpty()) return
            val p = WidgetPrefs.prefs(context)
            val has = p.getBoolean("has", false)
            val hide = p.getBoolean("hide", false)
            val remaining = p.getLong("remaining", 0)
            val today = p.getLong("today", 0)
            val days = runCatching { p.getLong("days", 0) }.getOrDefault(0L)
            ids.forEach { id ->
                val cfg = WidgetPrefs.of(context, id)
                val t = cfg.theme
                val v = RemoteViews(context.packageName, R.layout.widget_budget)
                v.setInt(R.id.w_root, "setBackgroundResource", t.background)
                // Bigger text on bigger widgets.
                val opts = manager.getAppWidgetOptions(id)
                val h = opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 110)
                val big = when { h >= 200 -> 40f; h >= 150 -> 34f; else -> 28f }

                val showToday = cfg.show == WidgetPrefs.Show.TODAY
                v.setTextViewText(R.id.w_label, if (showToday) "باقي لك اليوم" else "المتبقي حتى الراتب")
                val main = when {
                    !has -> "افتح التطبيق"
                    hide -> "••••"
                    showToday -> sar(today.coerceAtLeast(0))
                    else -> sar(remaining)
                }
                v.setTextViewText(R.id.w_main, main)
                v.setTextViewTextSize(R.id.w_main, TypedValue.COMPLEX_UNIT_SP, if (!has) 20f else big)

                // Second line: today's budget in plain words (never a bare negative number).
                val line2 = when {
                    !has || hide -> ""
                    cfg.show == WidgetPrefs.Show.BOTH && today < 0 -> "تجاوزت ميزانية اليوم بـ ${sar(-today)}"
                    cfg.show == WidgetPrefs.Show.BOTH -> "باقي لك اليوم ${sar(today)}"
                    showToday && today < 0 -> "تجاوزت اليوم بـ ${sar(-today)}"
                    showToday -> "حتى الراتب ${sar(remaining)}"
                    else -> ""
                }
                v.setTextViewText(R.id.w_line2, line2)
                v.setViewVisibility(R.id.w_line2, if (line2.isEmpty()) View.GONE else View.VISIBLE)
                v.setTextColor(R.id.w_line2, if (today < 0 && has && !hide) t.warn else t.accent)
                v.setTextViewText(R.id.w_days, if (has) "$days يوم على الراتب" else "")
                v.setTextColor(R.id.w_label, t.muted); v.setTextColor(R.id.w_main, t.text); v.setTextColor(R.id.w_days, t.muted)

                val open = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
                v.setOnClickPendingIntent(R.id.w_root, open)
                v.setViewVisibility(R.id.w_add, if (cfg.quickAdd) View.VISIBLE else View.GONE)
                v.setInt(R.id.w_add, "setBackgroundResource", t.button)
                v.setTextColor(R.id.w_add, t.buttonText)
                val add = PendingIntent.getActivity(context, 1, Intent(context, MainActivity::class.java).setAction(ACTION_QUICK_ADD)
                    .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
                v.setOnClickPendingIntent(R.id.w_add, add)
                manager.updateAppWidget(id, v)
            }
        }
    }
}
