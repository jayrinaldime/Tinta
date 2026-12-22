package com.tinta.core.model

import kotlinx.serialization.Serializable

/**
 * Hardware panel specification used to lock project framing and verify upload compatibility.
 */
@Serializable
data class TargetDeviceSpec(
    val model: String = "inkcard-A0-6",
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
}

/**
 * Saved E-Ink display profile remembered locally for offline framing and multi-display uploads.
 */
@Serializable
data class DisplayProfile(
    val id: String,
    val bleAddress: String? = null,
    val nickname: String,
    val spec: TargetDeviceSpec = TargetDeviceSpec(),
    val lastBatteryPercent: Int? = null,
    val lastStoredCount: Int? = null,
)
