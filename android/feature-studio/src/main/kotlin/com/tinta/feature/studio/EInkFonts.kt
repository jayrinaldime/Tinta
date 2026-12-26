package com.tinta.feature.studio

import android.content.Context
import android.graphics.Typeface
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.core.content.res.ResourcesCompat
import com.tinta.core.model.TextFont
import java.util.concurrent.ConcurrentHashMap

/**
 * Bundled SIL OFL EN+JP fonts for razor-sharp meme, headline, serif, cute, and mono text overlays.
 */
object EInkFonts {
    val Meme: FontFamily = FontFamily(Font(R.font.dela_gothic_one))
    val Clean: FontFamily = FontFamily(Font(R.font.noto_sans_jp_bold))
    val Serif: FontFamily = FontFamily(Font(R.font.shippori_mincho_bold))
    val Cute: FontFamily = FontFamily(Font(R.font.m_plus_rounded_1c_bold))
    val Mono: FontFamily = FontFamily.Monospace

    private val typefaceCache = ConcurrentHashMap<TextFont, Typeface>()

    fun composeFontFamily(font: TextFont): FontFamily =
        when (font) {
            TextFont.MEME -> Meme
            TextFont.CLEAN -> Clean
            TextFont.SERIF -> Serif
            TextFont.CUTE -> Cute
            TextFont.MONO -> Mono
        }

    fun androidTypeface(
        context: Context,
        font: TextFont,
    ): Typeface =
        typefaceCache.computeIfAbsent(font) { key ->
            val appCtx = context.applicationContext ?: context
            when (key) {
                TextFont.MEME -> ResourcesCompat.getFont(appCtx, R.font.dela_gothic_one) ?: Typeface.DEFAULT_BOLD
                TextFont.CLEAN -> ResourcesCompat.getFont(appCtx, R.font.noto_sans_jp_bold) ?: Typeface.DEFAULT_BOLD
                TextFont.SERIF -> ResourcesCompat.getFont(appCtx, R.font.shippori_mincho_bold) ?: Typeface.SERIF
                TextFont.CUTE -> ResourcesCompat.getFont(appCtx, R.font.m_plus_rounded_1c_bold) ?: Typeface.DEFAULT_BOLD
                TextFont.MONO -> Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            }
        }
}
