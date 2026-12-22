package app.tibyan

import android.graphics.Bitmap
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.tibyan.data.LedgerRepository.PlanKind
import app.tibyan.data.LedgerRepository.PlanLine
import app.tibyan.data.LedgerRepository.SpendingPlan
import app.tibyan.ui.screens.PlanCard
import app.tibyan.ui.theme.TibyanTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.LocalDate

/** Draws the monthly plan card with synthetic figures (build/chart-previews/plan.png). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w400dp-h1400dp-xxhdpi", application = android.app.Application::class)
class PlanRenderTest {
    @get:Rule val rule = androidx.compose.ui.test.junit4.createAndroidComposeRule<androidx.activity.ComponentActivity>()

    @Test fun renderPlan() {
        val lines = listOf(
            PlanLine("installments", "الأقساط", PlanKind.FIXED, 300_000, 300_000, 300_000),
            PlanLine("grocery", "البقالة والتموينات", PlanKind.ESSENTIAL, 100_000, 95_000, 40_000),
            PlanLine("fuel", "الوقود", PlanKind.ESSENTIAL, 40_000, 38_000, 12_000),
            PlanLine("restaurants", "المطاعم", PlanKind.FLEXIBLE, 150_000, 95_000, 101_000),
            PlanLine("cafes", "المقاهي", PlanKind.FLEXIBLE, 30_000, 19_000, 4_000),
        )
        val p = SpendingPlan(LocalDate.of(2026, 11, 26), LocalDate.of(2026, 12, 27), 800_000, 620_000, 100_000,
            547_000, 253_000, 0, 7_900, 31, lines, emptyList())
        rule.setContent {
            TibyanTheme { Surface(color = MaterialTheme.colorScheme.background) {
                Column(Modifier.padding(16.dp).width(368.dp).verticalScroll(rememberScrollState())) {
                    PlanCard(100_000L to p, 0, {}, {}, {})
                }
            } }
        }
        rule.waitForIdle()
        val root = rule.activity.window.decorView
        val bmp = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        root.draw(android.graphics.Canvas(bmp))
        val out = File("build/chart-previews").apply { mkdirs() }
        File(out, "plan.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
