package app.tibyan.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.sp
import app.tibyan.R

// ── Tibyan design system ───────────────────────────────────────────────────────────────────────────
// Brand: deep teal for trust; gold only as a small accent. Money colours carry meaning (income green,
// expense red used sparingly for overspending/negative states, not for every purchase).
val Emerald = Color(0xFF0B7668)
val EmeraldDeep = Color(0xFF123B36)
val EmeraldSoft = Color(0xFFDDEFEB)
val Gold = Color(0xFFB98A2E)
val GoldSoft = Color(0xFFF6EDDA)
val Positive = Color(0xFF16865A)
val Negative = Color(0xFFC94B50)
val Warning = Color(0xFFB77917)

/** Colours that differ between light and dark beyond the Material scheme. */
data class MoneyColors(val income: Color, val expense: Color, val warning: Color, val hero: Color, val heroText: Color, val border: Color)
private val LightMoney = MoneyColors(Positive, Negative, Warning, EmeraldDeep, Color.White, Color(0xFFE7ECEF))
private val DarkMoney = MoneyColors(Color(0xFF47D69B), Color(0xFFFF7B80), Color(0xFFE6B45A), Color(0xFF16302C), Color(0xFFF4F7F8), Color(0xFF243338))
val LocalMoney = staticCompositionLocalOf { LightMoney }

/** 8dp grid. */
object AppSpacing { const val xs = 4; const val s = 8; const val m = 12; const val l = 16; const val xl = 20; const val xxl = 24; const val x3 = 32; const val x4 = 40 }
object AppRadius { const val s = 10; const val m = 14; const val l = 20; const val xl = 28 }

val Plex = FontFamily(
    Font(R.font.ibm_plex_sans_arabic_regular, FontWeight.Normal),
    Font(R.font.ibm_plex_sans_arabic_medium, FontWeight.Medium),
    Font(R.font.ibm_plex_sans_arabic_semibold, FontWeight.SemiBold),
    Font(R.font.ibm_plex_sans_arabic_bold, FontWeight.Bold),
)

// Tabular figures so amounts line up in lists.
private fun t(size: Int, w: FontWeight, lh: Int = (size * 1.45).toInt()) = TextStyle(fontFamily = Plex, fontSize = size.sp, fontWeight = w, lineHeight = lh.sp, fontFeatureSettings = "tnum")

private val Type = Typography(
    displayMedium = t(40, FontWeight.SemiBold, 50),
    displaySmall = t(32, FontWeight.SemiBold, 42),
    headlineMedium = t(24, FontWeight.SemiBold, 34),
    headlineSmall = t(22, FontWeight.SemiBold, 30),
    titleLarge = t(19, FontWeight.SemiBold),
    titleMedium = t(16, FontWeight.SemiBold),
    titleSmall = t(14, FontWeight.Medium),
    bodyLarge = t(16, FontWeight.Normal),
    bodyMedium = t(14, FontWeight.Normal),
    bodySmall = t(12, FontWeight.Normal),
    labelLarge = t(14, FontWeight.Medium),
    labelMedium = t(12, FontWeight.Medium),
    labelSmall = t(11, FontWeight.Medium),
)

private val Light = lightColorScheme(
    primary = Emerald, onPrimary = Color.White, primaryContainer = EmeraldSoft, onPrimaryContainer = EmeraldDeep,
    secondary = EmeraldDeep, onSecondary = Color.White, secondaryContainer = Color(0xFFE3ECEA), onSecondaryContainer = EmeraldDeep,
    tertiary = Gold, onTertiary = Color.White, tertiaryContainer = GoldSoft, onTertiaryContainer = Color(0xFF3D2F0C),
    background = Color(0xFFF6F8F9), onBackground = Color(0xFF142524),
    surface = Color.White, onSurface = Color(0xFF142524),
    surfaceVariant = Color(0xFFEEF2F4), onSurfaceVariant = Color(0xFF5B6B7E),
    surfaceContainer = Color(0xFFF1F4F6), surfaceContainerHigh = Color(0xFFE9EEF1), surfaceContainerLow = Color(0xFFF8FAFB),
    outline = Color(0xFFD3DBE0), outlineVariant = Color(0xFFE7ECEF),
    error = Negative,
)

private val Dark = darkColorScheme(
    primary = Color(0xFF42D3B1), onPrimary = Color(0xFF00382D), primaryContainer = Color(0xFF0F3A33), onPrimaryContainer = Color(0xFFBDEFE2),
    secondary = Color(0xFF9FD8CB), onSecondary = Color(0xFF0B1215), secondaryContainer = Color(0xFF1B282D), onSecondaryContainer = Color(0xFFD8EDE8),
    tertiary = Color(0xFFE6C27A), onTertiary = Color(0xFF2B2108), tertiaryContainer = Color(0xFF3A2F14), onTertiaryContainer = GoldSoft,
    background = Color(0xFF0B1215), onBackground = Color(0xFFF4F7F8),
    surface = Color(0xFF131D21), onSurface = Color(0xFFF4F7F8),
    surfaceVariant = Color(0xFF1B282D), onSurfaceVariant = Color(0xFF9BAEB5),
    surfaceContainer = Color(0xFF162226), surfaceContainerHigh = Color(0xFF1B282D), surfaceContainerLow = Color(0xFF10191C),
    outline = Color(0xFF2C3B41), outlineVariant = Color(0xFF223035),
    error = Color(0xFFFF7B80),
)

val LocalHideAmounts = staticCompositionLocalOf { false }

@Composable
fun TibyanTheme(darkMode: String = "system", hideAmounts: Boolean = false, content: @Composable () -> Unit) {
    val dark = when (darkMode) { "dark" -> true; "light" -> false; else -> isSystemInDarkTheme() }
    val scheme = if (dark) Dark else Light
    MaterialTheme(colorScheme = scheme, typography = Type) {
        // Arabic-first: the whole app is RTL regardless of system language. Default text colour follows the
        // theme everywhere (screens drawn without a Surface, like onboarding, otherwise get black text).
        CompositionLocalProvider(
            LocalLayoutDirection provides LayoutDirection.Rtl, LocalHideAmounts provides hideAmounts,
            LocalMoney provides if (dark) DarkMoney else LightMoney,
            androidx.compose.material3.LocalContentColor provides scheme.onBackground,
        ) {
            content()
        }
    }
}
