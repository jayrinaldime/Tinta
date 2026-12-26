package com.tinta.core.ble.service

import android.Manifest
import android.app.ForegroundServiceStartNotAllowedException
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.IBinder
import com.tinta.core.ble.BleDiagnosticsBuffer
import com.tinta.core.ble.MultiDisplayUploadCoordinator
import com.tinta.core.ble.UploadPayload
import com.tinta.core.ble.transport.AndroidBleTransport
import com.tinta.core.model.DisplayProfile
import com.tinta.core.model.TargetDeviceSpec
import com.tinta.core.model.UploadState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Pending upload request handed to [BleUploadService] before starting the foreground service.
 */
data class BleUploadRequest(
    val displays: List<DisplayProfile>,
    val projectSpec: TargetDeviceSpec,
    val payload: UploadPayload,
    val contentIntent: PendingIntent? = null,
)

/**
 * Foreground service (`foregroundServiceType="connectedDevice"`) keeping BLE E-Ink uploads
 * alive when the user switches apps or locks the phone.
 *
 * Starts only when an upload begins, displays a plain progress notification, and calls
 * [stopSelf] immediately on completion, error, or cancel.
 */
class BleUploadService : Service() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var uploadJob: Job? = null
    private var contentIntent: PendingIntent? = null
    private var lastNotifiedSlide: Int = -1
    private var lastNotifiedPercent: Int = -1

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        activeInstance = this
        ensureNotificationChannel()
    }

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int,
    ): Int {
        when (intent?.action) {
            ACTION_CANCEL -> {
                val active = uploadJob
                if (active != null && active.isActive) {
                    active.cancel()
                } else {
                    stopSelf(startId)
                }
                return START_NOT_STICKY
            }

            ACTION_START -> {
                val request = pendingRequest
                pendingRequest = null
                if (request == null) {
                    // Always satisfy startForegroundService contract before stopping.
                    startMinimalForegroundAndStop(startId)
                    return START_NOT_STICKY
                }
                if (checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) !=
                    PackageManager.PERMISSION_GRANTED
                ) {
                    _uploadState.value =
                        UploadState.Failed("Nearby Devices permission is required to upload to your display.")
                    startMinimalForegroundAndStop(startId)
                    return START_NOT_STICKY
                }
                contentIntent = request.contentIntent
                try {
                    startForeground(
                        NOTIFICATION_ID,
                        buildNotification(
                            text = "Preparing your artwork...",
                            progressPercent = 0,
                            indeterminate = true,
                        ),
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE,
                    )
                } catch (ex: SecurityException) {
                    _uploadState.value =
                        UploadState.Failed(ex.message ?: "Bluetooth permission is required to upload.")
                    stopSelf(startId)
                    return START_NOT_STICKY
                } catch (ex: ForegroundServiceStartNotAllowedException) {
                    _uploadState.value =
                        UploadState.Failed("Please return to Tinta to start the upload.")
                    stopSelf(startId)
                    return START_NOT_STICKY
                }
                runUpload(request)
            }

            else -> {
                startMinimalForegroundAndStop(startId)
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        if (activeInstance === this) {
            activeInstance = null
        }
        uploadJob?.cancel()
        contentIntent = null
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun startMinimalForegroundAndStop(startId: Int) {
        runCatching {
            startForeground(
                NOTIFICATION_ID,
                buildNotification(
                    text = "Finishing up...",
                    progressPercent = 0,
                    indeterminate = true,
                    includeCancel = false,
                ),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE,
            )
            stopForeground(STOP_FOREGROUND_REMOVE)
        }
        stopSelf(startId)
    }

    private fun cancelActiveUpload() {
        val active = uploadJob
        if (active != null && active.isActive) {
            active.cancel()
        } else {
            stopSelf()
        }
    }

    private fun runUpload(request: BleUploadRequest) {
        val previousJob = uploadJob
        previousJob?.cancel()
        lastNotifiedSlide = -1
        lastNotifiedPercent = -1

        val launchedJob =
            serviceScope.launch {
                previousJob?.join()
                val myJob = currentCoroutineContext()[Job]
                val coordinator =
                    MultiDisplayUploadCoordinator(
                        transportFactory = {
                            AndroidBleTransport(
                                context = applicationContext,
                                diagnostics = diagnostics,
                            )
                        },
                        onStateChanged = { nextState ->
                            if (uploadJob === myJob) {
                                _uploadState.value = nextState
                                updateNotificationForState(nextState)
                            }
                        },
                    )
                try {
                    coordinator.upload(
                        displays = request.displays,
                        projectSpec = request.projectSpec,
                        payload = request.payload,
                    )
                } catch (_: CancellationException) {
                    if (uploadJob === myJob) {
                        _uploadState.value = UploadState.Failed("Upload canceled.")
                    }
                } finally {
                    if (uploadJob === myJob) {
                        uploadJob = null
                        stopForeground(STOP_FOREGROUND_REMOVE)
                        stopSelf()
                    }
                }
            }
        uploadJob = launchedJob
    }

    private fun updateNotificationForState(state: UploadState) {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        if (state is UploadState.Uploading) {
            val percent = (state.clampedFraction * 100).toInt()
            if (state.currentSlide == lastNotifiedSlide && percent == lastNotifiedPercent) {
                return
            }
            lastNotifiedSlide = state.currentSlide
            lastNotifiedPercent = percent
        }
        val notification =
            when (state) {
                UploadState.Idle -> return
                is UploadState.Preparing ->
                    buildNotification(
                        text = state.message,
                        progressPercent = 0,
                        indeterminate = true,
                    )

                is UploadState.Connecting ->
                    buildNotification(
                        text = "${state.displayName} · Connecting...",
                        progressPercent = 0,
                        indeterminate = true,
                    )

                is UploadState.Uploading -> {
                    val text =
                        if (state.totalSlides > 1) {
                            "${state.displayName} · Uploading ${state.currentSlide} of ${state.totalSlides}..."
                        } else {
                            "${state.displayName} · Uploading..."
                        }
                    buildNotification(
                        text = text,
                        progressPercent = (state.clampedFraction * 100).toInt(),
                        indeterminate = false,
                    )
                }

                is UploadState.Refreshing -> {
                    val secLabel = state.remainingSeconds?.let { " (${it}s)" } ?: ""
                    val text =
                        if (state.totalSlides > 1) {
                            "${state.displayName} · Refreshing ${state.currentSlide} of ${state.totalSlides}$secLabel..."
                        } else {
                            "${state.displayName} · Refreshing display$secLabel..."
                        }
                    buildNotification(
                        text = text,
                        progressPercent = 0,
                        indeterminate = true,
                        includeCancel = false,
                    )
                }

                is UploadState.Completed -> {
                    val statusNotification =
                        buildNotification(
                            text = state.summary,
                            progressPercent = 100,
                            indeterminate = false,
                            includeCancel = false,
                            autoCancel = true,
                        )
                    manager.notify(STATUS_NOTIFICATION_ID, statusNotification)
                    return
                }

                is UploadState.Failed -> {
                    val statusNotification =
                        buildNotification(
                            text = state.message,
                            progressPercent = 0,
                            indeterminate = false,
                            includeCancel = false,
                            autoCancel = true,
                        )
                    manager.notify(STATUS_NOTIFICATION_ID, statusNotification)
                    return
                }
            }
        manager.notify(NOTIFICATION_ID, notification)
    }

    private fun buildNotification(
        text: String,
        progressPercent: Int,
        indeterminate: Boolean,
        includeCancel: Boolean = true,
        autoCancel: Boolean = false,
    ): Notification {
        val builder =
            Notification
                .Builder(this, CHANNEL_ID)
                .setContentTitle("Tinta")
                .setContentText(text)
                .setSmallIcon(android.R.drawable.stat_sys_upload)
                .setOnlyAlertOnce(true)
                .setOngoing(includeCancel)
                .setAutoCancel(autoCancel)

        if (contentIntent != null) {
            builder.setContentIntent(contentIntent)
        }
        if (indeterminate || progressPercent in 0..99) {
            builder.setProgress(100, progressPercent.coerceIn(0, 100), indeterminate)
        }
        if (includeCancel) {
            val cancelIntent =
                Intent(this, BleUploadService::class.java).apply {
                    action = ACTION_CANCEL
                }
            val cancelPending =
                PendingIntent.getService(
                    this,
                    REQUEST_CANCEL,
                    cancelIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
            builder.addAction(
                Notification.Action
                    .Builder(null, "Cancel", cancelPending)
                    .build(),
            )
        }
        return builder.build()
    }

    private fun ensureNotificationChannel() {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        val existing = manager.getNotificationChannel(CHANNEL_ID)
        if (existing != null) return
        val channel =
            NotificationChannel(
                CHANNEL_ID,
                "Display Uploads",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "Shows progress while sending images to your E-Ink display."
            }
        manager.createNotificationChannel(channel)
    }

    companion object {
        const val ACTION_START: String = "com.tinta.core.ble.action.START_UPLOAD"
        const val ACTION_CANCEL: String = "com.tinta.core.ble.action.CANCEL_UPLOAD"

        private const val CHANNEL_ID: String = "tinta_ble_upload"
        private const val NOTIFICATION_ID: Int = 4001
        private const val REQUEST_CANCEL: Int = 4002
        private const val STATUS_NOTIFICATION_ID: Int = 4003

        val diagnostics: BleDiagnosticsBuffer = BleDiagnosticsBuffer()

        private val _uploadState = MutableStateFlow<UploadState>(UploadState.Idle)
        val uploadState: StateFlow<UploadState> = _uploadState.asStateFlow()

        @Volatile
        private var pendingRequest: BleUploadRequest? = null

        @Volatile
        private var activeInstance: BleUploadService? = null

        fun startUpload(
            context: Context,
            request: BleUploadRequest,
        ) {
            pendingRequest = request
            val intent =
                Intent(context, BleUploadService::class.java).apply {
                    action = ACTION_START
                }
            try {
                context.startForegroundService(intent)
            } catch (ex: RuntimeException) {
                pendingRequest = null
                _uploadState.value =
                    UploadState.Failed(ex.message ?: "Could not start background upload service.")
            }
        }

        fun cancelUpload(context: Context) {
            val running = activeInstance
            if (running != null) {
                running.cancelActiveUpload()
                return
            }
            val intent =
                Intent(context, BleUploadService::class.java).apply {
                    action = ACTION_CANCEL
                }
            runCatching { context.startService(intent) }
        }

        fun resetState() {
            _uploadState.value = UploadState.Idle
        }
    }
}
