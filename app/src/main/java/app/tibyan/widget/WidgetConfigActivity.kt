package app.tibyan.widget

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.tibyan.ui.components.*
import app.tibyan.ui.theme.TibyanTheme
import app.tibyan.ui.screens.TChip

/**
 * Settings of one placed widget: look, what it shows, and the quick-add button. Opens when the widget is
 * added and again from the widget's long-press "Settings". Shows no financial data (a sample preview only),
 * so it does not need the app lock.
 */
class WidgetConfigActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val id = intent?.extras?.getInt(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID) ?: AppWidgetManager.INVALID_APPWIDGET_ID
        if (id == AppWidgetManager.INVALID_APPWIDGET_ID) { finish(); return }
        setResult(Activity.RESULT_CANCELED, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id))
        val start = WidgetPrefs.of(this, id)
        setContent {
            TibyanTheme {
                var theme by remember { mutableStateOf(start.theme) }
                var show by remember { mutableStateOf(start.show) }
                var quick by remember { mutableStateOf(start.quickAdd) }
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    Column(Modifier.verticalScroll(rememberScrollState()).padding(20.dp)) {
                        Text("إعدادات الويدجت", style = MaterialTheme.typography.headlineSmall)
                        Gap(16)
                        Preview(theme, show, quick)
                        Gap(20)
                        Text("الشكل", style = MaterialTheme.typography.titleMedium); Gap(6)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { WidgetPrefs.Theme.entries.forEach { t -> TChip(t.label, theme == t) { theme = t } } }
                        Gap(16)
                        Text("وش يعرض", style = MaterialTheme.typography.titleMedium); Gap(6)
                        WidgetPrefs.Show.entries.forEach { s ->
                            Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                                RadioButton(selected = show == s, onClick = { show = s }); Text(s.label)
                            }
                        }
                        Gap(12)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) { Text("زر «+ مصروف»", style = MaterialTheme.typography.titleMedium); Muted("يفتح الإدخال السريع مباشرة") }
                            Switch(quick, { quick = it })
                        }
                        Gap(24)
                        Button(onClick = {
                            WidgetPrefs.save(this@WidgetConfigActivity, id, WidgetPrefs.Config(theme, show, quick))
                            BudgetWidget.render(this@WidgetConfigActivity, AppWidgetManager.getInstance(this@WidgetConfigActivity), intArrayOf(id))
                            setResult(Activity.RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id))
                            finish()
                        }, Modifier.fillMaxWidth().height(52.dp)) { Text("حفظ") }
                        Gap(8)
                        Muted("لتغييرها لاحقًا: اضغط ضغطة طويلة على الويدجت ثم «الإعدادات».")
                    }
                }
            }
        }
    }
}

@Composable
private fun Preview(t: WidgetPrefs.Theme, show: WidgetPrefs.Show, quick: Boolean) {
    val bg = when (t) { WidgetPrefs.Theme.EMERALD -> Color(0xFF0B5D4B); WidgetPrefs.Theme.DARK -> Color(0xFF1B1F1E); WidgetPrefs.Theme.LIGHT -> Color(0xFFF4F1EA) }
    Column(Modifier.fillMaxWidth().height(150.dp).clip(RoundedCornerShape(24.dp)).background(bg).padding(18.dp), verticalArrangement = Arrangement.Center) {
        Text(if (show == WidgetPrefs.Show.TODAY) "باقي لك اليوم" else "المتبقي حتى الراتب", color = Color(t.muted), fontSize = 13.sp)
        Text(if (show == WidgetPrefs.Show.TODAY) "15 ر.س" else "240 ر.س", color = Color(t.text), fontSize = 32.sp, fontWeight = FontWeight.Bold)
        if (show == WidgetPrefs.Show.BOTH) Text("باقي لك اليوم 15 ر.س", color = Color(t.accent), fontSize = 14.sp)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("12 يوم على الراتب", color = Color(t.muted), fontSize = 12.sp, modifier = Modifier.weight(1f))
            if (quick) Text("+ مصروف", color = Color(t.buttonText), fontSize = 13.sp,
                modifier = Modifier.clip(RoundedCornerShape(50)).background(if (t == WidgetPrefs.Theme.EMERALD) Color(0xFFE3C77A) else Color(0xFF0B5D4B)).padding(horizontal = 12.dp, vertical = 6.dp))
        }
    }
}
