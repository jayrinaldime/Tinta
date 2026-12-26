package com.tinta.core.model

import kotlinx.serialization.Serializable

const val DEFAULT_DISPLAY_MODEL: String = "inkcard-A0-6"

/**
 * Hardware panel specification used to lock project framing and verify upload compatibility.
 */
@Serializable
data class TargetDeviceSpec(
    val model: String = DEFAULT_DISPLAY_MODEL,
    val width: Int = 552,
    val height: Int = 768,
    val colorCount: Int = 6,
    val maxSlideshowSlots: Int = 6,
) {
    /**
     * Returns true if [other] has identical panel dimensions and color depth.
     */
    fun isCompatibleWith(other: TargetDeviceSpec): Boolean =
        width == other.width &&
            height == other.height &&
            colorCount == other.colorCount

    /**
     * Logical canvas width for [orientation] (`552` in Portrait, `768` in Landscape).
     */
    fun logicalWidth(orientation: ProjectOrientation): Int = orientation.logicalWidth(width, height)

    /**
     * Logical canvas height for [orientation] (`768` in Portrait, `552` in Landscape).
     */
    fun logicalHeight(orientation: ProjectOrientation): Int = orientation.logicalHeight(width, height)
}

/**
 * Formatted MAC-first display identity labels shared across setup, pill, Displays sheet,
 * Review & Upload, and foreground upload notifications.
 */
data class DisplayIdentity(
    val primaryTitle: String,
    val secondarySubtitle: String,
    val pillTitle: String,
    val hasCustomLabel: Boolean,
)

/**
 * Extracts the last 3 octets from a MAC address (e.g., `AA:BB:CC:DD:45:28` -> `DD:45:28`).
 * Falls back to the trimmed address if it does not contain at least 3 colon/dash-separated parts.
 */
fun lastThreeMacOctets(bleAddress: String): String {
    val trimmed = bleAddress.trim()
    val parts = trimmed.split(':', '-').filter { it.isNotEmpty() }
    return if (parts.size >= 3) {
        parts.takeLast(3).joinToString(":") { it.uppercase() }
    } else {
        trimmed.uppercase()
    }
}

/**
 * Formats MAC-first display identity labels from a BLE address, model name, and optional custom
 * local label. When [customLabel] is blank or matches the raw [modelName] or [bleAddress],
 * defaults to the full MAC address as [DisplayIdentity.primaryTitle], an empty
 * [DisplayIdentity.secondarySubtitle], and the last 3 MAC octets as [DisplayIdentity.pillTitle].
 */
fun formatDiscoveredDeviceIdentity(
    bleAddress: String,
    modelName: String = DEFAULT_DISPLAY_MODEL,
    customLabel: String? = null,
): DisplayIdentity {
    val normalizedAddress = bleAddress.trim().uppercase()
    val resolvedModel = modelName.trim().ifEmpty { DEFAULT_DISPLAY_MODEL }
    val trimmedLabel = customLabel?.trim().orEmpty()
    val isCustom =
        trimmedLabel.isNotEmpty() &&
            !trimmedLabel.equals(resolvedModel, ignoreCase = true) &&
            !trimmedLabel.equals(normalizedAddress, ignoreCase = true)

    return if (isCustom) {
        DisplayIdentity(
            primaryTitle = trimmedLabel,
            secondarySubtitle = normalizedAddress,
            pillTitle = trimmedLabel,
            hasCustomLabel = true,
        )
    } else {
        DisplayIdentity(
            primaryTitle = normalizedAddress,
            secondarySubtitle = "",
            pillTitle = lastThreeMacOctets(normalizedAddress),
            hasCustomLabel = false,
        )
    }
}

/**
 * Saved E-Ink display profile remembered locally for offline framing and multi-display uploads.
 */
@Serializable
data class DisplayProfile(
    val id: String = newEntityId(),
    val bleAddress: String? = null,
    val nickname: String,
    val spec: TargetDeviceSpec = TargetDeviceSpec(),
    val lastBatteryPercent: Int? = null,
    val lastStoredCount: Int? = null,
    val portraitUploadOrientation: ProjectOrientation = ProjectOrientation.PORTRAIT,
    val landscapeUploadOrientation: ProjectOrientation = ProjectOrientation.LANDSCAPE_CW,
) {
    /**
     * Returns the remembered physical upload mounting orientation for this display matching
     * whether [projectOrientation] is portrait or landscape.
     */
    fun preferredUploadOrientation(projectOrientation: ProjectOrientation): ProjectOrientation =
        if (projectOrientation.isLandscape) {
            if (landscapeUploadOrientation.isLandscape) landscapeUploadOrientation else ProjectOrientation.LANDSCAPE_CW
        } else {
            if (portraitUploadOrientation.isPortrait) portraitUploadOrientation else ProjectOrientation.PORTRAIT
        }

    /**
     * Resolves MAC-first display labels consistently across the app.
     */
    fun displayIdentity(): DisplayIdentity {
        val address = bleAddress?.trim().orEmpty()
        if (address.isEmpty()) {
            val label = nickname.trim().ifEmpty { "Offline Display" }
            return DisplayIdentity(
                primaryTitle = label,
                secondarySubtitle = "Offline profile · ${spec.width} × ${spec.height}",
                pillTitle = label,
                hasCustomLabel = false,
            )
        }
        return formatDiscoveredDeviceIdentity(
            bleAddress = address,
            modelName = spec.model,
            customLabel = nickname,
        )
    }
}
