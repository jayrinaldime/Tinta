package tinta.jayrinaldi.me.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

enum class ThemeMode(
    val label: String,
    val storageKey: String,
) {
    SYSTEM("System", "system"),
    LIGHT("Light", "light"),
    DARK("Dark", "dark"),
    ;

    companion object {
        fun fromStorageKey(key: String?): ThemeMode = entries.firstOrNull { it.storageKey == key } ?: SYSTEM
    }
}

/**
 * Tinta Warm Paper & Pastel Ink light palette inspired by the physical E-Ink paper feel
 * and the brand splash artwork, paired with a cohesive Obsidian & Pastel Ink dark palette.
 */
object TintaColors {
    // Light — Warm Paper
    val WarmPaper = Color(0xFFF6F2E9)
    val SoftLinen = Color(0xFFEDE7DA)
    val CrispPaperCard = Color(0xFFFFFDF9)
    val WarmPaperBezel = Color(0xFFE8E6DF)
    val InkCharcoal = Color(0xFF1C2327)
    val MutedInk = Color(0xFF5B636A)
    val WarmHairline = Color(0xFFD8D0C0)
    val SoftHairline = Color(0xFFE5DEC9)

    val SlateBlue = Color(0xFF4A79A5)
    val SoftSkyInk = Color(0xFFDCE7F1)
    val OchreGold = Color(0xFFDFB456)
    val SoftOchre = Color(0xFFF6E9C8)
    val SageGreen = Color(0xFF678E75)
    val SoftSage = Color(0xFFDCE9E0)
    val Terracotta = Color(0xFFC8614B)
    val SoftTerracotta = Color(0xFFF5DDD7)

    // Dark — Obsidian Studio with Pastel Ink accents
    val DarkObsidian = Color(0xFF111418)
    val DarkSurface = Color(0xFF191E24)
    val DarkSurfaceVariant = Color(0xFF232931)
    val DarkTextPrimary = Color(0xFFF2EFE9)
    val DarkTextSecondary = Color(0xFF9EA6AE)
    val DarkHairline = Color(0xFF2E3640)
    val DarkSoftHairline = Color(0xFF242B34)

    val DarkSlateBlue = Color(0xFF7FAAD1)
    val DarkSlateContainer = Color(0xFF223447)
    val DarkOchreGold = Color(0xFFE6C373)
    val DarkOchreContainer = Color(0xFF3E331D)
    val DarkSageGreen = Color(0xFF88B497)
    val DarkSageContainer = Color(0xFF213428)
    val DarkTerracotta = Color(0xFFE0836E)
    val DarkTerracottaContainer = Color(0xFF402520)

    // Physical 6-color E-Ink ink tokens
    val InkBlack = Color(0xFF2E2931)
    val InkWhite = Color(0xFFBEC4C6)
    val InkYellow = Color(0xFFCEC116)
    val InkRed = Color(0xFF90331F)
    val InkGreen = Color(0xFF4A6452)
    val InkBlue = Color(0xFF1651A6)
}

private val TintaLightColorScheme =
    lightColorScheme(
        primary = TintaColors.SlateBlue,
        onPrimary = TintaColors.CrispPaperCard,
        primaryContainer = TintaColors.SoftSkyInk,
        onPrimaryContainer = TintaColors.InkCharcoal,
        secondary = TintaColors.OchreGold,
        onSecondary = TintaColors.InkCharcoal,
        secondaryContainer = TintaColors.SoftOchre,
        onSecondaryContainer = TintaColors.InkCharcoal,
        tertiary = TintaColors.SageGreen,
        onTertiary = TintaColors.CrispPaperCard,
        tertiaryContainer = TintaColors.SoftSage,
        onTertiaryContainer = TintaColors.InkCharcoal,
        background = TintaColors.WarmPaper,
        onBackground = TintaColors.InkCharcoal,
        surface = TintaColors.CrispPaperCard,
        onSurface = TintaColors.InkCharcoal,
        surfaceVariant = TintaColors.SoftLinen,
        onSurfaceVariant = TintaColors.MutedInk,
        outline = TintaColors.WarmHairline,
        outlineVariant = TintaColors.SoftHairline,
        error = TintaColors.Terracotta,
        onError = TintaColors.CrispPaperCard,
        errorContainer = TintaColors.SoftTerracotta,
        onErrorContainer = TintaColors.InkCharcoal,
    )

private val TintaDarkColorScheme =
    darkColorScheme(
        primary = TintaColors.DarkSlateBlue,
        onPrimary = TintaColors.DarkObsidian,
        primaryContainer = TintaColors.DarkSlateContainer,
        onPrimaryContainer = TintaColors.DarkTextPrimary,
        secondary = TintaColors.DarkOchreGold,
        onSecondary = TintaColors.DarkObsidian,
        secondaryContainer = TintaColors.DarkOchreContainer,
        onSecondaryContainer = TintaColors.DarkTextPrimary,
        tertiary = TintaColors.DarkSageGreen,
        onTertiary = TintaColors.DarkObsidian,
        tertiaryContainer = TintaColors.DarkSageContainer,
        onTertiaryContainer = TintaColors.DarkTextPrimary,
        background = TintaColors.DarkObsidian,
        onBackground = TintaColors.DarkTextPrimary,
        surface = TintaColors.DarkSurface,
        onSurface = TintaColors.DarkTextPrimary,
        surfaceVariant = TintaColors.DarkSurfaceVariant,
        onSurfaceVariant = TintaColors.DarkTextSecondary,
        outline = TintaColors.DarkHairline,
        outlineVariant = TintaColors.DarkSoftHairline,
        error = TintaColors.DarkTerracotta,
        onError = TintaColors.DarkObsidian,
        errorContainer = TintaColors.DarkTerracottaContainer,
        onErrorContainer = TintaColors.DarkTextPrimary,
    )

private val TintaTypography = Typography()

@Composable
fun TintaTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    content: @Composable () -> Unit,
) {
    val useDark =
        when (themeMode) {
            ThemeMode.SYSTEM -> isSystemInDarkTheme()
            ThemeMode.LIGHT -> false
            ThemeMode.DARK -> true
        }
    MaterialTheme(
        colorScheme = if (useDark) TintaDarkColorScheme else TintaLightColorScheme,
        typography = TintaTypography,
        content = content,
    )
}
