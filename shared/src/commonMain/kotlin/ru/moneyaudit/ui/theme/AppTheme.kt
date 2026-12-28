package ru.moneyaudit.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.pow

/**
 * Палитра из дизайн-референса: глубокий ночной фон, светлые кластеры-панели,
 * плитки и один коралловый акцент. Токены одни для Android и iOS.
 */
@Immutable
data class AppColors(
    val base: Color,
    val panel: Color,
    val tile: Color,
    val tileSelected: Color,
    val outline: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val accent: Color,
    val accentText: Color,
    val rejected: Color,
)

val DarkPalette = AppColors(
    base = Color(0xFF14151F),
    panel = Color(0xFF232432),
    tile = Color(0xFF2C2D3D),
    tileSelected = Color(0xFF3B3D52),
    outline = Color(0xFF34364A),
    textPrimary = Color(0xFFEEEFF4),
    textSecondary = Color(0xFF9B9DB0),
    accent = Color(0xFFE4572E),
    accentText = Color(0xFFFF8A63),
    rejected = Color(0xFF7A7C92),
)

val LocalAppColors = staticCompositionLocalOf { DarkPalette }

object AppSpacing {
    val xs = 4.dp
    val s = 8.dp
    val m = 12.dp
    val l = 16.dp
    val xl = 24.dp
}

object AppRadii {
    val tile = 20.dp
    val panel = 28.dp
    val button = 16.dp
}

/** Проверка контраста — не «на глаз», а тестом (ThemeContrastTest). */
object AppContrast {
    fun ratio(first: Color, second: Color): Double {
        val a = relativeLuminance(first)
        val b = relativeLuminance(second)
        val lighter = maxOf(a, b)
        val darker = minOf(a, b)
        return (lighter + 0.05) / (darker + 0.05)
    }

    private fun relativeLuminance(color: Color): Double {
        fun channel(value: Float): Double {
            val linear = if (value <= 0.03928f) value.toDouble() / 12.92 else ((value + 0.055f) / 1.055f).toDouble().pow(2.4)
            return linear
        }
        return 0.2126 * channel(color.red) + 0.7152 * channel(color.green) + 0.0722 * channel(color.blue)
    }
}

private fun appTypography(colors: AppColors) = Typography(
    displayLarge = TextStyle(
        fontSize = 36.sp,
        lineHeight = 38.sp,
        fontWeight = FontWeight.Light,
        color = colors.textPrimary,
    ),
    headlineSmall = TextStyle(
        fontSize = 20.sp,
        lineHeight = 24.sp,
        fontWeight = FontWeight.Medium,
        color = colors.textPrimary,
    ),
    bodyMedium = TextStyle(
        fontSize = 15.sp,
        lineHeight = 20.sp,
        color = colors.textPrimary,
    ),
    bodySmall = TextStyle(
        fontSize = 13.sp,
        lineHeight = 18.sp,
        color = colors.textSecondary,
    ),
    labelLarge = TextStyle(
        fontSize = 15.sp,
        fontWeight = FontWeight.Medium,
        color = colors.textPrimary,
    ),
    labelSmall = TextStyle(
        fontSize = 12.sp,
        color = colors.textSecondary,
    ),
)

@Composable
fun AppTheme(content: @Composable () -> Unit) {
    val colors = DarkPalette
    androidx.compose.runtime.CompositionLocalProvider(LocalAppColors provides colors) {
        MaterialTheme(
            colorScheme = darkColorScheme(
                primary = colors.accent,
                onPrimary = colors.base,
                secondary = colors.accentText,
                background = colors.base,
                onBackground = colors.textPrimary,
                surface = colors.panel,
                onSurface = colors.textPrimary,
                surfaceVariant = colors.tile,
                onSurfaceVariant = colors.textSecondary,
                outline = colors.outline,
            ),
            typography = appTypography(colors),
            shapes = Shapes(
                small = RoundedCornerShape(AppRadii.button),
                medium = RoundedCornerShape(AppRadii.tile),
                large = RoundedCornerShape(AppRadii.panel),
            ),
            content = content,
        )
    }
}
