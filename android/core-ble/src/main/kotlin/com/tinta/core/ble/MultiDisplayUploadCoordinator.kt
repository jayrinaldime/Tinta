package com.tinta.core.ble

import com.tinta.core.model.DEFAULT_MAX_SLIDESHOW_SLOTS
import com.tinta.core.model.DisplayProfile
import com.tinta.core.model.TargetDeviceSpec
import com.tinta.core.model.UploadState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

/**
 * Payload sent to one or more compatible displays by [MultiDisplayUploadCoordinator].
 */
sealed interface UploadPayload {
    data class SingleImage(
        val packedBytes: ByteArray,
    ) : UploadPayload {
        override fun equals(other: Any?): Boolean =
            this === other || (other is SingleImage && packedBytes.contentEquals(other.packedBytes))

        override fun hashCode(): Int = packedBytes.contentHashCode()
    }

    data class Slideshow(
        val packedSlides: List<ByteArray>,
        val intervalSec: Int,
        val maxSlides: Int = DEFAULT_MAX_SLIDESHOW_SLOTS,
    ) : UploadPayload {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is Slideshow) return false
            if (intervalSec != other.intervalSec || maxSlides != other.maxSlides) return false
            if (packedSlides.size != other.packedSlides.size) return false
            return packedSlides.indices.all { i -> packedSlides[i].contentEquals(other.packedSlides[i]) }
        }

        override fun hashCode(): Int {
            var result = packedSlides.fold(1) { acc, bytes -> 31 * acc + bytes.contentHashCode() }
            result = 31 * result + intervalSec
            result = 31 * result + maxSlides
            return result
        }
    }

    data class ClearDisplay(
        val whitePackedBytes: ByteArray,
    ) : UploadPayload {
        override fun equals(other: Any?): Boolean =
            this === other || (other is ClearDisplay && whitePackedBytes.contentEquals(other.whitePackedBytes))

        override fun hashCode(): Int = whitePackedBytes.contentHashCode()
    }

    data class PlayStoredSlideshow(
        val intervalSec: Int,
    ) : UploadPayload
}

/**
 * Summary returned after a sequential multi-display upload finishes.
 */
data class MultiDisplayUploadResult(
    val succeededDisplays: List<DisplayProfile>,
    val failedDisplays: List<Pair<DisplayProfile, String>>,
    val updatedCapabilities: Map<String, InkCardCapabilities>,
)

/**
 * Coordinates sequential connect -> upload -> disconnect transfers across one or more
 * compatible [DisplayProfile]s, emitting plain user-friendly [UploadState] updates.
 */
