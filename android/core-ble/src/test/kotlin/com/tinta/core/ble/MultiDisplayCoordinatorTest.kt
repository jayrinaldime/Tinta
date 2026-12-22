package com.tinta.core.ble

import com.tinta.core.model.DisplayProfile
import com.tinta.core.model.TargetDeviceSpec
import com.tinta.core.model.UploadState
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MultiDisplayCoordinatorTest {
    private val defaultSpec = TargetDeviceSpec()
    private val deskDisplay =
        DisplayProfile(
            id = "AA:BB:CC:DD:EE:01",
            bleAddress = "AA:BB:CC:DD:EE:01",
            nickname = "Desk Display",
            spec = defaultSpec,
        )
    private val studioDisplay =
        DisplayProfile(
            id = "AA:BB:CC:DD:EE:02",
            bleAddress = "AA:BB:CC:DD:EE:02",
            nickname = "Studio Wall",
            spec = defaultSpec,
        )

    @Test
    fun uploadsSequentiallyAcrossTwoDisplays() =
        runBlocking {
            val events = mutableListOf<String>()
            val states = mutableListOf<UploadState>()

            val coordinator =
                MultiDisplayUploadCoordinator(
                    transportFactory = {
                        FakeBleTransport(
                            onConnect = { addr -> events.add("connect:$addr") },
                            onDisconnect = { events.add("disconnect") },
                            responder = { frame, _ ->
                                when {
                                    frame.prefixIs(0xAC, 0x20, 0xCA) ->
                                        listOf(FakeBleTransport.capabilityResponse(batteryPercent = 80))

                                    frame.prefixIs(0xAC, 0x2F, 0xCA) ->
                                        listOf(FakeBleTransport.readyResponse(busy = false))

                                    frame.prefixIs(0xAC, 0x02) ->
                                        listOf(FakeBleTransport.projectionResult(status = 0))

                                    else -> emptyList()
                                }
                            },
                        )
                    },
                    protocolFactory = { transport ->
                        InkCardProtocol(transport, readyPollIntervalMs = 1L, intervalRetryDelayMs = 1L)
                    },
                    onStateChanged = { states.add(it) },
                    refreshCountdownSeconds = 0,
                )

            val result =
                coordinator.upload(
                    displays = listOf(deskDisplay, studioDisplay),
                    projectSpec = defaultSpec,
                    payload = UploadPayload.SingleImage(ByteArray(414) { 0x01 }),
                )

            assertEquals(2, result.succeededDisplays.size)
            assertTrue(result.failedDisplays.isEmpty())
            assertEquals(
                listOf(
                    "connect:AA:BB:CC:DD:EE:01",
                    "disconnect",
                    "connect:AA:BB:CC:DD:EE:02",
                    "disconnect",
                ),
                events,
            )

            val finalState = states.last() as UploadState.Completed
            assertEquals(2, finalState.succeededCount)
            assertTrue(finalState.failedDisplays.isEmpty())
            assertFalse(finalState.summary.contains("AC 20", ignoreCase = true))
            assertFalse(finalState.summary.contains("MTU", ignoreCase = true))
        }

    @Test
    fun rejectsIncompatibleDisplayBeforeConnecting() =
        runBlocking {
            var factoryCalled = false
            val otherDisplay =
                DisplayProfile(
                    id = "AA:BB:CC:DD:EE:99",
                    bleAddress = "AA:BB:CC:DD:EE:99",
                    nickname = "Mini Tag",
                    spec = TargetDeviceSpec(model = "mini-296", width = 296, height = 128, colorCount = 3),
                )

            val coordinator =
                MultiDisplayUploadCoordinator(
                    transportFactory = {
                        factoryCalled = true
                        FakeBleTransport()
                    },
                )

            val result =
                coordinator.upload(
                    displays = listOf(deskDisplay, otherDisplay),
                    projectSpec = defaultSpec,
                    payload = UploadPayload.SingleImage(ByteArray(414)),
                )

            assertFalse(factoryCalled)
            assertTrue(result.succeededDisplays.isEmpty())
            assertEquals(1, result.failedDisplays.size)
            assertTrue(coordinator.state.value is UploadState.Failed)
        }

    @Test
    fun reportsPartialFailureWhenSecondDisplayDrops() =
        runBlocking {
            var attempt = 0
            val coordinator =
                MultiDisplayUploadCoordinator(
                    transportFactory = {
                        val isSecond = attempt++ == 1
                        FakeBleTransport(
                            responder = { frame, _ ->
                                when {
                                    frame.prefixIs(0xAC, 0x20, 0xCA) ->
                                        listOf(FakeBleTransport.capabilityResponse())

                                    frame.prefixIs(0xAC, 0x2F, 0xCA) ->
                                        listOf(FakeBleTransport.readyResponse(busy = false))

                                    frame.prefixIs(0xAC, 0x02) ->
                                        if (isSecond) {
                                            listOf(FakeBleTransport.projectionResult(status = 1))
                                        } else {
                                            listOf(FakeBleTransport.projectionResult(status = 0))
                                        }

                                    else -> emptyList()
                                }
                            },
                        )
                    },
                    protocolFactory = { transport ->
                        InkCardProtocol(transport, readyPollIntervalMs = 1L, intervalRetryDelayMs = 1L)
                    },
                    refreshCountdownSeconds = 0,
                )

            val result =
                coordinator.upload(
                    displays = listOf(deskDisplay, studioDisplay),
                    projectSpec = defaultSpec,
                    payload = UploadPayload.SingleImage(ByteArray(414)),
                )

            assertEquals(listOf(deskDisplay), result.succeededDisplays)
            assertEquals(1, result.failedDisplays.size)
            assertEquals(studioDisplay, result.failedDisplays.first().first)

            val finalState = coordinator.state.value as UploadState.Completed
            assertEquals(1, finalState.succeededCount)
            assertEquals(listOf("Studio Wall"), finalState.failedDisplays)
            assertTrue(finalState.summary.contains("Studio Wall"))
        }

    private fun ByteArray.prefixIs(vararg prefix: Int): Boolean {
        if (size < prefix.size) return false
        return prefix.indices.all { idx -> (this[idx].toInt() and 0xFF) == prefix[idx] }
    }
}
