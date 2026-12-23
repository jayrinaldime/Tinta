package com.tinta.core.eink

import com.tinta.core.model.CanvasBackground
import com.tinta.core.model.DitherAlgorithm
import com.tinta.core.model.GradientDirection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CanvasBackgroundRendererTest {
    @Test
    fun solidFillProducesExactDimensionsAndUniformColor() {
        val w = 24
        val h = 32
        val pixels = CanvasBackgroundRenderer.renderSolidArgb(w, h, "#FF0000")
        assertEquals(w * h, pixels.size)
        val expected = packArgb(255, 0, 0)
        assertTrue(pixels.all { it == expected })
    }

    @Test
    fun verticalTwoStopGradientInterpolatesTopToBottom() {
        val w = 16
        val h = 16
        val pixels =
            CanvasBackgroundRenderer.renderGradientArgb(
                width = w,
                height = h,
                colorsHex = listOf("#000000", "#FFFFFF"),
                direction = GradientDirection.VERTICAL,
            )
        assertEquals(packArgb(0, 0, 0), pixels[0])
        assertEquals(packArgb(255, 255, 255), pixels[(h - 1) * w])
        val midRed = argbRed(pixels[(h / 2) * w])
        assertTrue("Expected midtone red near 128, got $midRed", midRed in 100..160)
    }

    @Test
    fun horizontalThreeStopGradientHitsStartMiddleAndEnd() {
        val w = 17
        val h = 8
        val pixels =
            CanvasBackgroundRenderer.renderGradientArgb(
                width = w,
                height = h,
                colorsHex = listOf("#FF0000", "#00FF00", "#0000FF"),
                direction = GradientDirection.HORIZONTAL,
            )
        assertEquals(packArgb(255, 0, 0), pixels[0])
        assertEquals(packArgb(0, 255, 0), pixels[w / 2])
        assertEquals(packArgb(0, 0, 255), pixels[w - 1])
    }

    @Test
    fun diagonalFourStopGradientDithersToValidSixColorIndices() {
        val w = 32
        val h = 44
        val bg =
            CanvasBackground.gradient(
                colorsHex = listOf("#FFFF00", "#FF0000", "#00FF00", "#0000FF"),
                direction = GradientDirection.DIAGONAL_TL_BR,
            )
        val argb = CanvasBackgroundRenderer.renderBackgroundArgb(w, h, bg)
        assertEquals(w * h, argb.size)
        val indices = EInkDitherer.quantize(argb, w, h, EInkPalette.SRGB_RGB, DitherAlgorithm.FLOYD_STEINBERG)
        assertEquals(w * h, indices.size)
        assertTrue(indices.all { it in 0 until EInkPalette.COLOR_COUNT })
        assertTrue("Gradient should contain multiple ink colors", indices.toSet().size >= 3)
    }

    @Test
    fun diagonalTrBlCornersMatchStartAndEndStops() {
        val w = 16
        val h = 16
        val pixels =
            CanvasBackgroundRenderer.renderGradientArgb(
                width = w,
                height = h,
                colorsHex = listOf("#FFFF00", "#0000FF"),
                direction = GradientDirection.DIAGONAL_TR_BL,
            )
        // Top-right corner is t=0, bottom-left corner is t=1
        assertEquals(packArgb(255, 255, 0), pixels[w - 1])
        assertEquals(packArgb(0, 0, 255), pixels[(h - 1) * w])
    }

    @Test
    fun solidMagentaDithersIntoBothRedAndBlueWithFloydSteinberg() {
        val w = 32
        val h = 32
        val pixels = CanvasBackgroundRenderer.renderSolidArgb(w, h, "#FF33F5")
        val indices =
            EInkDitherer.quantize(
                argb = pixels,
                width = w,
                height = h,
                palette = EInkPalette.SRGB_RGB,
                algorithm = DitherAlgorithm.FLOYD_STEINBERG,
            )
        val usedColors = indices.toSet()
        // Index 3 = Red, Index 5 = Blue
        assertTrue("Expected Red (3) in dithered magenta, got $usedColors", 3 in usedColors)
        assertTrue("Expected Blue (5) in dithered magenta, got $usedColors", 5 in usedColors)
    }

    @Test
    fun solidPurpleBF34FFDithersIntoBalancedRedAndBlue() {
        val w = 64
        val h = 64
        val pixels = CanvasBackgroundRenderer.renderSolidArgb(w, h, "#BF34FF")
        val indices =
            EInkDitherer.quantize(
                argb = pixels,
                width = w,
                height = h,
                palette = EInkPalette.SRGB_RGB,
                algorithm = DitherAlgorithm.FLOYD_STEINBERG,
            )
        val redPct = indices.count { it == 3 }.toDouble() / indices.size
        val bluePct = indices.count { it == 5 }.toDouble() / indices.size
        assertTrue("Expected substantial Red (>25%), got $redPct", redPct > 0.25)
        assertTrue("Expected substantial Blue (>25%), got $bluePct", bluePct > 0.25)
    }
}
