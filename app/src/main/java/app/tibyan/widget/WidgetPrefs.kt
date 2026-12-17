package app.tibyan.widget

import android.content.Context
import app.tibyan.R

/** Per-widget appearance, chosen in [WidgetConfigActivity]. */
object WidgetPrefs {
    fun prefs(ctx: Context) = ctx.getSharedPreferences("tibyan_widget", Context.MODE_PRIVATE)

    /** [chip] is the soft background of the days badge, stat boxes and secondary buttons. */
    enum class Theme(val label: String, val background: Int, val text: Int, val muted: Int, val accent: Int, val warn: Int, val button: Int, val buttonText: Int, val chip: Int, val track: Int) {
        EMERALD("زمردي", R.drawable.widget_bg, 0xFFFFFFFF.toInt(), 0xCCFFFFFF.toInt(), 0xFFE3C77A.toInt(), 0xFFFFB4A2.toInt(), R.drawable.widget_btn_gold, 0xFF0B3D31.toInt(), R.drawable.widget_chip_on_dark, 0x33FFFFFF),
        DARK("داكن", R.drawable.widget_bg_dark, 0xFFFFFFFF.toInt(), 0xB3FFFFFF.toInt(), 0xFF5DCAA5.toInt(), 0xFFFF8A80.toInt(), R.drawable.widget_btn_emerald, 0xFFFFFFFF.toInt(), R.drawable.widget_chip_on_dark, 0x33FFFFFF),
        LIGHT("فاتح", R.drawable.widget_bg_light, 0xFF10221D.toInt(), 0x9910221D.toInt(), 0xFF0B5D4B.toInt(), 0xFFC62828.toInt(), R.drawable.widget_btn_emerald, 0xFFFFFFFF.toInt(), R.drawable.widget_chip_on_light, 0x220B5D4B),
    }

    enum class Show(val label: String) { BOTH("المتبقي + اليوم"), REMAINING("المتبقي حتى الراتب فقط"), TODAY("ميزانية اليوم فقط") }

    data class Config(val theme: Theme, val show: Show, val quickAdd: Boolean)

    fun of(ctx: Context, id: Int): Config {
        val p = prefs(ctx)
        return Config(
            runCatching { Theme.valueOf(p.getString("w_${id}_theme", null) ?: "") }.getOrDefault(Theme.EMERALD),
            runCatching { Show.valueOf(p.getString("w_${id}_show", null) ?: "") }.getOrDefault(Show.BOTH),
            p.getBoolean("w_${id}_quick", true),
        )
    }

    fun save(ctx: Context, id: Int, c: Config) = prefs(ctx).edit()
        .putString("w_${id}_theme", c.theme.name).putString("w_${id}_show", c.show.name).putBoolean("w_${id}_quick", c.quickAdd).apply()
}
