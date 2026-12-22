package com.tinta.core.ble.transport

import android.Manifest
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattConnectionSettings
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.content.Context
import android.content.pm.PackageManager
import com.tinta.core.ble.BleConstants
import com.tinta.core.ble.BleDiagnosticsBuffer
import com.tinta.core.ble.BleProtocolException
import com.tinta.core.ble.BleTransport
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Android `BluetoothGatt` implementation of [BleTransport] for Nordic UART Service (NUS).
 *
 * - Requests `MTU = 517` and validates negotiated `MTU >= 421`
 * - Discovers NUS write (`6e400002`) and notify (`6e400003`) characteristics
 * - Enables CCCD (`00002902`) notifications
 * - Serializes `WRITE_TYPE_DEFAULT` (Write With Response) calls via [writeMutex] + [CompletableDeferred]
 */
class AndroidBleTransport(
    private val context: Context,
    private val diagnostics: BleDiagnosticsBuffer? = null,
    private val connectTimeoutMs: Long = DEFAULT_CONNECT_TIMEOUT_MS,
    private val writeTimeoutMs: Long = DEFAULT_WRITE_TIMEOUT_MS,
) : BleTransport {
    private val writeMutex = Mutex()
    private val _notifications =
        MutableSharedFlow<ByteArray>(
            replay = 0,
            extraBufferCapacity = 64,
            onBufferOverflow = BufferOverflow.DROP_OLDEST,
        )

    override val notifications: Flow<ByteArray> = _notifications.asSharedFlow()

    @Volatile
    private var gatt: BluetoothGatt? = null

    @Volatile
    private var writeCharacteristic: BluetoothGattCharacteristic? = null

    @Volatile
    private var connectDeferred: CompletableDeferred<Unit>? = null

    @Volatile
    private var mtuDeferred: CompletableDeferred<Int>? = null

    @Volatile
    private var servicesDeferred: CompletableDeferred<Boolean>? = null

    @Volatile
    private var cccdDeferred: CompletableDeferred<Boolean>? = null

    @Volatile
    private var writeDeferred: CompletableDeferred<Int>? = null

    private val gattCallback =
        object : BluetoothGattCallback() {
            override fun onConnectionStateChange(
                gatt: BluetoothGatt,
                status: Int,
                newState: Int,
            ) {
                diagnostics?.record("GATT", "state=$newState status=$status")
                if (newState == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS) {
                    connectDeferred?.complete(Unit)
                } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                    val err = BleProtocolException("Disconnected from the display.")
                    connectDeferred?.completeExceptionally(err)
                    mtuDeferred?.completeExceptionally(err)
                    servicesDeferred?.completeExceptionally(err)
                    cccdDeferred?.completeExceptionally(err)
                    writeDeferred?.completeExceptionally(err)
                }
            }

            override fun onMtuChanged(
                gatt: BluetoothGatt,
                mtu: Int,
                status: Int,
            ) {
                diagnostics?.record("GATT", "MTU=$mtu status=$status")
                if (status == BluetoothGatt.GATT_SUCCESS) {
                    mtuDeferred?.complete(mtu)
                } else {
                    mtuDeferred?.completeExceptionally(
                        BleProtocolException("Could not negotiate Bluetooth transfer size."),
                    )
                }
            }

            override fun onServicesDiscovered(
                gatt: BluetoothGatt,
                status: Int,
            ) {
                diagnostics?.record("GATT", "servicesDiscovered status=$status")
                servicesDeferred?.complete(status == BluetoothGatt.GATT_SUCCESS)
            }

            override fun onDescriptorWrite(
                gatt: BluetoothGatt,
                descriptor: BluetoothGattDescriptor,
                status: Int,
            ) {
                if (descriptor.uuid == BleConstants.CCCD_UUID) {
                    diagnostics?.record("GATT", "CCCD write status=$status")
                    cccdDeferred?.complete(status == BluetoothGatt.GATT_SUCCESS)
                }
            }

            override fun onCharacteristicWrite(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                status: Int,
            ) {
                writeDeferred?.complete(status)
            }

            override fun onCharacteristicChanged(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                value: ByteArray,
            ) {
                if (characteristic.uuid == BleConstants.NUS_NOTIFY_CHAR_UUID) {
                    val copy = value.copyOf()
                    _notifications.tryEmit(copy)
                }
            }
        }

    override suspend fun connect(address: String): Int {
        if (context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            throw SecurityException("Nearby Devices permission is required to connect to your display.")
        }

        val adapter =
            context.getSystemService(BluetoothManager::class.java)?.adapter
                ?: throw BleProtocolException("Bluetooth is unavailable on this device.")
        if (!adapter.isEnabled) {
            throw BleProtocolException("Turn on Bluetooth before connecting to your display.")
        }

        val device =
            try {
                adapter.getRemoteDevice(address)
            } catch (ex: IllegalArgumentException) {
                throw BleProtocolException("The saved display address is invalid.", ex)
            }

        val connected = CompletableDeferred<Unit>()
        connectDeferred = connected
        diagnostics?.record("GATT", "Connecting to $address")

        val connectionSettings =
            BluetoothGattConnectionSettings
                .Builder()
                .setAutoConnectEnabled(false)
                .setTransport(BluetoothDevice.TRANSPORT_LE)
                .setAutomaticMtuEnabled(false)
                .build()
        val activeGatt =
            device.connectGatt(connectionSettings, context.mainExecutor, gattCallback)
                ?: throw BleProtocolException("Could not start Bluetooth connection.")
        gatt = activeGatt

        try {
            withTimeoutOrNull(connectTimeoutMs) { connected.await() }
                ?: throw BleProtocolException("Timed out connecting to the display.")

            val mtuResult = CompletableDeferred<Int>()
            mtuDeferred = mtuResult
            if (!activeGatt.requestMtu(BleConstants.REQUESTED_MTU)) {
                throw BleProtocolException("Could not request Bluetooth transfer size.")
            }
            val negotiatedMtu =
                withTimeoutOrNull(connectTimeoutMs) { mtuResult.await() }
                    ?: throw BleProtocolException("Timed out negotiating Bluetooth transfer size.")
            if (negotiatedMtu < BleConstants.MIN_REQUIRED_MTU) {
                throw BleProtocolException(
                    "Display connection does not support required transfer size (got $negotiatedMtu).",
                )
            }

            val servicesResult = CompletableDeferred<Boolean>()
            servicesDeferred = servicesResult
            if (!activeGatt.discoverServices()) {
                throw BleProtocolException("Could not discover display services.")
            }
            val discovered = withTimeoutOrNull(connectTimeoutMs) { servicesResult.await() } ?: false
            if (!discovered) {
                throw BleProtocolException("Could not discover display services.")
            }

            val nusService =
                activeGatt.getService(BleConstants.NUS_SERVICE_UUID)
                    ?: throw BleProtocolException("This device is not a compatible E-Ink display.")
            val txWrite =
                nusService.getCharacteristic(BleConstants.NUS_WRITE_CHAR_UUID)
                    ?: throw BleProtocolException("Display write channel was not found.")
            val rxNotify =
                nusService.getCharacteristic(BleConstants.NUS_NOTIFY_CHAR_UUID)
                    ?: throw BleProtocolException("Display status channel was not found.")

            writeCharacteristic = txWrite

            if (!activeGatt.setCharacteristicNotification(rxNotify, true)) {
                throw BleProtocolException("Could not subscribe to display updates.")
            }
            val cccd =
                rxNotify.getDescriptor(BleConstants.CCCD_UUID)
                    ?: throw BleProtocolException("Display notification descriptor was not found.")
            val cccdResult = CompletableDeferred<Boolean>()
            cccdDeferred = cccdResult
            val descriptorStatus =
                activeGatt.writeDescriptor(cccd, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)
            if (descriptorStatus != BluetoothStatusCodes.SUCCESS) {
                throw BleProtocolException("Could not enable display updates.")
            }
            val cccdOk = withTimeoutOrNull(connectTimeoutMs) { cccdResult.await() } ?: false
            if (!cccdOk) {
                throw BleProtocolException("Could not enable display updates.")
            }

            diagnostics?.record("GATT", "Ready (MTU=$negotiatedMtu)")
            return negotiatedMtu
        } catch (ex: Exception) {
            disconnect()
            throw ex
        }
    }

    override suspend fun writeWithResponse(payload: ByteArray) {
        if (context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            throw SecurityException("Nearby Devices permission is required to connect to your display.")
        }
        writeMutex.withLock {
            val activeGatt =
                gatt ?: throw BleProtocolException("Not connected to a display.")
            val char =
                writeCharacteristic ?: throw BleProtocolException("Display write channel is unavailable.")

            val pending = CompletableDeferred<Int>()
            writeDeferred = pending

            val startStatus =
                activeGatt.writeCharacteristic(
                    char,
                    payload,
                    BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT,
                )
            if (startStatus != BluetoothStatusCodes.SUCCESS) {
                writeDeferred = null
                throw BleProtocolException("Could not send data to the display.")
            }

            val callbackStatus =
                withTimeoutOrNull(writeTimeoutMs) { pending.await() }
                    ?: run {
                        writeDeferred = null
                        throw BleProtocolException("Timed out waiting for the display to acknowledge data.")
                    }
            writeDeferred = null
            if (callbackStatus != BluetoothGatt.GATT_SUCCESS) {
                throw BleProtocolException("The display rejected a data packet.")
            }
        }
    }

    override suspend fun disconnect() {
        val activeGatt = gatt
        gatt = null
        writeCharacteristic = null
        if (activeGatt != null &&
            context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) ==
            PackageManager.PERMISSION_GRANTED
        ) {
            diagnostics?.record("GATT", "Disconnecting")
            runCatching { activeGatt.disconnect() }
            runCatching { activeGatt.close() }
        }
    }

    companion object {
        const val DEFAULT_CONNECT_TIMEOUT_MS: Long = 15_000L
        const val DEFAULT_WRITE_TIMEOUT_MS: Long = 8_000L
    }
}
