package tinta.jayrinaldi.me.permissions

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager

/**
 * Least-privilege runtime permission helper for Android BLE scanning, connection,
 * and optional upload progress notifications. Never requests storage or internet permissions.
 */
object BlePermissionCoordinator {
    /**
     * Required Bluetooth permissions (app targets `minSdk = 37`).
     */
    fun requiredBlePermissions(): Array<String> =
        arrayOf(
            Manifest.permission.BLUETOOTH_SCAN,
            Manifest.permission.BLUETOOTH_CONNECT,
        )

    /**
     * Optional notification permission for background upload progress updates.
     */
    fun optionalNotificationPermissions(): Array<String> = arrayOf(Manifest.permission.POST_NOTIFICATIONS)

    /**
     * All runtime permissions requested during onboarding or before connecting.
     */
    fun allRequestedPermissions(): Array<String> = requiredBlePermissions() + optionalNotificationPermissions()

    /**
     * Returns `true` when all required Bluetooth permissions are already granted.
     */
    fun hasBlePermissions(context: Context): Boolean =
        requiredBlePermissions().all { permission ->
            context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
        }
}
