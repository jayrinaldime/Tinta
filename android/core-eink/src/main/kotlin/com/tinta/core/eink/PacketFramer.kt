package com.tinta.core.eink

/**
 * Frames raw packed 4 bpp image bytes into `AC 02` BLE upload packets.
 *
 * Matches `getProtocolPackets` / `scripts/upload_image.py`:
 * - Header: `[0xAC, 0x02, (seq shr 8) and 0xFF, seq and 0xFF]`
 * - Payload: up to [contentBytes] (`414` by default)
 * - No `AC 00` header packet and no per-packet CRC/checksum
 * - For `211,968` bytes at `414` B/packet -> `512` exact `418`-byte packets (`seq = 0x0000..0x01FF`)
 */
object PacketFramer {
    const val DEFAULT_CONTENT_BYTES: Int = 414
    const val HEADER_BYTES: Int = 4
    const val EXPECTED_PACKET_COUNT_552X768: Int = 512
    const val CMD_IMAGE_PREFIX: Byte = 0xAC.toByte()
    const val CMD_IMAGE_DATA: Byte = 0x02.toByte()

    fun buildPackets(
        rawBytes: ByteArray,
        contentBytes: Int = DEFAULT_CONTENT_BYTES,
    ): List<ByteArray> {
        require(contentBytes > 0) { "contentBytes must be positive: $contentBytes" }
        if (rawBytes.isEmpty()) return emptyList()

        val total = (rawBytes.size - 1) / contentBytes + 1
        require(total <= 65_536) { "Payload requires $total packets, exceeding 16-bit sequence limit (65536)" }
        val packets = ArrayList<ByteArray>(total)
        for (seq in 0 until total) {
            val start = seq * contentBytes
            val end = minOf(start + contentBytes, rawBytes.size)
            val chunkLen = end - start
            val packet = ByteArray(HEADER_BYTES + chunkLen)
            packet[0] = CMD_IMAGE_PREFIX
            packet[1] = CMD_IMAGE_DATA
            packet[2] = ((seq ushr 8) and 0xFF).toByte()
            packet[3] = (seq and 0xFF).toByte()
            System.arraycopy(rawBytes, start, packet, HEADER_BYTES, chunkLen)
            packets.add(packet)
        }
        return packets
    }
}
