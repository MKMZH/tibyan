package app.tibyan

import android.appwidget.AppWidgetManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.Bundle
import android.view.View
import androidx.test.core.app.ApplicationProvider
import app.tibyan.widget.BudgetWidget
import app.tibyan.widget.WidgetPrefs
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Draws the widget at several sizes into build/widget-previews (synthetic figures) to check the layout by eye. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "xxhdpi", application = android.app.Application::class)
class WidgetRenderTest {
    @Test fun renderSizes() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        WidgetPrefs.prefs(ctx).edit().putBoolean("has", true).putLong("remaining", 31_850).putLong("today", 1_450)
            .putLong("days", 14).putLong("cashIn", 1_000_000).putLong("cashOut", 620_000).putLong("spentToday", 900).putBoolean("hide", false).commit()
        val m = AppWidgetManager.getInstance(ctx)
        val out = File("build/widget-previews").apply { mkdirs() }
        val d = ctx.resources.displayMetrics.density
        data class S(val name: String, val w: Int, val h: Int, val theme: WidgetPrefs.Theme)
        for ((name, w, h, theme) in listOf(
            S("small", 180, 110, WidgetPrefs.Theme.EMERALD), S("medium", 260, 170, WidgetPrefs.Theme.DARK),
            S("tall", 260, 210, WidgetPrefs.Theme.EMERALD), S("large", 340, 250, WidgetPrefs.Theme.EMERALD), S("phone", 362, 258, WidgetPrefs.Theme.EMERALD), S("large_light", 340, 250, WidgetPrefs.Theme.LIGHT))) {
            val id = shadowOf(m).createWidget(BudgetWidget::class.java, R.layout.widget_budget)
            WidgetPrefs.save(ctx, id, WidgetPrefs.Config(theme, WidgetPrefs.Show.BOTH, true))
            m.updateAppWidgetOptions(id, Bundle().apply {
                putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, w); putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, h)
            })
            BudgetWidget.render(ctx, m, intArrayOf(id))
            val v = shadowOf(m).getViewFor(id)
            val pw = (w * d).toInt(); val ph = ((h) * d).toInt()
            v.measure(View.MeasureSpec.makeMeasureSpec(pw, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(ph, View.MeasureSpec.EXACTLY))
            v.layout(0, 0, pw, ph)
            val bmp = Bitmap.createBitmap(pw, ph, Bitmap.Config.ARGB_8888)
            Canvas(bmp).apply { drawColor(Color.rgb(90, 110, 140)); v.draw(this) }
            File(out, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }
}
