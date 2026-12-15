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

val Emerald = Color(0xFF0B5D4B)
val EmeraldDeep = Color(0xFF073F33)
val EmeraldSoft = Color(0xFFDCEDE7)
val Gold = Color(0xFFC9A55A)
val GoldSoft = Color(0xFFF5ECD7)
val Positive = Color(0xFF1B8A5A)
val Negative = Color(0xFFC0392B)

val Plex = FontFamily(
    Font(R.font.ibm_plex_sans_arabic_regular, FontWeight.Normal),
    Font(R.font.ibm_plex_sans_arabic_medium, FontWeight.Medium),
    Font(R.font.ibm_plex_sans_arabic_semibold, FontWeight.SemiBold),
    Font(R.font.ibm_plex_sans_arabic_bold, FontWeight.Bold),
)

private fun t(size: Int, w: FontWeight, lh: Int = (size * 1.45).toInt()) = TextStyle(fontFamily = Plex, fontSize = size.sp, fontWeight = w, lineHeight = lh.sp)

private val Type = Typography(
    displaySmall = t(34, FontWeight.Bold, 44),
    headlineMedium = t(26, FontWeight.Bold, 36),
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
    secondary = Gold, onSecondary = Color(0xFF2B2108), secondaryContainer = GoldSoft, onSecondaryContainer = Color(0xFF3D2F0C),
    background = Color(0xFFF7F7F4), onBackground = Color(0xFF15191A),
    surface = Color.White, onSurface = Color(0xFF15191A),
    surfaceVariant = Color(0xFFEFF0EC), onSurfaceVariant = Color(0xFF5B6360),
    surfaceContainer = Color(0xFFF1F2EE), surfaceContainerHigh = Color(0xFFEAEBE6),
    outline = Color(0xFFD5D8D2), outlineVariant = Color(0xFFE6E8E3),
    error = Negative,
)

/** True AMOLED dark: pure black background, near-black cards. */
private val Dark = darkColorScheme(
    primary = Color(0xFF4FC3A1), onPrimary = Color(0xFF00271E), primaryContainer = Color(0xFF0D3B31), onPrimaryContainer = Color(0xFFBFEBDD),
    secondary = Gold, onSecondary = Color(0xFF2B2108), secondaryContainer = Color(0xFF3A2F14), onSecondaryContainer = GoldSoft,
    background = Color.Black, onBackground = Color(0xFFEDEFEC),
    surface = Color(0xFF0F1110), onSurface = Color(0xFFEDEFEC),
    surfaceVariant = Color(0xFF1A1D1C), onSurfaceVariant = Color(0xFFA6ADA9),
    surfaceContainer = Color(0xFF141716), surfaceContainerHigh = Color(0xFF1C201E),
    outline = Color(0xFF2E3331), outlineVariant = Color(0xFF242927),
    error = Color(0xFFFF8A80),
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
            androidx.compose.material3.LocalContentColor provides scheme.onBackground,
        ) {
            content()
        }
    }
}
