package com.tinta.core.ble

import com.tinta.core.eink.PacketFramer
import com.tinta.core.model.DEFAULT_MAX_SLIDESHOW_SLOTS
import com.tinta.core.model.clampSwitchInterval
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Decoded response from `AC 20 CA` capability query on `inkcard-A0-6`.
 */
data class InkCardCapabilities(
    val width: Int,
    val height: Int,
    val colorType: Int,
    val packetContentBytes: Int,
    val batteryPercent: Int,
    val isBusy: Boolean,
    val isFastSendMode: Boolean,
    val storedImages: Int,
    val maxImages: Int,
) {
    /**
     * Converts firmware color type code to the number of hardware inks.
     */
    val colorCount: Int
        get() =
            when (colorType) {
                4 -> 6
                3 -> 4
                2 -> 3
                1 -> 2
                else -> 0
            }
}

/**
 * Failure raised during BLE protocol exchange with an E-Ink display.
 */
class BleProtocolException(
    message: String,
    cause: Throwable? = null,
) : RuntimeException(message, cause)

/**
 * Pure-Kotlin state machine implementing the live-verified `inkcard-A0-6` Nordic UART protocol:
 * - `AC 20 CA 04 00 <mode> <hi> <lo>` capability / slot selection
 * - `AC 2F CA` ready polling (`00` ready, `01` busy)
 * - `AC 21 CA` bulk clear / stop slideshow
 * - `AC 22 CA 02 <hi> <lo>` slideshow dwell interval (`30..65535` s)
 * - `AC 02 <seqHi> <seqLo> <payload>` image packet stream (Write With Response)
 * - `91 02 <status>` refresh completion notification (`0` = success)
 */
