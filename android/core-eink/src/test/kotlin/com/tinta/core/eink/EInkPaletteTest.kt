package com.tinta.core.eink

import com.tinta.core.model.PaletteType
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class EInkPaletteTest {
    @Test
    fun `hardware nibble codes map Green to 0x6 and Blue to 0x5`() {
        assertArrayEquals(intArrayOf(0, 1, 2, 3, 6, 5), EInkPalette.HARDWARE_CODES)
        assertEquals(0x0, EInkPalette.hardwareCode(0)) // Black
        assertEquals(0x1, EInkPalette.hardwareCode(1)) // White
        assertEquals(0x2, EInkPalette.hardwareCode(2)) // Yellow
        assertEquals(0x3, EInkPalette.hardwareCode(3)) // Red
        assertEquals(0x6, EInkPalette.hardwareCode(4)) // Green
        assertEquals(0x5, EInkPalette.hardwareCode(5)) // Blue
    }

    @Test
    fun `exact RGB values match all six colors in SRGB and CALIBRATED palettes`() {
        val srgb = EInkPalette.paletteFor(PaletteType.SRGB)
        val calibrated = EInkPalette.paletteFor(PaletteType.CALIBRATED)

        for (i in 0 until EInkPalette.COLOR_COUNT) {
            assertEquals(i, EInkPalette.nearestIndex(srgb, srgb[i][0], srgb[i][1], srgb[i][2], weighted = false))
            assertEquals(i, EInkPalette.nearestIndex(srgb, srgb[i][0], srgb[i][1], srgb[i][2], weighted = true))
            assertEquals(
                i,
                EInkPalette.nearestIndex(
                    calibrated,
                    calibrated[i][0],
                    calibrated[i][1],
                    calibrated[i][2],
                    weighted = false,
                ),
            )
            assertEquals(
                i,
                EInkPalette.nearestIndex(
                    calibrated,
                    calibrated[i][0],
                    calibrated[i][1],
                    calibrated[i][2],
                    weighted = true,
                ),
            )
        }
    }

    @Test
    fun `calibrated palette hex values match measured pigments`() {
        assertEquals(0xFF2E2931.toInt(), EInkPalette.argbOf(EInkPalette.CALIBRATED_RGB, 0))
        assertEquals(0xFFBEC4C6.toInt(), EInkPalette.argbOf(EInkPalette.CALIBRATED_RGB, 1))
        assertEquals(0xFFCEC116.toInt(), EInkPalette.argbOf(EInkPalette.CALIBRATED_RGB, 2))
        assertEquals(0xFF90331F.toInt(), EInkPalette.argbOf(EInkPalette.CALIBRATED_RGB, 3))
        assertEquals(0xFF4A6452.toInt(), EInkPalette.argbOf(EInkPalette.CALIBRATED_RGB, 4))
        assertEquals(0xFF1651A6.toInt(), EInkPalette.argbOf(EInkPalette.CALIBRATED_RGB, 5))
    }

    @Test
    fun `mapHexToNearestPigment maps custom hex to exact sRGB or physical pigment`() {
        assertEquals(0xFFFF0000.toInt(), EInkPalette.mapHexToNearestPigment("#F01010", simulatePhysical = false))
        assertEquals(0xFF90331F.toInt(), EInkPalette.mapHexToNearestPigment("#F01010", simulatePhysical = true))
        assertEquals(0xFF0000FF.toInt(), EInkPalette.mapHexToNearestPigment("#00F", simulatePhysical = false))
        assertEquals(0xFF1651A6.toInt(), EInkPalette.mapHexToNearestPigment("0022EE", simulatePhysical = true))
        assertEquals(0xFFFFFF00.toInt(), EInkPalette.mapHexToNearestPigment("#FFFF22", simulatePhysical = false))
    }

    @Test
    fun `malformed and signed hex strings safely fall back to white`() {
        val whiteSrgb = 0xFFFFFFFF.toInt()
        assertEquals(whiteSrgb, EInkPalette.mapHexToNearestPigment("#GGGGGG", simulatePhysical = false))
        assertEquals(whiteSrgb, EInkPalette.mapHexToNearestPigment("#XYZ", simulatePhysical = false))
        assertEquals(whiteSrgb, EInkPalette.mapHexToNearestPigment("#-F0000", simulatePhysical = false))
        assertEquals(whiteSrgb, EInkPalette.mapHexToNearestPigment("#+00000", simulatePhysical = false))
        assertArrayEquals(intArrayOf(255, 255, 255), EInkPalette.parseHexToRgb("#-F0000"))
    }
}
