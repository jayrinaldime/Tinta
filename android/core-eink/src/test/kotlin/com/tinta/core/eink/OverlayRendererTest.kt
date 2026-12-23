package com.tinta.core.eink

import com.tinta.core.model.CanvasOverlay
import com.tinta.core.model.ImageLayer
import com.tinta.core.model.ShapeLayer
import com.tinta.core.model.ShapeType
import com.tinta.core.model.TextLayer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OverlayRendererTest {
    private val white = packArgb(255, 255, 255)
    private val red = packArgb(255, 0, 0)
    private val blue = packArgb(0, 0, 255)
    private val black = packArgb(0, 0, 0)

    @Test
    fun allShapeTypesRenderVisiblePixels() {
        val w = 120
        val h = 120
        ShapeType.entries.forEach { type ->
            val buf = IntArray(w * h) { white }
            val shape =
                ShapeLayer(
                    type = type,
                    x = 0.5f,
                    y = 0.5f,
                    widthNorm = 0.6f,
                    heightNorm = 0.4f,
                    fillColorHex = if (type.isLineLike) null else "#FFFF00",
                    strokeColorHex = "#000000",
                    strokeWidthDp = 4f,
                )
            OverlayRenderer.drawShapeLayer(buf, w, h, shape, simulatePhysical = false)
            val changedPixels = buf.count { it != white }
            assertTrue("Expected non-white pixels for $type", changedPixels > 20)
        }
    }

    @Test
    fun shapeSupportsFillOnlyStrokeOnlyAndFillPlusStroke() {
        val w = 100
        val h = 100

        // Fill only: center is red, no black border pixels
        val fillOnly = IntArray(w * h) { white }
        OverlayRenderer.drawShapeLayer(
            fillOnly,
            w,
            h,
            ShapeLayer(
                type = ShapeType.RECTANGLE,
                x = 0.5f,
                y = 0.5f,
                widthNorm = 0.5f,
                heightNorm = 0.5f,
                fillColorHex = "#FF0000",
                strokeColorHex = null,
            ),
            simulatePhysical = false,
        )
        assertEquals(red, fillOnly[50 * w + 50])
        assertEquals(0, fillOnly.count { it == black })

        // Stroke only: center stays white, border pixels are black
        val strokeOnly = IntArray(w * h) { white }
        OverlayRenderer.drawShapeLayer(
            strokeOnly,
            w,
            h,
            ShapeLayer(
                type = ShapeType.RECTANGLE,
                x = 0.5f,
                y = 0.5f,
                widthNorm = 0.5f,
                heightNorm = 0.5f,
                fillColorHex = null,
                strokeColorHex = "#000000",
                strokeWidthDp = 6f,
            ),
            simulatePhysical = false,
        )
        assertEquals(white, strokeOnly[50 * w + 50])
        assertTrue(strokeOnly.count { it == black } > 50)

        // Fill + stroke: both red interior and black border exist
        val both = IntArray(w * h) { white }
        OverlayRenderer.drawShapeLayer(
            both,
            w,
            h,
            ShapeLayer(
                type = ShapeType.RECTANGLE,
                x = 0.5f,
                y = 0.5f,
                widthNorm = 0.5f,
                heightNorm = 0.5f,
                fillColorHex = "#FF0000",
                strokeColorHex = "#000000",
                strokeWidthDp = 6f,
            ),
            simulatePhysical = false,
        )
        assertEquals(red, both[50 * w + 50])
        assertTrue(both.count { it == black } > 50)
    }

    @Test
    fun imageLayerPreservesAlphaTransparency() {
        val w = 80
        val h = 80
        val canvas = IntArray(w * h) { white }

        // 2x2 image: top-left opaque blue, rest transparent
        val transparent = packArgb(0, 0, 0, a = 0)
        val overlayImg = ArgbImage(2, 2, intArrayOf(blue, transparent, transparent, transparent))
        val layer = ImageLayer(assetFileName = "sticker.png", x = 0.5f, y = 0.5f, scale = 0.5f)
        OverlayRenderer.drawImageLayer(canvas, w, h, layer, overlayImg)

        // Top-left quadrant of sticker is blue; bottom-right quadrant stays white
        assertEquals(blue, canvas[30 * w + 30])
        assertEquals(white, canvas[50 * w + 50])
    }

    @Test
    fun compositeOrderedOverlaysRespectsZIndexStack() {
        val w = 80
        val h = 80
        val redShape =
            ShapeLayer(
                type = ShapeType.RECTANGLE,
                x = 0.5f,
                y = 0.5f,
                widthNorm = 0.5f,
                heightNorm = 0.5f,
                fillColorHex = "#FF0000",
                strokeColorHex = null,
                zIndex = 0,
            )
        val blueImg = ArgbImage(2, 2, IntArray(4) { blue })
        val imgLayer = ImageLayer(assetFileName = "dot.png", x = 0.5f, y = 0.5f, scale = 0.5f, zIndex = 1)
        val callOrder = mutableListOf<String>()

        // Case 1: Image (z=1) above Red Shape (z=0) -> center pixel is blue
        val buf1 = IntArray(w * h) { white }
        OverlayRenderer.compositeOrderedOverlays(
            targetArgb = buf1,
            width = w,
            height = h,
            overlays =
                listOf(
                    CanvasOverlay.Image(imgLayer),
                    CanvasOverlay.Text(TextLayer(text = "TOP", zIndex = 2)),
                    CanvasOverlay.Shape(redShape),
                ),
            imageLookup = { blueImg },
            simulatePhysical = false,
            drawText = { callOrder += it.layer.text },
        )
        assertEquals(blue, buf1[40 * w + 40])
        assertEquals(listOf("TOP"), callOrder)

        // Case 2: Red Shape (z=5) above Image (z=1) -> center pixel is red
        val buf2 = IntArray(w * h) { white }
        OverlayRenderer.compositeOrderedOverlays(
            targetArgb = buf2,
            width = w,
            height = h,
            overlays =
                listOf(
                    CanvasOverlay.Shape(redShape.copy(zIndex = 5)),
                    CanvasOverlay.Image(imgLayer.copy(zIndex = 1)),
                ),
            imageLookup = { blueImg },
            simulatePhysical = false,
        )
        assertEquals(red, buf2[40 * w + 40])
    }
}