class InkCardProtocol(
    private val transport: BleTransport,
    private val commandTimeoutMs: Long = DEFAULT_COMMAND_TIMEOUT_MS,
    private val readyTimeoutMs: Long = DEFAULT_READY_TIMEOUT_MS,
    private val readyPollIntervalMs: Long = DEFAULT_READY_POLL_INTERVAL_MS,
    private val completionTimeoutMs: Long = DEFAULT_COMPLETION_TIMEOUT_MS,
    private val intervalMaxAttempts: Int = DEFAULT_INTERVAL_MAX_ATTEMPTS,
    private val intervalRetryDelayMs: Long = DEFAULT_INTERVAL_RETRY_DELAY_MS,
    private val diagnostics: BleDiagnosticsBuffer? = null,
) {
    /**
     * Sends `AC 20 CA` to select [mode] / [index] and decode display capabilities.
     */
    suspend fun queryCapabilities(
        mode: Int = MODE_SINGLE,
        index: Int = 0,
    ): InkCardCapabilities {
        val cmd =
            byteArrayOf(
                CMD_PREFIX,
                CMD_CAPABILITY,
                CMD_SUFFIX,
                0x04,
                0x00,
                (mode and 0xFF).toByte(),
                ((index ushr 8) and 0xFF).toByte(),
                (index and 0xFF).toByte(),
            )
        val response = sendAndAwaitPrefix(cmd, CAPABILITY_PREFIX, commandTimeoutMs, "capability query")
        return parseCapabilities(response)
            ?: throw BleProtocolException("The display returned an unexpected status response.")
    }

    /**
     * Polls `AC 2F CA` until the display reports ready (`00`) or [timeoutMs] expires.
     */
    suspend fun waitUntilReady(timeoutMs: Long = readyTimeoutMs) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (true) {
            val remaining = deadline - System.currentTimeMillis()
            if (remaining <= 0L) {
                throw BleProtocolException("The display stayed busy and did not become ready in time.")
            }
            val perAttemptTimeout = minOf(commandTimeoutMs, remaining)
            val response =
                try {
                    sendAndAwaitPrefix(
                        command = READY_QUERY_CMD,
                        prefix = READY_QUERY_CMD,
                        timeoutMs = perAttemptTimeout,
                        label = "ready check",
                    )
                } catch (_: BleProtocolException) {
                    null
                }
            if (response != null && response.size >= 4 && response[3] == STATUS_OK) {
                return
            }
            val sleepMs = minOf(readyPollIntervalMs, (deadline - System.currentTimeMillis()).coerceAtLeast(0L))
            if (sleepMs > 0L) {
                delay(sleepMs)
            }
        }
    }

    /**
     * Uploads a single packed 4 bpp image (`211,968` B for `552×768`) in single-display mode.
     *
     * @param onProgress Fraction in `0f..1f` reported as packets are acknowledged.
     */
    suspend fun uploadSingleImage(
        packedBytes: ByteArray,
        packetContentBytes: Int = PacketFramer.DEFAULT_CONTENT_BYTES,
        onProgress: (Float) -> Unit = {},
        onRefreshing: () -> Unit = {},
    ): InkCardCapabilities {
        val caps = queryCapabilities(mode = MODE_SINGLE, index = 0)
        val contentSize = effectivePacketContentBytes(caps, packetContentBytes)
        uploadPreparedFrame(packedBytes, contentSize, onProgress, onRefreshing)
        return caps
    }

    /**
     * Clears stored images, uploads up to [maxSlides] images in carousel mode, and sets the
     * dwell [intervalSec] (clamped to `30..65535`).
     *
     * @param onProgress `(slideNumberOneBased, totalSlides, slideFraction)` callback.
     */
    suspend fun uploadSlideshow(
        packedSlides: List<ByteArray>,
        intervalSec: Int,
        maxSlides: Int = DEFAULT_MAX_SLIDESHOW_SLOTS,
        packetContentBytes: Int = PacketFramer.DEFAULT_CONTENT_BYTES,
        onProgress: (currentSlide: Int, totalSlides: Int, fraction: Float) -> Unit = { _, _, _ -> },
        onRefreshing: (currentSlide: Int, totalSlides: Int) -> Unit = { _, _ -> },
    ): InkCardCapabilities {
        val slides = packedSlides.take(maxSlides.coerceAtLeast(0))
        require(slides.isNotEmpty()) { "At least one slide is required for a slideshow upload." }

        stopSlideshow()

        var lastCaps: InkCardCapabilities? = null
        val total = slides.size
        for (index in slides.indices) {
            val caps = queryCapabilities(mode = MODE_CAROUSEL, index = index)
            lastCaps = caps
            val contentSize = effectivePacketContentBytes(caps, packetContentBytes)
            uploadPreparedFrame(
                packedBytes = slides[index],
                packetContentBytes = contentSize,
                onProgress = { fraction -> onProgress(index + 1, total, fraction) },
                onRefreshing = { onRefreshing(index + 1, total) },
            )
        }

        val clampedInterval = clampSwitchInterval(intervalSec)
        setSlideshowInterval(clampedInterval)
        return lastCaps ?: queryCapabilities(mode = MODE_SINGLE, index = 0)
    }

    /**
     * Stops active slideshow rotation and clears stored images (`AC 21 CA`).
     * The currently shown E-Ink image remains visible on screen.
     */
    suspend fun stopSlideshow() {
        val response = sendAndAwaitPrefix(CLEAR_CMD, CLEAR_CMD, commandTimeoutMs, "stop slideshow")
        if (response.isEmpty() || response.last() != STATUS_OK) {
            throw BleProtocolException("The display could not stop the slideshow right now.")
        }
    }

    /**
     * Renames the display's advertised Bluetooth name (`AC 30 CA 0B <11 UTF-8 bytes, space-padded>`).
     * Requires 1–11 UTF-8 bytes.
     */
    suspend fun renameDevice(newName: String) {
        val cmd = buildRenameCommand(newName)
        val response = sendAndAwaitPrefix(cmd, RENAME_PREFIX, commandTimeoutMs, "rename display")
        if (response.size < 4 || response[3] != STATUS_OK) {
            throw BleProtocolException("The display rejected that name.")
        }
    }

    /**
     * Sends `AC 22 CA 02 <hi> <lo>` with retry on timeout, failing immediately if rejected.
     */
    suspend fun setSlideshowInterval(intervalSec: Int) {
        val clamped = clampSwitchInterval(intervalSec)
        val cmd =
            byteArrayOf(
                CMD_PREFIX,
                CMD_INTERVAL,
                CMD_SUFFIX,
                0x02,
                ((clamped ushr 8) and 0xFF).toByte(),
                (clamped and 0xFF).toByte(),
            )
        var lastError: BleProtocolException? = null
        repeat(intervalMaxAttempts.coerceAtLeast(1)) { attempt ->
            try {
                val response = sendAndAwaitPrefix(cmd, INTERVAL_PREFIX, commandTimeoutMs, "set interval")
                if (response.isNotEmpty() && response.last() == STATUS_OK) {
                    return
                }
                throw BleProtocolException("The display rejected the slideshow timing (${clamped}s).")
            } catch (ex: BleProtocolException) {
                lastError = ex
                if (ex.message?.contains("rejected") == true) {
                    throw ex
                }
                if (attempt < intervalMaxAttempts - 1 && intervalRetryDelayMs > 0L) {
                    delay(intervalRetryDelayMs)
                }
            }
        }
        throw lastError ?: BleProtocolException("Could not set slideshow timing on the display.")
    }

    private suspend fun uploadPreparedFrame(
        packedBytes: ByteArray,
        packetContentBytes: Int,
        onProgress: (Float) -> Unit,
        onRefreshing: () -> Unit = {},
    ) {
        waitUntilReady()
        val packets = PacketFramer.buildPackets(packedBytes, packetContentBytes)
        if (packets.isEmpty()) {
            throw BleProtocolException("The image data is empty and cannot be uploaded.")
        }

        val completion =
            coroutineScope {
                val waiter =
                    async(start = CoroutineStart.UNDISPATCHED) {
                        awaitPrefix(PROJECTION_RESULT_PREFIX, completionTimeoutMs, "display refresh")
                    }
                packets.forEachIndexed { idx, packet ->
                    transport.writeWithResponse(packet)
                    if (idx == 0 || idx == packets.lastIndex) {
                        diagnostics?.recordBytes("TX", packet, maxBytes = 12)
                    }
                    onProgress((idx + 1).toFloat() / packets.size.toFloat())
                }
                // All packets sent; the display now physically flashes/refreshes its E-Ink screen (~22s).
                onRefreshing()
                waiter.await()
            }
        if (completion.size < 3 || completion[2] != STATUS_OK) {
            throw BleProtocolException("The display reported an error while refreshing the image.")
        }
    }

    private fun effectivePacketContentBytes(
        caps: InkCardCapabilities,
        fallback: Int,
    ): Int = if (caps.packetContentBytes > 0) caps.packetContentBytes else fallback

    private suspend fun sendAndAwaitPrefix(
        command: ByteArray,
        prefix: ByteArray,
        timeoutMs: Long,
        label: String,
    ): ByteArray =
        coroutineScope {
            val waiter =
                async(start = CoroutineStart.UNDISPATCHED) {
                    awaitPrefix(prefix, timeoutMs, label)
                }
            diagnostics?.recordBytes("TX", command)
            transport.writeWithResponse(command)
            waiter.await()
        }

    private suspend fun awaitPrefix(
        prefix: ByteArray,
        timeoutMs: Long,
        label: String,
    ): ByteArray {
        val frame =
            withTimeoutOrNull(timeoutMs) {
                transport.notifications
                    .filter { bytes ->
                        diagnostics?.recordBytes("RX", bytes)
                        bytes.startsWith(prefix)
                    }.first()
            }
        return frame ?: throw BleProtocolException("Timed out waiting for display $label response.")
    }

    companion object {
        const val MODE_SINGLE: Int = 0
        const val MODE_CAROUSEL: Int = 2
        const val MAX_BLE_NAME_BYTES: Int = 11

        const val DEFAULT_COMMAND_TIMEOUT_MS: Long = 6_000L
        const val DEFAULT_READY_TIMEOUT_MS: Long = 20_000L
        const val DEFAULT_READY_POLL_INTERVAL_MS: Long = 500L
        const val DEFAULT_COMPLETION_TIMEOUT_MS: Long = 45_000L
        const val DEFAULT_INTERVAL_MAX_ATTEMPTS: Int = 5
        const val DEFAULT_INTERVAL_RETRY_DELAY_MS: Long = 1_500L

        private const val CMD_PREFIX: Byte = 0xAC.toByte()
        private const val CMD_CAPABILITY: Byte = 0x20.toByte()
        private const val CMD_CLEAR: Byte = 0x21.toByte()
        private const val CMD_INTERVAL: Byte = 0x22.toByte()
        private const val CMD_READY: Byte = 0x2F.toByte()
        private const val CMD_RENAME: Byte = 0x30.toByte()
        private const val CMD_SUFFIX: Byte = 0xCA.toByte()
        private const val STATUS_OK: Byte = 0x00.toByte()

        val CAPABILITY_PREFIX: ByteArray = byteArrayOf(CMD_PREFIX, CMD_CAPABILITY, CMD_SUFFIX)
        val CLEAR_CMD: ByteArray = byteArrayOf(CMD_PREFIX, CMD_CLEAR, CMD_SUFFIX)
        val INTERVAL_PREFIX: ByteArray = byteArrayOf(CMD_PREFIX, CMD_INTERVAL, CMD_SUFFIX)
        val READY_QUERY_CMD: ByteArray = byteArrayOf(CMD_PREFIX, CMD_READY, CMD_SUFFIX)
        val RENAME_PREFIX: ByteArray = byteArrayOf(CMD_PREFIX, CMD_RENAME, CMD_SUFFIX)
        val PROJECTION_RESULT_PREFIX: ByteArray = byteArrayOf(0x91.toByte(), 0x02.toByte())

        /**
         * Builds the 15-byte `AC 30 CA 0B <11 UTF-8 bytes>` hardware rename command,
         * right-padded with ASCII spaces (`0x20`).
         */
        fun buildRenameCommand(name: String): ByteArray {
            val trimmed = name.trim()
            val nameBytes = trimmed.encodeToByteArray()
            require(nameBytes.isNotEmpty() && nameBytes.size <= MAX_BLE_NAME_BYTES) {
                "Display name must be 1 to $MAX_BLE_NAME_BYTES characters."
            }
            val packet = ByteArray(4 + MAX_BLE_NAME_BYTES) { 0x20.toByte() }
            packet[0] = CMD_PREFIX
            packet[1] = CMD_RENAME
            packet[2] = CMD_SUFFIX
            packet[3] = MAX_BLE_NAME_BYTES.toByte()
            nameBytes.copyInto(packet, destinationOffset = 4)
            return packet
        }

        /**
         * Decodes an `AC 20 CA` response packet (>= 14 bytes; trailing `[14..17]` optional).
         */
        fun parseCapabilities(data: ByteArray): InkCardCapabilities? {
            if (data.size < 14 || !data.startsWith(CAPABILITY_PREFIX)) return null
            val stored =
                if (data.size >= 16) {
                    u16be(data, 14)
                } else {
                    0
                }
            val maxImages =
                if (data.size >= 18) {
                    u16be(data, 16)
                } else {
                    DEFAULT_MAX_SLIDESHOW_SLOTS
                }
            return InkCardCapabilities(
                width = u16be(data, 6),
                height = u16be(data, 8),
                colorType = data[5].toInt() and 0xFF,
                packetContentBytes = u16be(data, 10),
                batteryPercent = data[12].toInt() and 0x7F,
                isBusy = (data[12].toInt() and 0x80) != 0,
                isFastSendMode = (data[13].toInt() and 0xFF) == 1,
                storedImages = stored,
                maxImages = maxImages,
            )
        }

        private fun u16be(
            bytes: ByteArray,
            offset: Int,
        ): Int = ((bytes[offset].toInt() and 0xFF) shl 8) or (bytes[offset + 1].toInt() and 0xFF)

        private fun ByteArray.startsWith(prefix: ByteArray): Boolean {
            if (size < prefix.size) return false
            for (i in prefix.indices) {
                if (this[i] != prefix[i]) return false
            }
            return true
        }
    }
}
