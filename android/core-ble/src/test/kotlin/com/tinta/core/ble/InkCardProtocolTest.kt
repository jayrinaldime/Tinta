package com.tinta.core.ble

import com.tinta.core.eink.ColumnMajorPacker
import com.tinta.core.eink.PacketFramer
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InkCardProtocolTest {
    @Test
    fun singleImageUploadHappyPath(): Unit =
        runBlocking {
            val imageBytes = ByteArray(ColumnMajorPacker.EXPECTED_552X768_BYTES) { (it % 251).toByte() }
            val transport =
                FakeBleTransport { frame, _ ->
                    when {
                        frame.isCommand(0xAC, 0x20, 0xCA) ->
                            listOf(
                                FakeBleTransport.capabilityResponse(
                                    batteryPercent = 92,
                                    storedImages = 2,
                                    maxImages = 6,
                                ),
                            )

                        frame.isCommand(0xAC, 0x2F, 0xCA) ->
                            listOf(FakeBleTransport.readyResponse(busy = false))

                        frame.isDataPacket(seq = PacketFramer.EXPECTED_PACKET_COUNT_552X768 - 1) ->
                            listOf(FakeBleTransport.projectionResult(status = 0))

                        else -> emptyList()
                    }
                }

            val protocol = InkCardProtocol(transport, readyPollIntervalMs = 1L, intervalRetryDelayMs = 1L)
            val progressValues = mutableListOf<Float>()
            val caps = protocol.uploadSingleImage(imageBytes, onProgress = { progressValues.add(it) })

            assertEquals(552, caps.width)
            assertEquals(768, caps.height)
            assertEquals(6, caps.colorCount)
            assertEquals(92, caps.batteryPercent)
            assertEquals(2, caps.storedImages)
            assertEquals(6, caps.maxImages)
            assertFalse(caps.isBusy)

            // 1 capability + 1 ready + 512 image packets = 514 frames
            assertEquals(514, transport.writtenFrames.size)
            assertArrayEquals(
                byteArrayOf(0xAC.toByte(), 0x20, 0xCA.toByte(), 0x04, 0x00, 0x00, 0x00, 0x00),
                transport.writtenFrames[0],
            )
            assertArrayEquals(
                byteArrayOf(0xAC.toByte(), 0x2F, 0xCA.toByte()),
                transport.writtenFrames[1],
            )
            assertTrue(transport.writtenFrames[2].isDataPacket(seq = 0))
            assertTrue(transport.writtenFrames.last().isDataPacket(seq = 511))
            assertEquals(512, progressValues.size)
            assertEquals(1f, progressValues.last(), 0.0001f)
        }

    @Test
    fun busyPollingRetriesUntilReady() =
        runBlocking {
            var readyChecks = 0
            val transport =
                FakeBleTransport { frame, _ ->
                    if (frame.isCommand(0xAC, 0x2F, 0xCA)) {
                        readyChecks++
                        listOf(FakeBleTransport.readyResponse(busy = readyChecks < 3))
                    } else {
                        emptyList()
                    }
                }

            val protocol =
                InkCardProtocol(
                    transport = transport,
                    commandTimeoutMs = 500L,
                    readyTimeoutMs = 2_000L,
                    readyPollIntervalMs = 1L,
                )
            protocol.waitUntilReady()

            assertEquals(3, readyChecks)
            assertEquals(3, transport.writtenFrames.size)
        }

    @Test
    fun slideshowUploadTruncatesAboveSixAndClampsInterval(): Unit =
        runBlocking {
            val tinySlide = ByteArray(414) { 0x11 }
            val sevenSlides = List(7) { idx -> ByteArray(tinySlide.size) { idx.toByte() } }

            val transport =
                FakeBleTransport { frame, _ ->
                    when {
                        frame.isCommand(0xAC, 0x21, 0xCA) ->
                            listOf(FakeBleTransport.clearAck(0))

                        frame.isCommand(0xAC, 0x20, 0xCA) ->
                            listOf(FakeBleTransport.capabilityResponse())

                        frame.isCommand(0xAC, 0x2F, 0xCA) ->
                            listOf(FakeBleTransport.readyResponse(busy = false))

                        frame.isDataPacket(seq = 0) ->
                            listOf(FakeBleTransport.projectionResult(status = 0))

                        frame.isCommand(0xAC, 0x22, 0xCA) ->
                            listOf(FakeBleTransport.intervalAck(0))

                        else -> emptyList()
                    }
                }

            val protocol = InkCardProtocol(transport, readyPollIntervalMs = 1L, intervalRetryDelayMs = 1L)
            val seenSlides = mutableListOf<Int>()
            protocol.uploadSlideshow(
                packedSlides = sevenSlides,
                intervalSec = 5, // Below 30s hardware floor -> clamped to 30
                onProgress = { current, total, _ ->
                    assertEquals(6, total)
                    seenSlides.add(current)
                },
            )

            assertEquals(listOf(1, 2, 3, 4, 5, 6), seenSlides)
            assertArrayEquals(
                byteArrayOf(0xAC.toByte(), 0x21, 0xCA.toByte()),
                transport.writtenFrames.first(),
            )

            val capFrames = transport.writtenFrames.filter { it.isCommand(0xAC, 0x20, 0xCA) }
            assertEquals(6, capFrames.size)
            capFrames.forEachIndexed { idx, frame ->
                assertEquals(2, frame[5].toInt() and 0xFF)
                assertEquals(idx, frame[7].toInt() and 0xFF)
            }

            val intervalFrame = transport.writtenFrames.last()
            assertArrayEquals(
                byteArrayOf(0xAC.toByte(), 0x22, 0xCA.toByte(), 0x02, 0x00, 0x1E),
                intervalFrame,
            )
        }

    @Test(expected = BleProtocolException::class)
    fun intervalRejectionThrowsImmediately() =
        runBlocking {
            val transport =
                FakeBleTransport { frame, _ ->
                    if (frame.isCommand(0xAC, 0x22, 0xCA)) {
                        listOf(FakeBleTransport.intervalAck(status = 1))
                    } else {
                        emptyList()
                    }
                }

            val protocol =
                InkCardProtocol(
                    transport = transport,
                    commandTimeoutMs = 200L,
                    intervalMaxAttempts = 5,
                    intervalRetryDelayMs = 1L,
                )
            protocol.setSlideshowInterval(30)
        }

    @Test(expected = BleProtocolException::class)
    fun timeoutErrorIsRaisedWhenNoResponseArrives(): Unit =
        runBlocking {
            val transport = FakeBleTransport { _, _ -> emptyList() }
            val protocol = InkCardProtocol(transport, commandTimeoutMs = 50L)
            protocol.queryCapabilities()
        }

    @Test
    fun stopSlideshowSendsClearCommandAndSucceeds(): Unit =
        runBlocking {
            val transport =
                FakeBleTransport { frame, _ ->
                    if (frame.isCommand(0xAC, 0x21, 0xCA)) {
                        listOf(FakeBleTransport.clearAck(0))
                    } else {
                        emptyList()
                    }
                }

            val protocol = InkCardProtocol(transport, commandTimeoutMs = 200L)
            protocol.stopSlideshow()

            assertEquals(1, transport.writtenFrames.size)
            assertArrayEquals(
                byteArrayOf(0xAC.toByte(), 0x21, 0xCA.toByte()),
                transport.writtenFrames.first(),
            )
        }

    private fun ByteArray.isCommand(
        b0: Int,
        b1: Int,
        b2: Int,
    ): Boolean =
        size >= 3 &&
            (this[0].toInt() and 0xFF) == b0 &&
            (this[1].toInt() and 0xFF) == b1 &&
            (this[2].toInt() and 0xFF) == b2

    private fun ByteArray.isDataPacket(seq: Int): Boolean =
        size >= 4 &&
            (this[0].toInt() and 0xFF) == 0xAC &&
            (this[1].toInt() and 0xFF) == 0x02 &&
            (((this[2].toInt() and 0xFF) shl 8) or (this[3].toInt() and 0xFF)) == seq
}
