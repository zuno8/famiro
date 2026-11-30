package famiro.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

@Immutable
data class Palette(
    val locked: Color,
    val unlocked: Color,
    val unknown: Color,
    val accent: Color,
    val danger: Color,
    val muted: Color,
    val free: Color,
    val ending: Color,
)

private val LightPalette = Palette(
    locked = Color(0xFF17A673),
    unlocked = Color(0xFFE8892B),
    unknown = Color(0xFF9AA3B2),
    accent = Color(0xFF17A673),
    danger = Color(0xFFD93F45),
    muted = Color(0xFF6B7280),
    free = Color(0xFF2F6FDB),
    ending = Color(0xFFD08A00),
)

private val DarkPalette = Palette(
    locked = Color(0xFF2CC78E),
    unlocked = Color(0xFFF5A24A),
    unknown = Color(0xFF6E7787),
    accent = Color(0xFF2CC78E),
    danger = Color(0xFFFF6B70),
    muted = Color(0xFF8A93A3),
    free = Color(0xFF6FA0FF),
    ending = Color(0xFFF2B33D),
)

val LocalPalette = staticCompositionLocalOf { LightPalette }

@Composable
fun FamiroTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val scheme = if (dark) {
        darkColorScheme(
            primary = Color(0xFF2CC78E),
            background = Color(0xFF0D1015),
            surface = Color(0xFF161A21),
            surfaceContainer = Color(0xFF161A21),
            surfaceContainerHigh = Color(0xFF1B2029),
            surfaceContainerHighest = Color(0xFF222833),
            onBackground = Color(0xFFE9ECF2),
            onSurface = Color(0xFFE9ECF2),
            onSurfaceVariant = Color(0xFF8A93A3),
            outline = Color(0xFF3A4250),
        )
    } else {
        lightColorScheme(
            primary = Color(0xFF17A673),
            background = Color(0xFFF5F6FA),
            surface = Color.White,
            surfaceContainer = Color.White,
            surfaceContainerHigh = Color.White,
            surfaceContainerHighest = Color(0xFFEDEFF4),
            onBackground = Color(0xFF12151C),
            onSurface = Color(0xFF12151C),
            onSurfaceVariant = Color(0xFF6B7280),
            outline = Color(0xFFC9CED8),
        )
    }
    CompositionLocalProvider(LocalPalette provides if (dark) DarkPalette else LightPalette) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}
