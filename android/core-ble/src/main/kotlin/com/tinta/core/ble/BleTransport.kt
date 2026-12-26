package com.tinta.core.ble

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID

/**
 * Shared Nordic UART Service (NUS) UUIDs and transport constants for `inkcard-A0-6`.
 */
object BleConstants {
    val NUS_SERVICE_UUID: UUID = UUID.fromString("6e400001-b5a3-f393-e0a9-e50e24dcca9e")
    val NUS_WRITE_CHAR_UUID: UUID = UUID.fromString("6e400002-b5a3-f393-e0a9-e50e24dcca9e")
    val NUS_NOTIFY_CHAR_UUID: UUID = UUID.fromString("6e400003-b5a3-f393-e0a9-e50e24dcca9e")
    val CCCD_UUID: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

    const val DEVICE_NAME_PREFIX: String = "inkcard"
    const val REQUESTED_MTU: Int = 517
    const val MIN_REQUIRED_MTU: Int = 421
    const val DEFAULT_SCAN_TIMEOUT_MS: Long = 20_000L
}

/**
 * Minimal BLE GATT transport abstraction so [InkCardProtocol] and
 * [MultiDisplayUploadCoordinator] have zero Android framework dependencies.
 */
interface BleTransport {
    /**
     * Connects to the peripheral at [address], negotiates MTU, enables notifications,
     * and returns the negotiated MTU in bytes.
     */
    suspend fun connect(address: String): Int

    /**
     * Writes [payload] using GATT Write With Response and suspends until acknowledged.
     */
    suspend fun writeWithResponse(payload: ByteArray)

    /**
     * Cold or hot stream of raw notification frames received from the NUS notify characteristic.
     */
    val notifications: Flow<ByteArray>

    /**
     * Closes the active connection and releases transport resources. Safe to call repeatedly.
     */
    suspend fun disconnect()
}

/**
 * Factory creating a fresh [BleTransport] instance per display connection.
 */
fun interface BleTransportFactory {
    fun create(): BleTransport
}

/**
 * Nearby compatible display discovered during BLE scanning.
 */
data class DiscoveredBleDevice(
    val address: String,
    val name: String,
    val rssi: Int,
)

/**
 * Single timestamped entry recorded for the optional collapsed Bluetooth Diagnostics drawer.
 */
data class BleDiagnosticEntry(
    val timestampMs: Long,
    val direction: String,
    val summary: String,
)

/**
 * Bounded in-memory ring buffer storing recent BLE events for optional diagnostics only.
 * Never exposed in normal user-facing progress copy.
 */
class BleDiagnosticsBuffer(
    private val capacity: Int = 200,
) {
    init {
        require(capacity > 0) { "capacity must be positive: $capacity" }
    }

    private val lock = Any()
    private val entriesList = ArrayDeque<BleDiagnosticEntry>(capacity)
    private val _entries = MutableStateFlow<List<BleDiagnosticEntry>>(emptyList())

    val entries: StateFlow<List<BleDiagnosticEntry>> = _entries.asStateFlow()

    fun record(
        direction: String,
        summary: String,
        timestampMs: Long = System.currentTimeMillis(),
    ) {
        synchronized(lock) {
            if (entriesList.size >= capacity) {
                entriesList.removeFirst()
            }
            entriesList.addLast(BleDiagnosticEntry(timestampMs, direction, summary))
            _entries.value = entriesList.toList()
        }
    }

    fun recordBytes(
        direction: String,
        bytes: ByteArray,
        maxBytes: Int = 24,
    ) {
        val hex =
            bytes
                .take(maxBytes)
                .joinToString(" ") { b -> "%02X".format(b.toInt() and 0xFF) }
        val suffix = if (bytes.size > maxBytes) " … (${bytes.size}B)" else " (${bytes.size}B)"
        record(direction, hex + suffix)
    }

    fun clear() {
        synchronized(lock) {
            entriesList.clear()
            _entries.value = emptyList()
        }
    }
}
