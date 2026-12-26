package com.tinta.feature.studio

import androidx.compose.ui.geometry.Offset
import com.tinta.core.model.ShapeLayer
import com.tinta.core.model.ShapeType
import com.tinta.core.model.SlideItem
import com.tinta.core.model.TextLayer
import org.junit.Assert.assertEquals
import org.junit.Test

class OverlayReducerAndCanvasMathTest {
    @Test
    fun `normalizeAngle and applySnappedRotation wrap across 180 and snap near zero`() {
        assertEquals(-170f, OverlayReducer.normalizeAngle(190f), 0.001f)
        assertEquals(170f, OverlayReducer.normalizeAngle(-190f), 0.001f)
        assertEquals(0f, OverlayReducer.applySnappedRotation(0f, -4f), 0.001f)
        assertEquals(0f, OverlayReducer.applySnappedRotation(0f, 5f), 0.001f)
        assertEquals(12f, OverlayReducer.applySnappedRotation(0f, 12f), 0.001f)
    }

    @Test
    fun `reorderOverlay moves layers across types and ignores unknown ids`() {
        val text = TextLayer(id = "t1", text = "Hi", zIndex = 0)
        val shape = ShapeLayer(id = "s1", type = ShapeType.CIRCLE, zIndex = 1)
        val slide =
            SlideItem(
                label = "Test",
                sourceWidth = 552,
                sourceHeight = 768,
                textLayers = listOf(text),
                shapeLayers = listOf(shape),
            )

        val broughtForward = OverlayReducer.reorderOverlay(slide, "t1", delta = 1)
        assertEquals(listOf("s1", "t1"), broughtForward.orderedOverlays().map { it.id })

        val unchanged = OverlayReducer.reorderOverlay(broughtForward, "missing", delta = -1)
        assertEquals(broughtForward, unchanged)
    }

    @Test
    fun `localPanToCanvasDelta rotates local drag vectors into canvas space`() {
        val (dx0, dy0) = localPanToCanvasDelta(Offset(10f, 0f), 0f)
        assertEquals(10f, dx0, 0.001f)
        assertEquals(0f, dy0, 0.001f)

        val (dx90, dy90) = localPanToCanvasDelta(Offset(10f, 0f), 90f)
        assertEquals(0f, dx90, 0.001f)
        assertEquals(10f, dy90, 0.001f)

        val (dx180, dy180) = localPanToCanvasDelta(Offset(10f, 5f), 180f)
        assertEquals(-10f, dx180, 0.001f)
        assertEquals(-5f, dy180, 0.001f)
    }
}
