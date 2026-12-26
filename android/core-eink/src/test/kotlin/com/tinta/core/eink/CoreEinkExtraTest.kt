package com.tinta.core.eink

import com.tinta.core.model.DitherAlgorithm
import com.tinta.core.model.ProjectOrientation
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CoreEinkExtraTest {
    @Test
    fun `EInkDitherer NONE fast path and indicesToArgb round-trip exact pigments`() {
        val red = 0xFFFF0000.toInt()
        val blue = 0xFF0000FF.toInt()
        val buf = intArrayOf(red, blue, blue, red)
        val indices = EInkDitherer.quantize(buf, 2, 2, EInkPalette.SRGB_RGB, DitherAlgorithm.NONE)
        assertArrayEquals(intArrayOf(3, 5, 5, 3), indices)

        val restored = EInkDitherer.indicesToArgb(indices, EInkPalette.SRGB_RGB)
        assertArrayEquals(buf, restored)
    }

    @Test
    fun `PhotoOptimizer preserves alpha channel in applyBasicAdjustments and optimizeEInkPhoto6Color`() {
        val semiTransparentGray = 0x80808080.toInt()
        val buf = IntArray(16) { semiTransparentGray }
        val adjusted = PhotoOptimizer.applyBasicAdjustments(buf, brightness = 1.2f, contrast = 1.1f, saturation = 1.3f)
        adjusted.forEach { px ->
            assertEquals(0x80, (px ushr 24) and 0xFF)
        }

        val optimized = PhotoOptimizer.optimizeEInkPhoto6Color(buf, 4, 4)
        optimized.forEach { px ->
            assertEquals(0x80, (px ushr 24) and 0xFF)
        }
    }

    @Test
    fun `OverlayRenderer alphaBlendOver blends semi-transparent red over opaque white`() {
        val halfRed = 0x80FF0000.toInt()
        val white = 0xFFFFFFFF.toInt()
        val blended = OverlayRenderer.alphaBlendOver(halfRed, white)
        assertEquals(255, (blended ushr 24) and 0xFF)
        assertEquals(255, (blended ushr 16) and 0xFF)
        assertTrue(((blended ushr 8) and 0xFF) in 120..135)
        assertTrue((blended and 0xFF) in 120..135)
    }

    @Test
    fun `ColumnMajorPacker and PacketFramer reject invalid inputs`() {
        var threwPacker = false
        try {
            ColumnMajorPacker.rotateForPhysicalBuffer(IntArray(4), physicalWidth = -2, physicalHeight = -2)
        } catch (_: IllegalArgumentException) {
            threwPacker = true
        }
        assertTrue(threwPacker)

        var threwFramer = false
        try {
            PacketFramer.buildPackets(ByteArray(10), contentBytes = 0)
        } catch (_: IllegalArgumentException) {
            threwFramer = true
        }
        assertTrue(threwFramer)

        // Exact portrait input works without throwing
        val rotated = ColumnMajorPacker.rotateForPhysicalBuffer(IntArray(4) { it }, 2, 2, ProjectOrientation.PORTRAIT)
        assertArrayEquals(intArrayOf(0, 1, 2, 3), rotated)
    }
}
