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
import com.tinta.core.ble.BleErrorReason
import com.tinta.core.ble.BleProtocolException
import com.tinta.core.ble.BleTransport
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicReference

/**
 * Android `BluetoothGatt` implementation of [BleTransport] for Nordic UART Service (NUS).
 *
 * - Runs GATT callbacks on a dedicated background executor (never blocking the UI thread)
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

    private val gattRef = AtomicReference<BluetoothGatt?>(null)

    @Volatile
    private var isDisconnected: Boolean = false

    @Volatile
    private var writeCharacteristic: BluetoothGattCharacteristic? = null

    @Volatile
    private var connectDeferred: CompletableDeferred<Unit>? = null

    @Volatile
    private var disconnectDeferred: CompletableDeferred<Unit>? = null

    @Volatile
    private var mtuDeferred: CompletableDeferred<Int>? = null

    @Volatile
    private var servicesDeferred: CompletableDeferred<Boolean>? = null

    @Volatile
    private var cccdDeferred: CompletableDeferred<Boolean>? = null

    @Volatile
    private var writeDeferred: CompletableDeferred<Int>? = null

    private fun failAllPending(error: Throwable) {
        connectDeferred?.completeExceptionally(error)
        mtuDeferred?.completeExceptionally(error)
        servicesDeferred?.completeExceptionally(error)
        cccdDeferred?.completeExceptionally(error)
        writeDeferred?.completeExceptionally(error)
    }

    private val gattCallback =
        object : BluetoothGattCallback() {
            override fun onConnectionStateChange(
                gatt: BluetoothGatt,
                status: Int,
                newState: Int,
            ) {
                diagnostics?.record("GATT", "state=$newState status=$status")
                when {
                    newState == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS -> {
                        isDisconnected = false
                        connectDeferred?.complete(Unit)
                    }

                    newState == BluetoothProfile.STATE_CONNECTED -> {
                        isDisconnected = true
                        connectDeferred?.completeExceptionally(
                            BleProtocolException(
                                message = "Could not connect to the display (status $status).",
                                reason = BleErrorReason.TRANSPORT_ERROR,
                            ),
                        )
                    }

                    newState == BluetoothProfile.STATE_DISCONNECTED -> {
                        isDisconnected = true
                        disconnectDeferred?.complete(Unit)
                        failAllPending(
                            BleProtocolException(
                                message = "Disconnected from the display.",
                                reason = BleErrorReason.DISCONNECTED,
                            ),
                        )
                    }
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
                        BleProtocolException(
                            message = "Could not negotiate Bluetooth transfer size.",
                            reason = BleErrorReason.TRANSPORT_ERROR,
                        ),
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

        isDisconnected = false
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
            device.connectGatt(connectionSettings, gattCallbackExecutor, gattCallback)
                ?: run {
                    connectDeferred = null
                    throw BleProtocolException("Could not start Bluetooth connection.")
                }
        gattRef.set(activeGatt)

        try {
            try {
                withTimeoutOrNull(connectTimeoutMs) { connected.await() }
                    ?: throw BleProtocolException(
                        message = "Timed out connecting to the display.",
                        reason = BleErrorReason.TIMEOUT,
                    )
            } finally {
                connectDeferred = null
            }

            val negotiatedMtu =
                try {
                    val mtuResult = CompletableDeferred<Int>()
                    mtuDeferred = mtuResult
                    if (!activeGatt.requestMtu(BleConstants.REQUESTED_MTU)) {
                        throw BleProtocolException(
                            message = "Could not request Bluetooth transfer size.",
                            reason = BleErrorReason.TRANSPORT_ERROR,
                        )
                    }
                    withTimeoutOrNull(connectTimeoutMs) { mtuResult.await() }
                        ?: throw BleProtocolException(
                            message = "Timed out negotiating Bluetooth transfer size.",
                            reason = BleErrorReason.TIMEOUT,
                        )
                } finally {
                    mtuDeferred = null
                }
            if (negotiatedMtu < BleConstants.MIN_REQUIRED_MTU) {
                throw BleProtocolException(
                    "Display connection does not support required transfer size (got $negotiatedMtu).",
                )
            }

            val discovered =
                try {
                    val servicesResult = CompletableDeferred<Boolean>()
                    servicesDeferred = servicesResult
                    if (!activeGatt.discoverServices()) {
                        throw BleProtocolException(
                            message = "Could not discover display services.",
                            reason = BleErrorReason.TRANSPORT_ERROR,
                        )
                    }
                    withTimeoutOrNull(connectTimeoutMs) { servicesResult.await() } ?: false
                } finally {
                    servicesDeferred = null
                }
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
            val cccdOk =
                try {
                    val cccdResult = CompletableDeferred<Boolean>()
                    cccdDeferred = cccdResult
                    val descriptorStatus =
                        activeGatt.writeDescriptor(cccd, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)
                    if (descriptorStatus != BluetoothStatusCodes.SUCCESS) {
                        throw BleProtocolException("Could not enable display updates.")
                    }
                    withTimeoutOrNull(connectTimeoutMs) { cccdResult.await() } ?: false
                } finally {
                    cccdDeferred = null
                }
            if (!cccdOk) {
                throw BleProtocolException("Could not enable display updates.")
            }

            diagnostics?.record("GATT", "Ready (MTU=$negotiatedMtu)")
            return negotiatedMtu
        } catch (ex: Exception) {
            withContext(NonCancellable) {
                disconnect()
            }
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
            if (isDisconnected) {
                throw BleProtocolException(
                    message = "Disconnected from the display.",
                    reason = BleErrorReason.DISCONNECTED,
                )
            }
            val activeGatt =
                gattRef.get() ?: throw BleProtocolException(
                    message = "Not connected to a display.",
                    reason = BleErrorReason.DISCONNECTED,
                )
            val char =
                writeCharacteristic ?: throw BleProtocolException(
                    message = "Display write channel is unavailable.",
                    reason = BleErrorReason.TRANSPORT_ERROR,
                )

            val pending = CompletableDeferred<Int>()
            writeDeferred = pending
            val callbackStatus =
                try {
                    val startStatus =
                        activeGatt.writeCharacteristic(
                            char,
                            payload,
                            BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT,
                        )
                    if (startStatus != BluetoothStatusCodes.SUCCESS) {
                        throw BleProtocolException(
                            message = "Could not send data to the display.",
                            reason = BleErrorReason.TRANSPORT_ERROR,
                        )
                    }

                    withTimeoutOrNull(writeTimeoutMs) { pending.await() }
                        ?: throw BleProtocolException(
                            message = "Timed out waiting for the display to acknowledge data.",
                            reason = BleErrorReason.TIMEOUT,
                        )
                } finally {
                    writeDeferred = null
                }
            if (callbackStatus != BluetoothGatt.GATT_SUCCESS) {
                throw BleProtocolException(
                    message = "The display rejected a data packet.",
                    reason = BleErrorReason.TRANSPORT_ERROR,
                )
            }
        }
    }

    override suspend fun disconnect() {
        val activeGatt = gattRef.getAndSet(null)
        writeCharacteristic = null
        val wasDisconnected = isDisconnected
        isDisconnected = true
        failAllPending(
            BleProtocolException(
                message = "Disconnected from the display.",
                reason = BleErrorReason.DISCONNECTED,
            ),
        )
        if (activeGatt != null) {
            diagnostics?.record("GATT", "Disconnecting")
            if (!wasDisconnected &&
                context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) ==
                PackageManager.PERMISSION_GRANTED
            ) {
                val ack = CompletableDeferred<Unit>()
                disconnectDeferred = ack
                try {
                    runCatching { activeGatt.disconnect() }
                    withTimeoutOrNull(DISCONNECT_GRACE_MS) { ack.await() }
                } finally {
                    disconnectDeferred = null
                }
            }
            // Always release the local GATT client slot even if permission was revoked.
            runCatching { activeGatt.close() }
        }
    }

    companion object {
        const val DEFAULT_CONNECT_TIMEOUT_MS: Long = 15_000L
        const val DEFAULT_WRITE_TIMEOUT_MS: Long = 8_000L
        private const val DISCONNECT_GRACE_MS: Long = 350L

        private val gattCallbackExecutor: Executor =
            Executors.newSingleThreadExecutor { runnable ->
                Thread(runnable, "tinta-ble-gatt").apply { isDaemon = true }
            }
    }
}
