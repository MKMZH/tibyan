package app.tibyan

import android.graphics.Bitmap
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Surface
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import app.tibyan.ui.components.*
import app.tibyan.ui.theme.TibyanTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Draws the charts with sample data and saves PNGs (build/chart-previews) to look at them. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w400dp-h900dp-xxhdpi", application = android.app.Application::class)
class ChartsRenderTest {
    @get:Rule val rule = androidx.compose.ui.test.junit4.createAndroidComposeRule<androidx.activity.ComponentActivity>()

    @Test fun renderCharts() {
        rule.setContent {
            TibyanTheme {
                Surface(color = MaterialTheme.colorScheme.background) {
                    Column(Modifier.padding(16.dp).width(368.dp)) {
                        TCard {
                            BarChart((1..20).map { d -> Bar(if (d % 5 == 0 || d == 20) "$d" else "", listOf(4500L, 0, 12000, 2300, 800, 6100, 0, 1500)[d % 8] * 2, d == 20) },
                                guideMinor = 6000, guideLabel = "ميزانيتك اليومية 60 ر.س")
                        }
                        Gap(12)
                        TCard {
                            DonutChart(listOf(
                                Slice("الأقساط", 112545, Color(0xFFB00020)), Slice("البقالة", 104793, Color(0xFF4CAF50)),
                                Slice("التسوق", 33002, Color(0xFF7C4DFF)), Slice("المطاعم", 22646, Color(0xFFE57373)), Slice("الباقي", 26418, Color(0xFFBDBDBD))), 299404)
                        }
                        Gap(12)
                        TCard { BarChart(listOf(Bar("يول", 610000), Bar("أغس", 702000), Bar("سبت", 655000), Bar("أكت", 690000), Bar("نوف", 703200, true))) }
                    }
                }
            }
        }
        rule.waitForIdle()
        val root = rule.activity.window.decorView
        val bmp = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        root.draw(android.graphics.Canvas(bmp))
        val out = File("build/chart-previews").apply { mkdirs() }
        File(out, "charts.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
