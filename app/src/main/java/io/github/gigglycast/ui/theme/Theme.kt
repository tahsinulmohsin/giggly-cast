package io.github.gigglycast.ui.theme

import android.provider.Settings
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Typography
import androidx.tv.material3.darkColorScheme
import io.github.gigglycast.R

/**
 * Giggly Gadgets design tokens (gigglygadgetsbd.com `:root[data-theme="dark"]`), mapped 1:1.
 * The TV lives in a living room, usually in the evening, so the dark set is the product theme.
 */
object Gg {
    // Brand
    val Red = Color(0xFFEE1C25)        // --gg-red: primary actions, signature arc
    val Red600 = Color(0xFFD0121A)     // --gg-red-600
    val RedInk = Color(0xFFFF6B71)     // --gg-red-ink (dark): red text on dark grounds (4.5:1+)
    val Red50 = Color(0xFF3A1517)      // --gg-red-50 (dark): error tint
    val GreenInk = Color(0xFF4FD18A)   // --gg-green-ink (dark): "ready" state
    val Green50 = Color(0xFF0F2A1C)    // --gg-green-50 (dark)

    // Neutrals (dark)
    val Deep = Color(0xFF08090A)       // --gg-deep
    val Bg = Color(0xFF0F1012)         // --gg-bg
    val Card = Color(0xFF17181B)       // --gg-card
    val Surface = Color(0xFF1D1E22)    // --gg-surface
    val Surface2 = Color(0xFF26272C)   // --gg-surface-2
    val Line = Color(0xFF2B2D33)       // --gg-line
    val Line2 = Color(0xFF3B3E45)      // --gg-line-2
    val Ink = Color(0xFFF3F4F6)        // --gg-ink (dark): headings, focused-pill ground
    val Text = Color(0xFFC8CAD0)       // --gg-text (dark): body
    val Muted = Color(0xFFA2A5AD)      // --gg-muted (dark): labels
    val InkOnLight = Color(0xFF141416) // --gg-ink (light): text on a focused white pill

    // Shape (--gg-r-sm / r / r-lg / r-xl)
    val RSm = 8.dp
    val R = 12.dp
    val RLg = 18.dp
    val RXl = 24.dp
}

/** --gg-ease / --gg-ease-inout and --gg-dur-1/2/3 from the site, reused for every transition. */
object Motion {
    val Ease = CubicBezierEasing(0.23f, 1f, 0.32f, 1f)
    val EaseInOut = CubicBezierEasing(0.77f, 0f, 0.175f, 1f)
    const val Dur1 = 120
    const val Dur2 = 180
    const val Dur3 = 260
}

/** Also used directly by the wordmark, which stays Poppins in every locale. */
val Poppins = FontFamily(
    Font(R.font.poppins_regular, FontWeight.Normal),
    Font(R.font.poppins_medium, FontWeight.Medium),
    Font(R.font.poppins_semibold, FontWeight.SemiBold),
    Font(R.font.poppins_bold, FontWeight.Bold),
)

private val HindSiliguri = FontFamily(
    Font(R.font.hind_siliguri_regular, FontWeight.Normal),
    Font(R.font.hind_siliguri_regular, FontWeight.Medium),
    Font(R.font.hind_siliguri_semibold, FontWeight.SemiBold),
    Font(R.font.hind_siliguri_semibold, FontWeight.Bold),
)

/** Poppins has no Bengali glyphs; with the Bangla locale the whole UI switches to Hind Siliguri. */
private fun typography(family: FontFamily, bangla: Boolean): Typography {
    // Bengali conjuncts need more line height than Latin.
    val lh = if (bangla) 1.45f else 1.25f
    fun s(size: Int, weight: FontWeight, tracking: Float = 0f) = TextStyle(
        fontFamily = family,
        fontWeight = weight,
        fontSize = size.sp,
        lineHeight = (size * lh).sp,
        letterSpacing = tracking.em,
    )
    // 10-foot scale: at 960x540 dp nothing readable drops below 16 sp; display stays under ~1/10 of height.
    return Typography(
        displayLarge = s(52, FontWeight.SemiBold, -0.02f),
        displayMedium = s(44, FontWeight.SemiBold, -0.02f),
        displaySmall = s(36, FontWeight.SemiBold, -0.015f),
        headlineLarge = s(32, FontWeight.SemiBold, -0.01f),
        headlineMedium = s(28, FontWeight.SemiBold),
        headlineSmall = s(24, FontWeight.SemiBold),
        titleLarge = s(22, FontWeight.SemiBold),
        titleMedium = s(19, FontWeight.Medium),
        titleSmall = s(17, FontWeight.Medium),
        bodyLarge = s(19, FontWeight.Normal),
        bodyMedium = s(17, FontWeight.Normal),
        bodySmall = s(16, FontWeight.Normal),
        labelLarge = s(17, FontWeight.Medium),
        labelMedium = s(16, FontWeight.Medium),
        labelSmall = s(16, FontWeight.Medium, 0.01f),
    )
}

private val ColorScheme = darkColorScheme(
    primary = Gg.Red,
    onPrimary = Color.White,
    secondary = Gg.Ink,
    onSecondary = Gg.InkOnLight,
    background = Gg.Bg,
    onBackground = Gg.Ink,
    surface = Gg.Card,
    onSurface = Gg.Ink,
    surfaceVariant = Gg.Surface,
    onSurfaceVariant = Gg.Text,
    border = Gg.Line2,
    error = Gg.RedInk,
    onError = Gg.InkOnLight,
)

/** True when the user turned animations off (Developer options / Accessibility "Remove animations"). */
val LocalReducedMotion = staticCompositionLocalOf { false }

@Composable
fun GigglyCastTheme(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val locale = LocalConfiguration.current.locales[0]
    val bangla = locale.language == "bn"
    val type = remember(bangla) { typography(if (bangla) HindSiliguri else Poppins, bangla) }
    val reduced = remember {
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }
    CompositionLocalProvider(LocalReducedMotion provides reduced) {
        MaterialTheme(colorScheme = ColorScheme, typography = type, content = content)
    }
}
