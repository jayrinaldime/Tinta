package com.tinta.core.ble.transport

import android.Manifest
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.pm.PackageManager
import android.os.ParcelUuid
import com.tinta.core.ble.BleConstants
import com.tinta.core.ble.BleDiagnosticsBuffer
import com.tinta.core.ble.DiscoveredBleDevice
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import java.util.concurrent.ConcurrentHashMap

/**
 * Scans for nearby E-Ink displays advertising the Nordic UART Service (`6e400001-...`)
 * or using the `inkcard` name prefix.
 */
class AndroidBleScanner(
    private val context: Context,
    private val diagnostics: BleDiagnosticsBuffer? = null,
) {
    /**
     * Emits deduplicated lists of compatible displays sorted by strongest signal (RSSI) first.
     * Scanning automatically stops when the flow collector cancels.
     */
    fun scanDevices(): Flow<List<DiscoveredBleDevice>> =
        callbackFlow {
            if (context.checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN) !=
                PackageManager.PERMISSION_GRANTED
            ) {
                close(SecurityException("Nearby Devices scan permission is required to find displays."))
                return@callbackFlow
            }

            val bluetoothManager = context.getSystemService(BluetoothManager::class.java)
            val adapter = bluetoothManager?.adapter
            val scanner = adapter?.bluetoothLeScanner
            if (adapter == null || !adapter.isEnabled || scanner == null) {
                close(IllegalStateException("Turn on Bluetooth to search for your E-Ink display."))
                return@callbackFlow
            }

            val discovered = ConcurrentHashMap<String, DiscoveredBleDevice>()
            val nusParcelUuid = ParcelUuid(BleConstants.NUS_SERVICE_UUID)

            val callback =
                object : ScanCallback() {
                    override fun onScanResult(
                        callbackType: Int,
                        result: ScanResult,
                    ) {
                        val record = result.scanRecord
                        val hasNus = record?.serviceUuids?.contains(nusParcelUuid) == true
                        val advertisedName =
                            record?.deviceName
                                ?: if (context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) ==
                                    PackageManager.PERMISSION_GRANTED
                                ) {
                                    runCatching { result.device.name }.getOrNull()
                                } else {
                                    null
                                }
                        val matchesName =
                            advertisedName?.startsWith(
                                BleConstants.DEVICE_NAME_PREFIX,
                                ignoreCase = true,
                            ) == true

                        if (!hasNus && !matchesName) return

                        val address = result.device.address ?: return
                        val displayName = advertisedName?.takeIf { it.isNotBlank() } ?: "E-Ink Display"
                        val entry = DiscoveredBleDevice(address, displayName, result.rssi)
                        val isNew = !discovered.containsKey(address)
                        discovered[address] = entry
                        if (isNew) {
                            diagnostics?.record("SCAN", "Found $displayName ($address) RSSI=${result.rssi}")
                        }
                        trySend(discovered.values.sortedByDescending { it.rssi })
                    }

                    override fun onScanFailed(errorCode: Int) {
                        diagnostics?.record("SCAN", "Scan failed with code=$errorCode")
                        close(IllegalStateException("Could not scan for displays (code $errorCode)."))
                    }
                }

            val settings =
                ScanSettings
                    .Builder()
                    .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
                    .build()

            diagnostics?.record("SCAN", "Started BLE scan")
            try {
                scanner.startScan(null, settings, callback)
            } catch (ex: SecurityException) {
                close(ex)
                return@callbackFlow
            } catch (ex: IllegalStateException) {
                close(IllegalStateException("Turn on Bluetooth to search for your E-Ink display.", ex))
                return@callbackFlow
            }

            awaitClose {
                diagnostics?.record("SCAN", "Stopped BLE scan")
                if (context.checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN) ==
                    PackageManager.PERMISSION_GRANTED
                ) {
                    runCatching { scanner.stopScan(callback) }
                }
            }
        }
}
