package app.tibyan

import android.appwidget.AppWidgetManager
import android.content.Context
import android.view.View
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import app.tibyan.widget.BudgetWidget
import app.tibyan.widget.WidgetPrefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class WidgetTest {
    private val ctx = ApplicationProvider.getApplicationContext<Context>()

    private fun place(): Pair<Int, View> {
        val m = shadowOf(AppWidgetManager.getInstance(ctx))
        val id = m.createWidget(BudgetWidget::class.java, R.layout.widget_budget)
        AppWidgetManager.getInstance(ctx).updateAppWidgetOptions(id, android.os.Bundle().apply {
            putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 260); putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 170)
        })
        return id to m.getViewFor(id)
    }

    private fun data(today: Long) = WidgetPrefs.prefs(ctx).edit().putBoolean("has", true).putLong("remaining", 24_000)
        .putLong("today", today).putLong("days", 12).putLong("cashIn", 1_000_000).putLong("cashOut", 620_000)
        .putLong("spentToday", 4_500).putBoolean("hide", false).commit()

    @Test fun overspentTodayIsWordedNotNegative() {
        data(-200)
        val (id, _) = place()
        BudgetWidget.render(ctx, AppWidgetManager.getInstance(ctx), intArrayOf(id))
        val v = shadowOf(AppWidgetManager.getInstance(ctx)).getViewFor(id)
        assertTrue(v.findViewById<TextView>(R.id.w_main).text.contains("240"))
        val l2 = v.findViewById<TextView>(R.id.w_line2).text.toString()
        assertTrue(l2, l2.startsWith("تجاوزت") && !l2.contains("-"))
    }

    @Test fun perWidgetOptionsApply() {
        data(1_500)
        val (id, _) = place()
        WidgetPrefs.save(ctx, id, WidgetPrefs.Config(WidgetPrefs.Theme.LIGHT, WidgetPrefs.Show.TODAY, quickAdd = false))
        BudgetWidget.render(ctx, AppWidgetManager.getInstance(ctx), intArrayOf(id))
        val v = shadowOf(AppWidgetManager.getInstance(ctx)).getViewFor(id)
        assertEquals("باقي لك اليوم", v.findViewById<TextView>(R.id.w_label).text.toString())
        assertTrue(v.findViewById<TextView>(R.id.w_main).text.contains("15"))
        assertEquals(View.GONE, v.findViewById<View>(R.id.w_actions).visibility)
    }

    @Test fun bigWidgetShowsProgressStatsAndThreeButtons() {
        data(1_500)
        val (id, _) = place()
        val m = AppWidgetManager.getInstance(ctx)
        m.updateAppWidgetOptions(id, android.os.Bundle().apply {
            putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 320); putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 260)
        })
        BudgetWidget.render(ctx, m, intArrayOf(id))
        val v = shadowOf(m).getViewFor(id)
        assertEquals(View.VISIBLE, v.findViewById<View>(R.id.w_bar_box).visibility)
        assertTrue(v.findViewById<TextView>(R.id.w_bar_cap).text.contains("62"))
        assertEquals(View.VISIBLE, v.findViewById<View>(R.id.w_stats).visibility)
        assertTrue(v.findViewById<TextView>(R.id.w_s2v).text.contains("45"))
        assertEquals(View.VISIBLE, v.findViewById<View>(R.id.w_income).visibility)
    }

    @Test fun smallWidgetKeepsOnlyTheEssentials() {
        assertEquals(BudgetWidget.Companion.Fit(line2 = false, bar = false, stats = false, actions = 1, big = 24f, shortLabel = true, wideCaption = false), BudgetWidget.fit(150, 110))
    }
}
