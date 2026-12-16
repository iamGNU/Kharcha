package app.fin.sms

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/** Colours beyond Material's: status words and the chart hues (colour-blind checked; see ../android Ui.java). */
internal class Extra(val good: Color, val warn: Color, val muted: Color, val line: Color, val soft: Color,
            val blue: Color, val orange: Color, val aqua: Color, val grey: Color)

internal val LocalExtra = staticCompositionLocalOf<Extra> { error("no theme") }
internal val X: Extra @Composable get() = LocalExtra.current

@Composable
internal fun KharchaTheme(content: @Composable () -> Unit) {
    val night = isSystemInDarkTheme()
    val scheme = if (night) darkColorScheme(
        primary = Color(0xFF4493F8), onPrimary = Color.White, primaryContainer = Color(0xFF15233A),
        onPrimaryContainer = Color(0xFFE6EDF3), background = Color(0xFF0D1117), onBackground = Color(0xFFE6EDF3),
        surface = Color(0xFF161B22), onSurface = Color(0xFFE6EDF3), surfaceVariant = Color(0xFF21262D),
        onSurfaceVariant = Color(0xFF8B949E), surfaceContainer = Color(0xFF161B22), surfaceContainerLow = Color(0xFF161B22),
        surfaceContainerHigh = Color(0xFF21262D), surfaceContainerHighest = Color(0xFF21262D),
        outline = Color(0xFF30363D), outlineVariant = Color(0xFF30363D), error = Color(0xFFF85149),
        secondaryContainer = Color(0xFF15233A), onSecondaryContainer = Color(0xFFE6EDF3),
        inverseSurface = Color(0xFFE6EDF3), inverseOnSurface = Color(0xFF0D1117), inversePrimary = Color(0xFF1F6FEB))
    else lightColorScheme(
        primary = Color(0xFF1F6FEB), onPrimary = Color.White, primaryContainer = Color(0xFFEAF1FE),
        onPrimaryContainer = Color(0xFF1B1F24), background = Color(0xFFF6F7F9), onBackground = Color(0xFF1B1F24),
        surface = Color.White, onSurface = Color(0xFF1B1F24), surfaceVariant = Color(0xFFF0F2F5),
        onSurfaceVariant = Color(0xFF6A737D), surfaceContainer = Color.White, surfaceContainerLow = Color.White,
        surfaceContainerHigh = Color(0xFFF0F2F5), surfaceContainerHighest = Color(0xFFF0F2F5),
        outline = Color(0xFFD0D7DE), outlineVariant = Color(0xFFE3E6EA), error = Color(0xFFCF222E),
        secondaryContainer = Color(0xFFEAF1FE), onSecondaryContainer = Color(0xFF1B1F24),
        inverseSurface = Color(0xFF1B1F24), inverseOnSurface = Color(0xFFF6F7F9), inversePrimary = Color(0xFF4493F8))
    val extra = if (night) Extra(Color(0xFF3FB950), Color(0xFFD29922), Color(0xFF8B949E), Color(0xFF30363D), Color(0xFF21262D),
        Color(0xFF338CED), Color(0xFFE76624), Color(0xFF00A888), Color(0xFF656C76))
    else Extra(Color(0xFF1A7F37), Color(0xFF9A6700), Color(0xFF6A737D), Color(0xFFE3E6EA), Color(0xFFF0F2F5),
        Color(0xFF257DE0), Color(0xFFF47230), Color(0xFF00B894), Color(0xFF6A737D))
    CompositionLocalProvider(LocalExtra provides extra) {
        MaterialTheme(colorScheme = scheme, shapes = Shapes(small = RoundedCornerShape(10.dp),
            medium = RoundedCornerShape(16.dp), large = RoundedCornerShape(20.dp), extraLarge = RoundedCornerShape(28.dp)),
            content = content)
    }
}
