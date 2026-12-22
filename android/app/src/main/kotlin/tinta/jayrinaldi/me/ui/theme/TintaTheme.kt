package tinta.jayrinaldi.me.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/**
 * Tinta dark-studio palette tokens matching the physical 6-color E-Ink display hardware.
 */
object TintaColors {
    val Obsidian = Color(0xFF0E1013)
    val ElevatedCard = Color(0xFF171A1F)
    val SurfaceVariant = Color(0xFF21262D)
    val WarmPaperBezel = Color(0xFFE8E6DF)
    val Amber = Color(0xFFF59E0B)
    val OnAmber = Color(0xFF14110B)
    val TextPrimary = Color(0xFFF3F4F6)
    val TextSecondary = Color(0xFF9CA3AF)
    val Hairline = Color(0xFF2A3038)
    val ErrorRed = Color(0xFFEF4444)
    val ConnectedGreen = Color(0xFF22C55E)

    // Physical 6-color E-Ink ink tokens
    val InkBlack = Color(0xFF2E2931)
    val InkWhite = Color(0xFFBEC4C6)
    val InkYellow = Color(0xFFCEC116)
    val InkRed = Color(0xFF90331F)
    val InkGreen = Color(0xFF4A6452)
    val InkBlue = Color(0xFF1651A6)
}

private val TintaDarkColorScheme =
    darkColorScheme(
        primary = TintaColors.Amber,
        onPrimary = TintaColors.OnAmber,
        secondary = TintaColors.WarmPaperBezel,
        onSecondary = TintaColors.Obsidian,
        background = TintaColors.Obsidian,
        onBackground = TintaColors.TextPrimary,
        surface = TintaColors.ElevatedCard,
        onSurface = TintaColors.TextPrimary,
        surfaceVariant = TintaColors.SurfaceVariant,
        onSurfaceVariant = TintaColors.TextSecondary,
        outline = TintaColors.Hairline,
        error = TintaColors.ErrorRed,
        onError = Color.White,
    )

private val TintaTypography = Typography()

@Composable
fun TintaTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = TintaDarkColorScheme,
        typography = TintaTypography,
        content = content,
    )
}
