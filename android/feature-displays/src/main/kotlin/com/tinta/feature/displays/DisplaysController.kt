package com.tinta.feature.displays

import com.tinta.core.ble.BleDiagnosticEntry
import com.tinta.core.ble.DiscoveredBleDevice
import com.tinta.core.model.DisplayProfile
import com.tinta.core.model.ProjectOrientation
import com.tinta.core.model.TargetDeviceSpec
import com.tinta.core.model.newEntityId
import com.tinta.core.storage.DisplayProfileStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * UI state shared by [FirstRunDisplayScreen], [DisplayPill], and [DisplaysBottomSheet].
 */
data class DisplaysUiState(
    val savedDisplays: List<DisplayProfile> = emptyList(),
    val activeDisplay: DisplayProfile? = null,
    val discoveredDevices: List<DiscoveredBleDevice> = emptyList(),
    val isScanning: Boolean = false,
    val isConnecting: Boolean = false,
    val isConnected: Boolean = false,
    val statusMessage: String? = null,
    val errorMessage: String? = null,
    val diagnostics: List<BleDiagnosticEntry> = emptyList(),
) {
    val hasAnyDisplay: Boolean
        get() = savedDisplays.isNotEmpty()
}

/**
 * Manages locally saved [DisplayProfile]s and live nearby BLE scan results.
 */
class DisplaysController(
    private val displayStore: DisplayProfileStore,
) {
    private val _uiState = MutableStateFlow(loadInitialState())
    val uiState: StateFlow<DisplaysUiState> = _uiState.asStateFlow()

    private fun loadInitialState(): DisplaysUiState {
        val snapshot = displayStore.readSnapshot()
        return DisplaysUiState(
            savedDisplays = snapshot.displays,
            activeDisplay = snapshot.activeDisplay,
        )
    }

    fun refreshFromStore() {
        val snapshot = displayStore.readSnapshot()
        _uiState.update { state ->
            state.copy(
                savedDisplays = snapshot.displays,
                activeDisplay = snapshot.activeDisplay,
            )
        }
    }

    fun setScanning(scanning: Boolean) {
        _uiState.update {
            it.copy(
                isScanning = scanning,
                errorMessage = if (scanning) null else it.errorMessage,
            )
        }
    }

    fun updateDiscoveredDevices(devices: List<DiscoveredBleDevice>) {
        _uiState.update { it.copy(discoveredDevices = devices) }
    }

    fun setConnecting(
        connecting: Boolean,
        message: String? = null,
    ) {
        _uiState.update {
            it.copy(
                isConnecting = connecting,
                statusMessage = message,
                errorMessage = if (connecting) null else it.errorMessage,
            )
        }
    }

    fun setError(message: String?) {
        _uiState.update {
            it.copy(
                isScanning = false,
                isConnecting = false,
                errorMessage = message,
            )
        }
    }

    fun updateDiagnostics(entries: List<BleDiagnosticEntry>) {
        _uiState.update { it.copy(diagnostics = entries) }
    }

    /**
     * Saves or updates a connected BLE display, sets it active, and updates battery/slot info.
     */
    fun saveConnectedDisplay(
        device: DiscoveredBleDevice,
        nickname: String? = null,
        spec: TargetDeviceSpec = TargetDeviceSpec(),
        batteryPercent: Int? = null,
        storedCount: Int? = null,
    ): DisplayProfile {
        val existing =
            displayStore.listDisplays().firstOrNull {
                it.bleAddress.equals(device.address, ignoreCase = true)
            }
        val resolvedName =
            nickname?.trim()?.takeIf { it.isNotEmpty() }
                ?: existing
                    ?.nickname
                    ?.takeIf {
                        it.isNotBlank() && !it.equals(spec.model, ignoreCase = true)
                    }.orEmpty()
        val profile =
            DisplayProfile(
                id = existing?.id ?: newEntityId(),
                bleAddress = device.address,
                nickname = resolvedName,
                spec = spec,
                lastBatteryPercent = batteryPercent ?: existing?.lastBatteryPercent,
                lastStoredCount = storedCount ?: existing?.lastStoredCount,
                portraitUploadOrientation = existing?.portraitUploadOrientation ?: ProjectOrientation.PORTRAIT,
                landscapeUploadOrientation = existing?.landscapeUploadOrientation ?: ProjectOrientation.LANDSCAPE_CW,
            )
        displayStore.upsertDisplay(profile, setActiveIfFirst = true)
        displayStore.setActiveDisplay(profile.id)
        _uiState.update {
            it.copy(
                savedDisplays = displayStore.listDisplays(),
                activeDisplay = profile,
                isConnecting = false,
                isConnected = true,
                statusMessage = "Connected to ${profile.displayIdentity().primaryTitle}",
                errorMessage = null,
            )
        }
        return profile
    }

    /**
     * Saves an offline-only default display profile (`552 x 768`, 6-Color) so the user can
     * immediately frame photos and build slideshows before pairing a physical display.
     */
    fun addOfflineDefaultDisplay(nickname: String = "My E-Ink Display"): DisplayProfile {
        val profile =
            DisplayProfile(
                id = newEntityId(),
                bleAddress = null,
                nickname = nickname.trim().ifEmpty { "My E-Ink Display" },
                spec = TargetDeviceSpec(),
            )
        displayStore.upsertDisplay(profile, setActiveIfFirst = true)
        displayStore.setActiveDisplay(profile.id)
        _uiState.update {
            it.copy(
                savedDisplays = displayStore.listDisplays(),
                activeDisplay = profile,
                isConnected = false,
                isScanning = false,
                statusMessage = null,
                errorMessage = null,
            )
        }
        return profile
    }

    fun selectActiveDisplay(displayId: String): DisplayProfile? {
        val selected = displayStore.setActiveDisplay(displayId)
        _uiState.update {
            it.copy(
                savedDisplays = displayStore.listDisplays(),
                activeDisplay = selected,
                isConnected = false,
                statusMessage = null,
                errorMessage = null,
            )
        }
        return selected
    }

    fun renameDisplay(
        displayId: String,
        nickname: String,
    ) {
        displayStore.renameDisplay(displayId, nickname.trim())
        refreshFromStore()
    }

    fun updateBatteryAndStored(
        displayId: String,
        batteryPercent: Int?,
        storedCount: Int?,
    ) {
        displayStore.updateBatteryAndStored(displayId, batteryPercent, storedCount)
        refreshFromStore()
    }

    fun updateUploadOrientation(
        displayId: String,
        orientation: ProjectOrientation,
    ) {
        displayStore.updateUploadOrientation(displayId, orientation)
        refreshFromStore()
    }

    fun removeDisplay(displayId: String) {
        val wasActive = _uiState.value.activeDisplay?.id == displayId
        displayStore.removeDisplay(displayId)
        val snapshot = displayStore.readSnapshot()
        _uiState.update { state ->
            state.copy(
                savedDisplays = snapshot.displays,
                activeDisplay = snapshot.activeDisplay,
                isConnected = if (wasActive) false else state.isConnected,
                isConnecting = if (wasActive) false else state.isConnecting,
                statusMessage = if (wasActive) null else state.statusMessage,
            )
        }
    }
}
