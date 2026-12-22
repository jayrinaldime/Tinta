package com.tinta.core.ble

import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * Scriptable in-memory [BleTransport] for fast, deterministic JVM unit tests.
 */
class FakeBleTransport(
    private val negotiatedMtu: Int = BleConstants.REQUESTED_MTU,
    private val onConnect: ((String) -> Unit)? = null,
    private val onDisconnect: (() -> Unit)? = null,
    private val responder: (frame: ByteArray, index: Int) -> List<ByteArray> = { _, _ -> emptyList() },
) : BleTransport {
    private val _notifications =
        MutableSharedFlow<ByteArray>(
            replay = 0,
            extraBufferCapacity = 128,
            onBufferOverflow = BufferOverflow.SUSPEND,
        )

    override val notifications: Flow<ByteArray> = _notifications.asSharedFlow()

    val connectedAddresses = mutableListOf<String>()
    val writtenFrames = mutableListOf<ByteArray>()
    var disconnectCount: Int = 0
        private set

    override suspend fun connect(address: String): Int {
        connectedAddresses.add(address)
        onConnect?.invoke(address)
        return negotiatedMtu
    }

    override suspend fun writeWithResponse(payload: ByteArray) {
        val copy = payload.copyOf()
        val index = writtenFrames.size
        writtenFrames.add(copy)
        responder(copy, index).forEach { response ->
            _notifications.emit(response.copyOf())
        }
    }

    override suspend fun disconnect() {
        disconnectCount++
        onDisconnect?.invoke()
    }

    companion object {
        fun capabilityResponse(
            width: Int = 552,
            height: Int = 768,
            colorType: Int = 4,
            packetContentBytes: Int = 414,
            batteryPercent: Int = 85,
            isBusy: Boolean = false,
            isFastSendMode: Boolean = false,
            storedImages: Int = 0,
            maxImages: Int = 6,
        ): ByteArray {
            val battByte = (batteryPercent and 0x7F) or (if (isBusy) 0x80 else 0x00)
            return byteArrayOf(
                0xAC.toByte(),
                0x20,
                0xCA.toByte(),
                0x10,
                0x00,
                colorType.toByte(),
                ((width ushr 8) and 0xFF).toByte(),
                (width and 0xFF).toByte(),
                ((height ushr 8) and 0xFF).toByte(),
                (height and 0xFF).toByte(),
                ((packetContentBytes ushr 8) and 0xFF).toByte(),
                (packetContentBytes and 0xFF).toByte(),
                battByte.toByte(),
                if (isFastSendMode) 0x01 else 0x00,
                ((storedImages ushr 8) and 0xFF).toByte(),
                (storedImages and 0xFF).toByte(),
                ((maxImages ushr 8) and 0xFF).toByte(),
                (maxImages and 0xFF).toByte(),
                0x00,
                0x00,
            )
        }

        fun readyResponse(busy: Boolean): ByteArray =
            byteArrayOf(0xAC.toByte(), 0x2F, 0xCA.toByte(), if (busy) 0x01 else 0x00)

        fun clearAck(status: Int = 0): ByteArray = byteArrayOf(0xAC.toByte(), 0x21, 0xCA.toByte(), status.toByte())

        fun intervalAck(status: Int = 0): ByteArray = byteArrayOf(0xAC.toByte(), 0x22, 0xCA.toByte(), status.toByte())

        fun projectionResult(
            status: Int = 0,
            extra: Int = 0x19,
        ): ByteArray = byteArrayOf(0x91.toByte(), 0x02, status.toByte(), extra.toByte())
    }
}
