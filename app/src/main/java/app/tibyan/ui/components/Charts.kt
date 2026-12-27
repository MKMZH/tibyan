package app.tibyan.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.padding

/** Simple, dependency-free charts drawn with Canvas. All amounts are minor units (halalas). */

data class Bar(val label: String, val value: Long, val highlight: Boolean = false, val detail: String = label)

/** Vertical bars with a label under each; tap a bar to see its value (the highlighted one shows first). */
@Composable
fun BarChart(bars: List<Bar>, modifier: Modifier = Modifier, height: Int = 150, guideMinor: Long? = null, guideLabel: String? = null, highlightPrefix: String = "") {
    if (bars.isEmpty()) return
    val max = (bars.maxOf { it.value }.coerceAtLeast(guideMinor ?: 0)).coerceAtLeast(1)
    val primary = MaterialTheme.colorScheme.primary
    val soft = primary.copy(alpha = 0.30f)
    val guide = MaterialTheme.colorScheme.tertiary
    var selected by androidx.compose.runtime.remember(bars) { androidx.compose.runtime.mutableStateOf(bars.indexOfFirst { it.highlight }) }
    val grow = androidx.compose.runtime.remember(bars) { androidx.compose.animation.core.Animatable(0f) }
    androidx.compose.runtime.LaunchedEffect(bars) { grow.animateTo(1f, androidx.compose.animation.core.tween(280)) }
    Column(modifier) {
        val sel = bars.getOrNull(selected)
        Text(
            if (sel != null) (if (sel.highlight && highlightPrefix.isNotEmpty()) highlightPrefix else sel.detail + ": ") + money(sel.value, false) else " ",
            style = MaterialTheme.typography.labelLarge, color = primary,
        )
        Spacer(Modifier.height(6.dp))
        Canvas(
            Modifier.fillMaxWidth().height(height.dp).pointerInput(bars) {
                detectTapGestures { p ->
                    val slot = size.width.toFloat() / bars.size
                    // RTL: first item on the right.
                    selected = (bars.size - 1 - (p.x / slot).toInt()).coerceIn(0, bars.size - 1)
                }
            }
        ) {
            val n = bars.size
            val slot = size.width / n
            val w = (slot * 0.62f).coerceAtMost(40.dp.toPx())
            bars.forEachIndexed { i, b ->
                val x = size.width - (i + 1) * slot + (slot - w) / 2
                val h = (b.value.toFloat() / max) * size.height * grow.value
                drawRoundRect(if (i == selected || (selected < 0 && b.highlight)) primary else soft, Offset(x, size.height - h), Size(w, h.coerceAtLeast(2f)), CornerRadius((w / 3).coerceAtMost(6.dp.toPx())))
            }
            guideMinor?.let { g ->
                val y = size.height - (g.toFloat() / max) * size.height
                drawLine(guide, Offset(0f, y), Offset(size.width, y), strokeWidth = 1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 10f)))
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
            bars.forEach { b -> Text(b.label, Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.Center, maxLines = 1, softWrap = false, fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        guideLabel?.let {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(10.dp, 2.dp).background(guide)); Spacer(Modifier.width(6.dp)); Muted(it)
            }
        }
    }
}

data class Slice(val label: String, val value: Long, val color: Color)

/** Donut with a legend; the centre shows the total. */
@Composable
fun DonutChart(slices: List<Slice>, total: Long, modifier: Modifier = Modifier) {
    val sum = slices.sumOf { it.value }.coerceAtLeast(1)
    val track = MaterialTheme.colorScheme.surfaceVariant
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(140.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                val stroke = 22.dp.toPx()
                val d = size.minDimension - stroke
                val tl = Offset((size.width - d) / 2, (size.height - d) / 2)
                drawArc(track, 0f, 360f, false, tl, Size(d, d), style = Stroke(stroke))
                var start = -90f
                slices.forEach { s ->
                    val sweep = 360f * s.value / sum
                    drawArc(s.color, start, (sweep - 1.5f).coerceAtLeast(0.5f), false, tl, Size(d, d), style = Stroke(stroke))
                    start += sweep
                }
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Muted("المجموع")
                Text(money(total, false), style = MaterialTheme.typography.titleSmall)
            }
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            slices.forEach { s ->
                Row(Modifier.padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(10.dp).background(s.color, CircleShape)); Spacer(Modifier.width(6.dp))
                    Text(s.label, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, maxLines = 1)
                    Text("${(s.value * 100 / sum)}%", style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}
