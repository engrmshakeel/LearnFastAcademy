package site.learnfastacademy.app.ui.theme

import android.os.Build
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// Learn Fast Academy v1.2 brand: vivid indigo → violet with warm amber and fresh teal accents.
private val Indigo = Color(0xFF4F46E5)
private val IndigoLight = Color(0xFFA5B4FC)
private val Violet = Color(0xFF7C3AED)
private val Amber = Color(0xFFD97706)
private val AmberLight = Color(0xFFFCD34D)
private val Teal = Color(0xFF0D9488)
private val TealLight = Color(0xFF5EEAD4)

private val Light = lightColorScheme(
    primary = Indigo, onPrimary = Color.White, primaryContainer = Color(0xFFE0E7FF), onPrimaryContainer = Color(0xFF1E1B4B),
    secondary = Amber, onSecondary = Color.White, secondaryContainer = Color(0xFFFEF3C7), onSecondaryContainer = Color(0xFF451A03),
    tertiary = Teal, onTertiary = Color.White, tertiaryContainer = Color(0xFFCCFBF1), onTertiaryContainer = Color(0xFF042F2E),
    background = Color(0xFFF5F6FB), onBackground = Color(0xFF111827),
    surface = Color(0xFFF5F6FB), onSurface = Color(0xFF111827),
    surfaceVariant = Color(0xFFE6E8F2), onSurfaceVariant = Color(0xFF4B5563),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFFBFBFE), surfaceContainer = Color(0xFFF0F1F8),
    surfaceContainerHigh = Color(0xFFEAECF5), surfaceContainerHighest = Color(0xFFE3E5F0),
    outline = Color(0xFFCBD0DC), outlineVariant = Color(0xFFE2E5EE),
    error = Color(0xFFDC2626), errorContainer = Color(0xFFFEE2E2), onErrorContainer = Color(0xFF7F1D1D),
)

private val Dark = darkColorScheme(
    primary = IndigoLight, onPrimary = Color(0xFF1E1B4B), primaryContainer = Color(0xFF3730A3), onPrimaryContainer = Color(0xFFE0E7FF),
    secondary = AmberLight, onSecondary = Color(0xFF451A03), secondaryContainer = Color(0xFF78350F), onSecondaryContainer = Color(0xFFFEF3C7),
    tertiary = TealLight, onTertiary = Color(0xFF042F2E), tertiaryContainer = Color(0xFF115E59), onTertiaryContainer = Color(0xFFCCFBF1),
    background = Color(0xFF0F1020), onBackground = Color(0xFFE5E7EB),
    surface = Color(0xFF0F1020), onSurface = Color(0xFFE5E7EB),
    surfaceVariant = Color(0xFF2A2C42), onSurfaceVariant = Color(0xFFB4B8C8),
    surfaceContainerLowest = Color(0xFF0B0C18), surfaceContainerLow = Color(0xFF16182B), surfaceContainer = Color(0xFF1B1D32),
    surfaceContainerHigh = Color(0xFF23253C), surfaceContainerHighest = Color(0xFF2C2E47),
    outline = Color(0xFF4B4F68), outlineVariant = Color(0xFF34364E),
    error = Color(0xFFF87171), errorContainer = Color(0xFF7F1D1D), onErrorContainer = Color(0xFFFEE2E2),
)

/** Semantic colours used for marks, statuses and charts. */
object LfaColors {
    val Success = Color(0xFF16A34A)
    val Warning = Color(0xFFF59E0B)
    val Danger = Color(0xFFDC2626)
    val Info = Color(0xFF2563EB)
    val Gold = Color(0xFFFFC107)
    val Silver = Color(0xFFB0BEC5)
    val Bronze = Color(0xFFBF8A5A)
}

/** Gradients for headers, stat cards and icon bubbles. */
object LfaGradients {
    val Hero = Brush.linearGradient(listOf(Color(0xFF4F46E5), Color(0xFF7C3AED), Color(0xFFC026D3)))
    val HeroDark = Brush.linearGradient(listOf(Color(0xFF312E81), Color(0xFF4C1D95), Color(0xFF701A75)))
    val Ocean = listOf(Color(0xFF2563EB), Color(0xFF06B6D4))
    val Sunset = listOf(Color(0xFFF59E0B), Color(0xFFEF4444))
    val Mint = listOf(Color(0xFF10B981), Color(0xFF0D9488))
    val Grape = listOf(Color(0xFF8B5CF6), Color(0xFFD946EF))
    val Rose = listOf(Color(0xFFF43F5E), Color(0xFFF97316))
    val Royal = listOf(Color(0xFF4F46E5), Color(0xFF7C3AED))
    val all = listOf(Ocean, Sunset, Mint, Grape, Rose, Royal)
    fun brush(colors: List<Color>) = Brush.linearGradient(colors)
}

/** True when the dark colour scheme is active (for picking gradients). */
val LocalDarkTheme = staticCompositionLocalOf { false }

private val AppTypography = Typography().let { t ->
    t.copy(
        displaySmall = t.displaySmall.copy(fontWeight = FontWeight.Bold),
        headlineLarge = t.headlineLarge.copy(fontWeight = FontWeight.Bold),
        headlineMedium = t.headlineMedium.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.2).sp),
        headlineSmall = t.headlineSmall.copy(fontWeight = FontWeight.Bold),
        titleLarge = t.titleLarge.copy(fontWeight = FontWeight.Bold),
        titleMedium = t.titleMedium.copy(fontWeight = FontWeight.SemiBold),
        titleSmall = t.titleSmall.copy(fontWeight = FontWeight.SemiBold),
        labelLarge = t.labelLarge.copy(fontWeight = FontWeight.SemiBold),
        labelSmall = t.labelSmall.copy(fontSize = 11.sp),
    )
}

private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp),
)

/**
 * Keeps layouts readable on every phone (v1.2 screen-size fix):
 * - very large "Font size" settings are capped at 130 % so text no longer overflows cards and buttons;
 * - on narrow screens or a large "Display size" (smallest width under 360 dp) everything is scaled
 *   down slightly so the UI lays out as on a standard 360 dp phone instead of clipping.
 */
@Composable
fun AdaptiveDensity(content: @Composable () -> Unit) {
    val density = LocalDensity.current
    val smallest = LocalConfiguration.current.smallestScreenWidthDp
    val scale = if (smallest in 1 until 360) (smallest / 360f).coerceAtLeast(0.8f) else 1f
    val fontScale = density.fontScale.coerceAtMost(1.3f)
    CompositionLocalProvider(LocalDensity provides Density(density.density * scale, fontScale), content = content)
}

@Composable
fun LfaTheme(darkTheme: Boolean, dynamicColor: Boolean = false, content: @Composable () -> Unit) {
    val ctx = LocalContext.current
    val scheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= 31 -> if (darkTheme) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
        darkTheme -> Dark
        else -> Light
    }
    CompositionLocalProvider(LocalDarkTheme provides darkTheme) {
        MaterialTheme(colorScheme = scheme, typography = AppTypography, shapes = AppShapes) {
            AdaptiveDensity(content)
        }
    }
}
