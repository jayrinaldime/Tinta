package com.tinta.core.ble

import com.tinta.core.model.DisplayProfile
import com.tinta.core.model.TargetDeviceSpec
import com.tinta.core.model.UploadState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BleDiagnosticsAndProtocolExtraTest {
    @Test
    fun `BleDiagnosticsBuffer enforces positive capacity and evicts oldest entries`() {
        var threw = false
        try {
            BleDiagnosticsBuffer(capacity = 0)
        } catch (_: IllegalArgumentException) {
            threw = true
        }
        assertTrue(threw)

        val buf = BleDiagnosticsBuffer(capacity = 2)
        buf.record("TX", "one", timestampMs = 1L)
        buf.record("RX", "two", timestampMs = 2L)
        buf.recordBytes("TX", byteArrayOf(0xAC.toByte(), 0x20, 0xCA.toByte()))
        assertEquals(2, buf.entries.value.size)
        assertEquals("two", buf.entries.value[0].summary)
        assertTrue(
            buf.entries.value[1]
                .summary
                .startsWith("AC 20 CA"),
        )

        buf.clear()
        assertTrue(buf.entries.value.isEmpty())
    }

    @Test
    fun `UploadPayload Slideshow implements content-based equals and hashCode`() {
        val a = UploadPayload.Slideshow(listOf(byteArrayOf(1, 2), byteArrayOf(3, 4)), intervalSec = 60)
        val b = UploadPayload.Slideshow(listOf(byteArrayOf(1, 2), byteArrayOf(3, 4)), intervalSec = 60)
        val c = UploadPayload.Slideshow(listOf(byteArrayOf(1, 2), byteArrayOf(3, 5)), intervalSec = 60)

        assertEquals(a, b)
        assertEquals(a.hashCode(), b.hashCode())
        assertNotEquals(a, c)
    }

    @Test
    fun `buildRenameCommand enforces 1 to 11 UTF-8 bytes`() {
        val cmd = InkCardProtocol.buildRenameCommand("Desk")
        assertEquals(15, cmd.size)
        assertEquals('D'.code.toByte(), cmd[4])
        assertEquals(0x20.toByte(), cmd[14])

        var threw = false
        try {
            InkCardProtocol.buildRenameCommand("123456789012")
        } catch (_: IllegalArgumentException) {
            threw = true
        }
        assertTrue(threw)
    }

    @Test
    fun `waitUntilReady fails fast on DISCONNECTED instead of spinning until readyTimeout`() =
        runBlocking {
            var writeCount = 0
            val failingTransport =
                object : BleTransport {
                    override suspend fun connect(address: String): Int = 517

                    override suspend fun writeWithResponse(payload: ByteArray) {
                        writeCount++
                        throw BleProtocolException("Disconnected", reason = BleErrorReason.DISCONNECTED)
                    }

                    override val notifications: Flow<ByteArray> = MutableSharedFlow()

                    override suspend fun disconnect() = Unit
                }
            val protocol =
                InkCardProtocol(
                    transport = failingTransport,
                    readyTimeoutMs = 10_000L,
                    readyPollIntervalMs = 10L,
                )
            var caught: BleProtocolException? = null
            try {
                protocol.waitUntilReady()
            } catch (ex: BleProtocolException) {
                caught = ex
            }
            assertEquals(1, writeCount)
            assertEquals(BleErrorReason.DISCONNECTED, caught?.reason)
        }

    @Test
    fun `MultiDisplayUploadCoordinator rejects empty displays and offline-only displays`() =
        runBlocking {
            val states = mutableListOf<UploadState>()
            val coordinator =
                MultiDisplayUploadCoordinator(
                    transportFactory = { FakeBleTransport() },
                    onStateChanged = { states += it },
                    refreshCountdownSeconds = 0,
                )
            val spec = TargetDeviceSpec()
            val payload = UploadPayload.SingleImage(ByteArray(10))

            coordinator.upload(emptyList(), spec, payload)
            assertTrue(states.last() is UploadState.Failed)

            val offline = DisplayProfile(id = "off", bleAddress = null, nickname = "Offline", spec = spec)
            coordinator.upload(listOf(offline), spec, payload)
            assertTrue(states.last() is UploadState.Failed)
        }
}
