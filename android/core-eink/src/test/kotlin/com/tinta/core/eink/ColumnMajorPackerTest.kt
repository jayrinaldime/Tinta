package com.tinta.core.eink

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ColumnMajorPackerTest {
    @Test
    fun `552x768 image packs to exact 211968 bytes`() {
        val indices = IntArray(EInkPalette.DEFAULT_WIDTH * EInkPalette.DEFAULT_HEIGHT) { 1 } // White
        val packed = ColumnMajorPacker.pack4bpp(indices)

        assertEquals(ColumnMajorPacker.EXPECTED_552X768_BYTES, packed.size)
        // White is hardware code 0x1, so every byte is 0x11
        assertTrue(packed.all { it == 0x11.toByte() })
    }

    @Test
    fun `specific coordinates land in exact column-major byte offset and high or low nibble`() {
        val w = 552
        val h = 768
        val indices = IntArray(w * h) { 0 } // Black (0x0)

        // (x=0, y=0) even y -> high nibble at byte 0; (x=0, y=1) odd y -> low nibble at byte 0
        indices[0 * w + 0] = 4 // Green -> 0x6
        indices[1 * w + 0] = 5 // Blue  -> 0x5

        // (x=3, y=10) even y -> high nibble; (x=3, y=11) odd y -> low nibble
        // Column 3 starts at offset 3 * (768 / 2) = 1152; row pair 10/11 is +5 -> byte 1157
        indices[10 * w + 3] = 2 // Yellow -> 0x2
        indices[11 * w + 3] = 3 // Red    -> 0x3

        // Last pair: (x=551, y=766) -> White (0x1), (x=551, y=767) -> Green (0x6)
        indices[766 * w + 551] = 1
        indices[767 * w + 551] = 4

        val packed = ColumnMajorPacker.pack4bpp(indices, w, h)
        assertEquals(0x65.toByte(), packed[0])
        assertEquals(0x23.toByte(), packed[3 * (h / 2) + 5])
        assertEquals(0x16.toByte(), packed[packed.lastIndex])
    }

    @Test
    fun `packet framer outputs 512 exact 418-byte AC 02 packets with seq 0x0000 to 0x01FF`() {
        val raw = ByteArray(ColumnMajorPacker.EXPECTED_552X768_BYTES) { (it and 0xFF).toByte() }
        val packets = PacketFramer.buildPackets(raw, PacketFramer.DEFAULT_CONTENT_BYTES)

        assertEquals(PacketFramer.EXPECTED_PACKET_COUNT_552X768, packets.size)
        for (seq in packets.indices) {
            val pkt = packets[seq]
            assertEquals(418, pkt.size)
            assertEquals(0xAC.toByte(), pkt[0])
            assertEquals(0x02.toByte(), pkt[1])
            assertEquals(((seq ushr 8) and 0xFF).toByte(), pkt[2])
            assertEquals((seq and 0xFF).toByte(), pkt[3])

            // Spot-check payload matches raw slice
            val start = seq * PacketFramer.DEFAULT_CONTENT_BYTES
            assertEquals(raw[start], pkt[4])
            assertEquals(raw[start + 413], pkt[417])
        }
    }

    @Test
    fun `packet framer handles empty input and partial last packet`() {
        assertTrue(PacketFramer.buildPackets(ByteArray(0)).isEmpty())

        val raw = ByteArray(415) { 0x5A }
        val packets = PacketFramer.buildPackets(raw, 414)
        assertEquals(2, packets.size)
        assertEquals(418, packets[0].size)
        assertEquals(5, packets[1].size) // 4 header + 1 payload byte
        assertEquals(0x01.toByte(), packets[1][3])
    }
}
