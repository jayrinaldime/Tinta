package com.tinta.core.eink

import com.tinta.core.model.DitherAlgorithm
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DitherAndOptimizerTest {
    @Test
    fun `floyd-steinberg and atkinson produce deterministic output on synthetic gradient`() {
        val w = 32
        val h = 32
        val gradient =
            IntArray(w * h) { i ->
                val x = i % w
                val y = i / w
                val r = (x * 255) / (w - 1)
                val g = (y * 255) / (h - 1)
                val b = ((x + y) * 255) / (w + h - 2)
                packArgb(r, g, b)
            }

        val fs1 = EInkDitherer.quantize(gradient, w, h, EInkPalette.SRGB_RGB, DitherAlgorithm.FLOYD_STEINBERG)
        val fs2 = EInkDitherer.quantize(gradient, w, h, EInkPalette.SRGB_RGB, DitherAlgorithm.FLOYD_STEINBERG)
        assertArrayEquals(fs1, fs2)
        assertTrue(fs1.all { it in 0 until EInkPalette.COLOR_COUNT })
        assertTrue(fs1.toSet().size >= 3)

        val atk1 = EInkDitherer.quantize(gradient, w, h, EInkPalette.CALIBRATED_RGB, DitherAlgorithm.ATKINSON)
        val atk2 = EInkDitherer.quantize(gradient, w, h, EInkPalette.CALIBRATED_RGB, DitherAlgorithm.ATKINSON)
        assertArrayEquals(atk1, atk2)
        assertTrue(atk1.all { it in 0 until EInkPalette.COLOR_COUNT })
        assertTrue(atk1.toSet().size >= 3)

        val none = EInkDitherer.quantize(gradient, w, h, EInkPalette.SRGB_RGB, DitherAlgorithm.NONE)
        assertEquals(0, none[0]) // (0,0,0) -> Black
        assertEquals(1, none[none.lastIndex]) // (255,255,255) -> White
    }

    @Test
    fun `cC optimizer preserves pure primary and black-white pixels untouched`() {
        val w = 16
        val h = 16
        val src =
            IntArray(w * h) { i ->
                when {
                    i % 8 == 0 -> packArgb(0, 0, 0) // Black
                    i % 8 == 1 -> packArgb(255, 255, 255) // White
                    i % 8 == 2 -> packArgb(255, 255, 0) // Yellow
                    i % 8 == 3 -> packArgb(255, 0, 0) // Red
                    i % 8 == 4 -> packArgb(0, 255, 0) // Green
                    i % 8 == 5 -> packArgb(0, 0, 255) // Blue
                    else -> packArgb(90 + (i % 40), 80 + (i % 30), 70 + (i % 50)) // Photo-like midtone
                }
            }

        val optimized = PhotoOptimizer.optimizeEInkPhoto6Color(src, w, h)
        assertEquals(src.size, optimized.size)
        for (i in src.indices) {
            if (i % 8 <= 5) {
                assertEquals("Pure pixel at index $i must stay unchanged", src[i], optimized[i])
            }
        }
    }

    @Test
    fun `applyBasicAdjustments with identity factors returns identical pixels`() {
        val src = intArrayOf(packArgb(10, 20, 30), packArgb(200, 150, 100), packArgb(0, 255, 128))
        val out = PhotoOptimizer.applyBasicAdjustments(src, brightness = 1.0f, contrast = 1.0f, saturation = 1.0f)
        assertArrayEquals(src, out)

        val brighter =
            PhotoOptimizer.applyBasicAdjustments(
                src,
                brightness = 1.2f,
                contrast = 1.08f,
                saturation = 1.18f,
            )
        assertEquals(src.size, brighter.size)
        // src[1] (200,150,100) is above mean luminance, so brightness + contrast lifts its red channel
        assertTrue(argbRed(brighter[1]) > argbRed(src[1]))
        // src[0] (10,20,30) is well below mean luminance, so contrast darkens shadows
        assertTrue(argbRed(brighter[0]) < argbRed(src[0]))
    }

    @Test
    fun `test card generator builds valid 552x768 buffer that packs cleanly to 512 packets`() {
        val argb = TestCardGenerator.generateArgb(label = "INKCARD")
        assertEquals(EInkPalette.DEFAULT_WIDTH * EInkPalette.DEFAULT_HEIGHT, argb.size)

        val indices =
            EInkDitherer.quantize(
                argb = argb,
                width = EInkPalette.DEFAULT_WIDTH,
                height = EInkPalette.DEFAULT_HEIGHT,
                palette = EInkPalette.SRGB_RGB,
                algorithm = DitherAlgorithm.NONE,
            )
        // All 6 colors should appear in the test card
        assertEquals(6, indices.toSet().size)

        val packed = ColumnMajorPacker.pack4bpp(indices)
        assertEquals(ColumnMajorPacker.EXPECTED_552X768_BYTES, packed.size)

        val packets = PacketFramer.buildPackets(packed)
        assertEquals(PacketFramer.EXPECTED_PACKET_COUNT_552X768, packets.size)
    }
}