class MultiDisplayUploadCoordinator(
    private val transportFactory: BleTransportFactory,
    private val protocolFactory: (BleTransport) -> InkCardProtocol = { transport ->
        InkCardProtocol(transport)
    },
    private val onStateChanged: (UploadState) -> Unit = {},
    private val refreshCountdownSeconds: Int = DEFAULT_REFRESH_COUNTDOWN_SECONDS,
) {
    private val _state = MutableStateFlow<UploadState>(UploadState.Idle)
    val state: StateFlow<UploadState> = _state.asStateFlow()

    /**
     * Validates display compatibility and uploads [payload] sequentially to every display
     * in [displays]. Returns per-display outcomes for UI display and profile updates.
     */
    suspend fun upload(
        displays: List<DisplayProfile>,
        projectSpec: TargetDeviceSpec,
        payload: UploadPayload,
    ): MultiDisplayUploadResult {
        if (displays.isEmpty()) {
            emit(UploadState.Failed("Choose at least one display to upload to."))
            return MultiDisplayUploadResult(emptyList(), emptyList(), emptyMap())
        }

        if (payload is UploadPayload.Slideshow && payload.packedSlides.isEmpty()) {
            emit(UploadState.Failed("Add at least one slide before uploading a slideshow."))
            return MultiDisplayUploadResult(emptyList(), emptyList(), emptyMap())
        }

        val incompatible = displays.filterNot { it.spec.isCompatibleWith(projectSpec) }
        if (incompatible.isNotEmpty()) {
            val names = incompatible.joinToString(", ") { it.displayIdentity().primaryTitle }
            val message =
                "These displays use a different screen size or color mode than this project: $names."
            emit(UploadState.Failed(message))
            return MultiDisplayUploadResult(
                succeededDisplays = emptyList(),
                failedDisplays = incompatible.map { it to message },
                updatedCapabilities = emptyMap(),
            )
        }

        val offlineOnly = displays.filter { it.bleAddress.isNullOrBlank() }
        if (offlineOnly.isNotEmpty()) {
            val names = offlineOnly.joinToString(", ") { it.displayIdentity().primaryTitle }
            val message = "Connect these displays over Bluetooth before uploading: $names."
            emit(UploadState.Failed(message))
            return MultiDisplayUploadResult(
                succeededDisplays = emptyList(),
                failedDisplays = offlineOnly.map { it to message },
                updatedCapabilities = emptyMap(),
            )
        }

        emit(UploadState.Preparing())

        val succeeded = mutableListOf<DisplayProfile>()
        val failed = mutableListOf<Pair<DisplayProfile, String>>()
        val capabilitiesById = mutableMapOf<String, InkCardCapabilities>()

        for (display in displays) {
            val address = requireNotNull(display.bleAddress)
            val displayLabel = display.displayIdentity().primaryTitle
            val transport = transportFactory.create()
            emit(UploadState.Connecting(displayLabel))

            var alreadyDisconnected = false
            try {
                transport.connect(address)
                val protocol = protocolFactory(transport)
                val caps =
                    when (payload) {
                        is UploadPayload.SingleImage -> {
                            emit(
                                UploadState.Uploading(
                                    displayName = displayLabel,
                                    currentSlide = 1,
                                    totalSlides = 1,
                                    fraction = 0f,
                                ),
                            )
                            val res =
                                protocol.uploadSingleImage(
                                    packedBytes = payload.packedBytes,
                                    onProgress = { fraction ->
                                        emit(
                                            UploadState.Uploading(
                                                displayName = displayLabel,
                                                currentSlide = 1,
                                                totalSlides = 1,
                                                fraction = fraction,
                                            ),
                                        )
                                    },
                                    onRefreshing = {
                                        emit(
                                            UploadState.Refreshing(
                                                displayName = displayLabel,
                                                currentSlide = 1,
                                                totalSlides = 1,
                                            ),
                                        )
                                    },
                                )
                            // Disconnect is safe once 91 02 00 arrives; hold Refreshing during the ~22s screen flash.
                            alreadyDisconnected = true
                            withContext(NonCancellable) {
                                runCatching { transport.disconnect() }
                            }
                            waitRefreshCountdown(displayLabel, currentSlide = 1, totalSlides = 1)
                            res
                        }

                        is UploadPayload.ClearDisplay -> {
                            protocol.stopSlideshow()
                            emit(
                                UploadState.Uploading(
                                    displayName = displayLabel,
                                    currentSlide = 1,
                                    totalSlides = 1,
                                    fraction = 0f,
                                ),
                            )
                            val res =
                                protocol.uploadSingleImage(
                                    packedBytes = payload.whitePackedBytes,
                                    onProgress = { fraction ->
                                        emit(
                                            UploadState.Uploading(
                                                displayName = displayLabel,
                                                currentSlide = 1,
                                                totalSlides = 1,
                                                fraction = fraction,
                                            ),
                                        )
                                    },
                                    onRefreshing = {
                                        emit(
                                            UploadState.Refreshing(
                                                displayName = displayLabel,
                                                currentSlide = 1,
                                                totalSlides = 1,
                                            ),
                                        )
                                    },
                                )
                            alreadyDisconnected = true
                            withContext(NonCancellable) {
                                runCatching { transport.disconnect() }
                            }
                            waitRefreshCountdown(displayLabel, currentSlide = 1, totalSlides = 1)
                            res
                        }

                        is UploadPayload.Slideshow -> {
                            val total = payload.packedSlides.take(payload.maxSlides.coerceAtLeast(0)).size
                            emit(
                                UploadState.Uploading(
                                    displayName = displayLabel,
                                    currentSlide = 1,
                                    totalSlides = total,
                                    fraction = 0f,
                                ),
                            )
                            val res =
                                protocol.uploadSlideshow(
                                    packedSlides = payload.packedSlides,
                                    intervalSec = payload.intervalSec,
                                    maxSlides = payload.maxSlides,
                                    onProgress = { currentSlide, totalSlides, fraction ->
                                        emit(
                                            UploadState.Uploading(
                                                displayName = displayLabel,
                                                currentSlide = currentSlide,
                                                totalSlides = totalSlides,
                                                fraction = fraction,
                                            ),
                                        )
                                    },
                                    onRefreshing = { currentSlide, totalSlides ->
                                        emit(
                                            UploadState.Refreshing(
                                                displayName = displayLabel,
                                                currentSlide = currentSlide,
                                                totalSlides = totalSlides,
                                            ),
                                        )
                                    },
                                )
                            alreadyDisconnected = true
                            withContext(NonCancellable) {
                                runCatching { transport.disconnect() }
                            }
                            waitRefreshCountdown(displayLabel, currentSlide = total, totalSlides = total)
                            res
                        }

                        is UploadPayload.PlayStoredSlideshow -> {
                            val caps =
                                protocol.queryCapabilities(
                                    mode = InkCardProtocol.MODE_CAROUSEL,
                                    index = 0,
                                )
                            if (caps.storedImages < 2) {
                                val countLabel =
                                    if (caps.storedImages == 1) "1 slide" else "${caps.storedImages} slides"
                                throw BleProtocolException(
                                    "Only $countLabel stored on $displayLabel. Upload slides first to play a slideshow.",
                                )
                            }
                            protocol.setSlideshowInterval(payload.intervalSec)
                            caps
                        }
                    }

                capabilitiesById[display.id] = caps
                succeeded.add(display)
            } catch (cancel: CancellationException) {
                emit(UploadState.Failed("Upload canceled."))
                throw cancel
            } catch (ex: Exception) {
                failed.add(display to (ex.message ?: "Could not finish uploading to $displayLabel."))
            } finally {
                if (!alreadyDisconnected) {
                    withContext(NonCancellable) {
                        runCatching { transport.disconnect() }
                    }
                }
            }
        }

        when {
            failed.isEmpty() -> {
                val summary =
                    if (succeeded.size == 1) {
                        val targetLabel = succeeded.first().displayIdentity().primaryTitle
                        when (payload) {
                            is UploadPayload.ClearDisplay -> "Cleared $targetLabel."
                            is UploadPayload.PlayStoredSlideshow -> {
                                val count = capabilitiesById[succeeded.first().id]?.storedImages
                                if (count != null && count > 0) {
                                    "Playing $count stored slides on $targetLabel."
                                } else {
                                    "Slideshow started on $targetLabel."
                                }
                            }
                            else -> "Uploaded to $targetLabel."
                        }
                    } else {
                        when (payload) {
                            is UploadPayload.ClearDisplay -> "Cleared all ${succeeded.size} displays."
                            is UploadPayload.PlayStoredSlideshow ->
                                "Started slideshow on all ${succeeded.size} displays."
                            else -> "Uploaded to all ${succeeded.size} displays."
                        }
                    }
                emit(
                    UploadState.Completed(
                        summary = summary,
                        succeededCount = succeeded.size,
                        failedDisplays = emptyList(),
                    ),
                )
            }

            succeeded.isEmpty() -> {
                val firstError = failed.first().second
                val summary =
                    if (failed.size == 1) {
                        firstError
                    } else {
                        "Could not upload to any selected displays."
                    }
                emit(UploadState.Failed(summary))
            }

            else -> {
                val failedNames = failed.map { it.first.displayIdentity().primaryTitle }
                val verb =
                    when (payload) {
                        is UploadPayload.ClearDisplay -> "Cleared"
                        is UploadPayload.PlayStoredSlideshow -> "Started slideshow on"
                        else -> "Uploaded to"
                    }
                emit(
                    UploadState.Completed(
                        summary =
                            "$verb ${succeeded.size} of ${displays.size} displays. " +
                                "Couldn't reach: ${failedNames.joinToString(", ")}.",
                        succeededCount = succeeded.size,
                        failedDisplays = failedNames,
                    ),
                )
            }
        }

        return MultiDisplayUploadResult(succeeded, failed, capabilitiesById)
    }

    /**
     * Connects to a single display and stops its active slideshow (`AC 21 CA`).
     */
    suspend fun stopSlideshow(display: DisplayProfile) {
        val displayLabel = display.displayIdentity().primaryTitle
        val address =
            display.bleAddress?.takeIf { it.isNotBlank() }
                ?: throw BleProtocolException("Connect $displayLabel over Bluetooth first.")
        val transport = transportFactory.create()
        emit(UploadState.Connecting(displayLabel))
        try {
            transport.connect(address)
            protocolFactory(transport).stopSlideshow()
            emit(
                UploadState.Completed(
                    summary = "Stopped slideshow on $displayLabel.",
                    succeededCount = 1,
                ),
            )
        } catch (cancel: CancellationException) {
            emit(UploadState.Failed("Canceled."))
            throw cancel
        } catch (ex: Exception) {
            emit(UploadState.Failed(ex.message ?: "Could not stop slideshow on $displayLabel."))
            throw ex
        } finally {
            withContext(NonCancellable) {
                runCatching { transport.disconnect() }
            }
        }
    }

    /**
     * Connects to a single display, clears all stored slideshow images (`AC 21 CA`), and uploads
     * an all-white frame so the screen is completely blank.
     */
    suspend fun clearDisplay(
        display: DisplayProfile,
        whitePackedBytes: ByteArray,
    ): InkCardCapabilities {
        val displayLabel = display.displayIdentity().primaryTitle
        val address =
            display.bleAddress?.takeIf { it.isNotBlank() }
                ?: throw BleProtocolException("Connect $displayLabel over Bluetooth first.")
        val transport = transportFactory.create()
        emit(UploadState.Connecting(displayLabel))
        var alreadyDisconnected = false
        try {
            transport.connect(address)
            val protocol = protocolFactory(transport)
            protocol.stopSlideshow()
            emit(UploadState.Uploading(displayName = displayLabel, fraction = 0f))
            val caps =
                protocol.uploadSingleImage(
                    packedBytes = whitePackedBytes,
                    onProgress = { fraction ->
                        emit(UploadState.Uploading(displayName = displayLabel, fraction = fraction))
                    },
                    onRefreshing = {
                        emit(UploadState.Refreshing(displayName = displayLabel))
                    },
                )
            alreadyDisconnected = true
            withContext(NonCancellable) {
                runCatching { transport.disconnect() }
            }
            waitRefreshCountdown(displayLabel, currentSlide = 1, totalSlides = 1)
            emit(
                UploadState.Completed(
                    summary = "Cleared $displayLabel.",
                    succeededCount = 1,
                ),
            )
            return caps
        } catch (cancel: CancellationException) {
            emit(UploadState.Failed("Canceled."))
            throw cancel
        } catch (ex: Exception) {
            emit(UploadState.Failed(ex.message ?: "Could not clear $displayLabel."))
            throw ex
        } finally {
            if (!alreadyDisconnected) {
                withContext(NonCancellable) {
                    runCatching { transport.disconnect() }
                }
            }
        }
    }

    /**
     * Connects to a single display and renames its advertised Bluetooth name (`AC 30 CA 0B`).
     */
    suspend fun renameDisplay(
        display: DisplayProfile,
        newName: String,
    ) {
        val displayLabel = display.displayIdentity().primaryTitle
        val address =
            display.bleAddress?.takeIf { it.isNotBlank() }
                ?: throw BleProtocolException("Connect $displayLabel over Bluetooth first.")
        val transport = transportFactory.create()
        emit(UploadState.Connecting(displayLabel))
        try {
            transport.connect(address)
            val protocol = protocolFactory(transport)
            // Wake the display's command session (matches official app handshake) before renaming.
            try {
                protocol.queryCapabilities()
            } catch (_: BleProtocolException) {
                // Ignore wake-up query timeout; proceed to rename.
            }
            protocol.renameDevice(newName)
            emit(
                UploadState.Completed(
                    summary = "Renamed display to $newName.",
                    succeededCount = 1,
                ),
            )
        } catch (cancel: CancellationException) {
            emit(UploadState.Failed("Canceled."))
            throw cancel
        } catch (ex: Exception) {
            emit(UploadState.Failed(ex.message ?: "Could not rename $displayLabel."))
            throw ex
        } finally {
            withContext(NonCancellable) {
                runCatching { transport.disconnect() }
            }
        }
    }

    private suspend fun waitRefreshCountdown(
        displayName: String,
        currentSlide: Int,
        totalSlides: Int,
    ) {
        if (refreshCountdownSeconds <= 0) return
        for (remaining in refreshCountdownSeconds downTo 1) {
            emit(
                UploadState.Refreshing(
                    displayName = displayName,
                    currentSlide = currentSlide,
                    totalSlides = totalSlides,
                    remainingSeconds = remaining,
                ),
            )
            delay(1_000L)
        }
    }

    /**
     * Resets the observable state back to [UploadState.Idle].
     */
    fun reset() {
        emit(UploadState.Idle)
    }

    private fun emit(next: UploadState) {
        _state.value = next
        onStateChanged(next)
    }

    companion object {
        const val DEFAULT_REFRESH_COUNTDOWN_SECONDS: Int = 22
    }
}
