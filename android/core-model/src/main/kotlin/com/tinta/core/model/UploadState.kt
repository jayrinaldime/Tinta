package com.tinta.core.model

/**
 * Plain, user-facing upload progress states emitted to UI and foreground notification.
 */
sealed interface UploadState {
    data object Idle : UploadState

    data class Preparing(
        val message: String = "Preparing your artwork...",
    ) : UploadState

    data class Connecting(
        val displayName: String,
    ) : UploadState

    data class Uploading(
        val displayName: String,
        val currentSlide: Int = 1,
        val totalSlides: Int = 1,
        val fraction: Float = 0f,
    ) : UploadState {
        val clampedFraction: Float
            get() = if (fraction.isNaN()) 0f else fraction.coerceIn(0f, 1f)
    }

    data class Refreshing(
        val displayName: String,
        val currentSlide: Int = 1,
        val totalSlides: Int = 1,
        val remainingSeconds: Int? = null,
    ) : UploadState

    data class Completed(
        val summary: String,
        val succeededCount: Int = 1,
        val failedDisplays: List<String> = emptyList(),
    ) : UploadState

    data class Failed(
        val message: String,
    ) : UploadState
}
