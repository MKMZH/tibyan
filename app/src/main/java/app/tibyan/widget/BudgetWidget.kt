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

        const val EXTRA_KIND = "kind"

        suspend fun refresh(context: Context, ledger: LedgerRepository, hide: Boolean) {
            val s = runCatching { ledger.snapshot() }.getOrNull() ?: return
            val b = s.budget
            WidgetPrefs.prefs(context).edit()
                .putBoolean("has", b != null)
                .putLong("remaining", b?.freeToSpendMinor ?: 0)
                .putLong("today", b?.remainingTodayMinor ?: 0)
                .putLong("daily", b?.dailyBudgetMinor ?: 0)
                .putLong("spentToday", s.todaySpentMinor)
                .putLong("days", b?.days ?: 0L)
                .putLong("cashIn", s.cashInMinor)
                .putLong("cashOut", s.cashOutMinor)
                .putBoolean("hide", hide)
                .apply()
            update(context)
        }

        fun update(context: Context) {
            val m = AppWidgetManager.getInstance(context)
            render(context, m, m.getAppWidgetIds(ComponentName(context, BudgetWidget::class.java)))
        }

        private fun sar(m: Long) = Fmt.sar(m, false, false)

        /** Which parts fit, from the widget's size in dp (launchers report min/max; portrait uses minWidth x maxHeight). */
        data class Fit(val line2: Boolean, val bar: Boolean, val stats: Boolean, val actions: Int, val big: Float, val shortLabel: Boolean, val wideCaption: Boolean, val scale: Float = 1f)

        fun fit(widthDp: Int, heightDp: Int): Fit = Fit(
            line2 = heightDp >= 140,
            bar = heightDp >= 200,
            stats = heightDp >= 240,
            actions = when { widthDp >= 250 -> 3; widthDp >= 170 -> 2; else -> 1 },
            big = when { heightDp >= 240 -> 38f; heightDp >= 140 -> 30f; else -> 24f },
            shortLabel = widthDp < 220,
            wideCaption = widthDp >= 300,
            // A big widget grows its text and boxes instead of leaving empty bands.
            scale = if (heightDp >= 240) minOf(heightDp / 195f, widthDp / 260f, 1.5f).coerceAtLeast(1f) else 1f,
        )

        private fun quick(context: Context, kind: String, code: Int) = PendingIntent.getActivity(context, code,
            Intent(context, MainActivity::class.java).setAction(ACTION_QUICK_ADD).putExtra(EXTRA_KIND, kind)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

        fun render(context: Context, manager: AppWidgetManager, ids: IntArray) {
            if (ids.isEmpty()) return
            val p = WidgetPrefs.prefs(context)
            val has = p.getBoolean("has", false)
            val hide = p.getBoolean("hide", false)
            val remaining = p.getLong("remaining", 0)
            val today = p.getLong("today", 0)
            val spentToday = p.getLong("spentToday", 0)
            val days = runCatching { p.getLong("days", 0) }.getOrDefault(0L)
            val cashIn = p.getLong("cashIn", 0)
            val cashOut = p.getLong("cashOut", 0)
            ids.forEach { id ->
                val cfg = WidgetPrefs.of(context, id)
                val t = cfg.theme
                val v = RemoteViews(context.packageName, R.layout.widget_budget)
                v.setInt(R.id.w_root, "setBackgroundResource", t.background)
                val opts = manager.getAppWidgetOptions(id)
                val f = fit(opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 180).takeIf { it > 0 } ?: 180,
                    opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 0).takeIf { it > 0 }
                        ?: opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 110).takeIf { it > 0 } ?: 110)
                val show = has && !hide

                val showToday = cfg.show == WidgetPrefs.Show.TODAY
                v.setTextViewText(R.id.w_label, when {
                    showToday -> if (f.shortLabel) "باقي اليوم" else "باقي لك اليوم"
                    else -> if (f.shortLabel) "المتبقي" else "المتبقي حتى الراتب"
                })
                val pad = { dp: Int -> (dp * context.resources.displayMetrics.density).toInt() }
                if (!f.line2) {
                    v.setViewPadding(R.id.w_root, pad(14), pad(8), pad(14), pad(8))
                    listOf(R.id.w_add, R.id.w_cash, R.id.w_income).forEach { v.setViewPadding(it, 0, pad(4), 0, pad(4)) }
                    if (android.os.Build.VERSION.SDK_INT >= 31) v.setViewLayoutMargin(R.id.w_actions, RemoteViews.MARGIN_TOP, 4f, TypedValue.COMPLEX_UNIT_DIP)
                }
                val main = when {
                    !has -> "افتح التطبيق"
                    hide -> "••••"
                    showToday -> sar(today.coerceAtLeast(0))
                    else -> sar(remaining)
                }
                v.setTextViewText(R.id.w_main, main)
                val k = f.scale
                val sp = { id: Int, base: Float -> v.setTextViewTextSize(id, TypedValue.COMPLEX_UNIT_SP, base * k) }
                // The amount gets as big as the width allows for its length.
                v.setTextViewTextSize(R.id.w_main, TypedValue.COMPLEX_UNIT_SP, if (!has) 20f * k else minOf(f.big * k, if (main.length > 9) 44f else 54f))
                sp(R.id.w_label, 14f); sp(R.id.w_days, 12f); sp(R.id.w_line2, 14f); sp(R.id.w_bar_cap, 12f)
                listOf(R.id.w_s1c, R.id.w_s2c).forEach { sp(it, 11.5f) }
                listOf(R.id.w_s1v, R.id.w_s2v).forEach { sp(it, 17f) }
                listOf(R.id.w_add, R.id.w_cash, R.id.w_income).forEach { sp(it, 13.5f) }
                if (k > 1f) {
                    val p = { d: Float -> (d * k * context.resources.displayMetrics.density).toInt() }
                    v.setViewPadding(R.id.w_days, p(10f), p(3f), p(10f), p(3f))
                    listOf(R.id.w_s1, R.id.w_s2).forEach { v.setViewPadding(it, p(10f), p(9f), p(10f), p(9f)) }
                    listOf(R.id.w_add, R.id.w_cash, R.id.w_income).forEach { v.setViewPadding(it, 0, p(9f), 0, p(9f)) }
                    if (android.os.Build.VERSION.SDK_INT >= 31) v.setViewLayoutHeight(R.id.w_bar, 7f * k, TypedValue.COMPLEX_UNIT_DIP)
                }

                // Second line: today's budget in plain words (never a bare negative number). On big widgets the
                // stat boxes say it, so the line only remains for the overspent warning.
                val line2 = when {
                    !show || !f.line2 -> ""
                    today < 0 -> "تجاوزت ميزانية اليوم بـ ${sar(-today)}"
                    f.stats -> ""
                    cfg.show == WidgetPrefs.Show.BOTH -> "باقي لك اليوم ${sar(today)}"
                    showToday -> "حتى الراتب ${sar(remaining)}"
                    else -> ""
                }
                v.setTextViewText(R.id.w_line2, line2)
                v.setViewVisibility(R.id.w_line2, if (line2.isEmpty()) View.GONE else View.VISIBLE)
                v.setTextColor(R.id.w_line2, if (today < 0 && show) t.warn else t.accent)
                v.setTextViewText(R.id.w_days, if (has) "$days يوم للراتب" else "تِبيان")
                v.setInt(R.id.w_days, "setBackgroundResource", t.chip)
                v.setTextColor(R.id.w_label, t.muted); v.setTextColor(R.id.w_main, t.text); v.setTextColor(R.id.w_days, t.text)

                // Cycle spending against what came in this cycle.
                val pct = if (cashIn > 0) (cashOut * 100 / cashIn).toInt().coerceIn(0, 100) else 0
                val barOn = f.bar && show && cashIn > 0
                v.setViewVisibility(R.id.w_bar_box, if (barOn) View.VISIBLE else View.GONE)
                if (barOn) {
                    v.setProgressBar(R.id.w_bar, 100, pct, false)
                    if (android.os.Build.VERSION.SDK_INT >= 31) {
                        v.setColorStateList(R.id.w_bar, "setProgressTintList", android.content.res.ColorStateList.valueOf(if (pct >= 90) t.warn else t.accent))
                        v.setColorStateList(R.id.w_bar, "setProgressBackgroundTintList", android.content.res.ColorStateList.valueOf(t.track))
                    }
                    v.setTextViewText(R.id.w_bar_cap, "صرفت $pct٪ من دخل الدورة" + if (f.wideCaption) " (${sar(cashOut)} من ${sar(cashIn)})" else "")
                    v.setTextColor(R.id.w_bar_cap, t.muted)
                }

                val statsOn = f.stats && show
                v.setViewVisibility(R.id.w_stats, if (statsOn) View.VISIBLE else View.GONE)
                if (statsOn) {
                    v.setInt(R.id.w_s1, "setBackgroundResource", t.chip); v.setInt(R.id.w_s2, "setBackgroundResource", t.chip)
                    if (showToday) { v.setTextViewText(R.id.w_s1c, "حتى الراتب"); v.setTextViewText(R.id.w_s1v, sar(remaining)) }
                    else { v.setTextViewText(R.id.w_s1c, "باقي لك اليوم"); v.setTextViewText(R.id.w_s1v, sar(today.coerceAtLeast(0))) }
                    v.setTextViewText(R.id.w_s2c, "صرفت اليوم"); v.setTextViewText(R.id.w_s2v, sar(spentToday))
                    listOf(R.id.w_s1c, R.id.w_s2c).forEach { v.setTextColor(it, t.muted) }
                    v.setTextColor(R.id.w_s1v, if (!showToday && today <= 0) t.warn else t.text); v.setTextColor(R.id.w_s2v, t.text)
                }

                val open = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
                v.setOnClickPendingIntent(R.id.w_root, open)
                v.setViewVisibility(R.id.w_actions, if (cfg.quickAdd) View.VISIBLE else View.GONE)
                v.setInt(R.id.w_add, "setBackgroundResource", t.button)
                v.setTextColor(R.id.w_add, t.buttonText)
                v.setOnClickPendingIntent(R.id.w_add, quick(context, "EXPENSE", 1))
                listOf(R.id.w_cash to ("CASH" to 2), R.id.w_income to ("INCOME" to 3)).forEachIndexed { i, (vid, k) ->
                    val on = f.actions >= i + 2
                    v.setViewVisibility(vid, if (on) View.VISIBLE else View.GONE)
                    v.setViewVisibility(if (i == 0) R.id.w_sp1 else R.id.w_sp2, if (on) View.VISIBLE else View.GONE)
                    v.setInt(vid, "setBackgroundResource", t.chip); v.setTextColor(vid, t.text)
                    v.setOnClickPendingIntent(vid, quick(context, k.first, k.second))
                }
                manager.updateAppWidget(id, v)
            }
        }
    }
}
