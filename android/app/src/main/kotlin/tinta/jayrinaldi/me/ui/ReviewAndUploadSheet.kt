package tinta.jayrinaldi.me.ui

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tinta.core.model.DisplayProfile
import com.tinta.core.model.TargetDeviceSpec
import com.tinta.core.model.UploadState
import com.tinta.feature.slideshow.SwitchIntervalPresets

/**
 * Shared **Review & Upload** bottom sheet used by both Studio and Slideshow.
 *
 * Displays:
 * - Framed E-Ink preview thumbnail.
 * - Plain-language summary (*"First 6 of 9 photos"* when > 6).
 * - **Target Displays** multi-select checkboxes filtering by [TargetDeviceSpec] compatibility.
 * - Live upload progress bound to `BleUploadService`.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReviewAndUploadSheet(
    title: String,
    summaryLabel: String,
    previewBitmap: Bitmap?,
    projectSpec: TargetDeviceSpec,
    switchIntervalSec: Int?,
    savedDisplays: List<DisplayProfile>,
    uploadState: UploadState,
    onDismiss: () -> Unit,
    onStartUpload: (selectedDisplays: List<DisplayProfile>) -> Unit,
    onCancelUpload: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val compatibleDisplays =
        remember(savedDisplays, projectSpec) {
            savedDisplays.filter {
                it.spec.isCompatibleWith(projectSpec) && !it.bleAddress.isNullOrBlank()
            }
        }
    val orderedDisplays =
        remember(savedDisplays, projectSpec) {
            savedDisplays.sortedByDescending {
                it.spec.isCompatibleWith(projectSpec) && !it.bleAddress.isNullOrBlank()
            }
        }
    val nicknameCounts =
        remember(savedDisplays) {
            savedDisplays.groupingBy { it.nickname }.eachCount()
        }
    val selectedIds =
        remember {
            mutableStateListOf<String>().apply {
                compatibleDisplays.firstOrNull()?.let { add(it.id) }
            }
        }

    // Preserve user selections across savedDisplays refreshes; only prune removed displays.
    LaunchedEffect(savedDisplays) {
        val validIds = compatibleDisplays.map { it.id }.toSet()
        selectedIds.removeAll { it !in validIds }
        if (selectedIds.isEmpty()) {
            compatibleDisplays.firstOrNull()?.let { selectedIds.add(it.id) }
        }
    }

    val isRefreshing = uploadState is UploadState.Refreshing
    val isCancellable =
        uploadState is UploadState.Preparing ||
            uploadState is UploadState.Connecting ||
            uploadState is UploadState.Uploading
    val isBusy = isCancellable || isRefreshing

    ModalBottomSheet(
        onDismissRequest = {
            if (!isBusy) onDismiss()
        },
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 8.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(modifier = Modifier.height(12.dp))

            // Framed preview + plain summary
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = Color(0xFFE8E6DF),
                    border = BorderStroke(1.dp, Color(0xFFD0CEC6)),
                    modifier =
                        Modifier
                            .width(72.dp)
                            .aspectRatio(552f / 768f),
                ) {
                    Box(
                        modifier =
                            Modifier
                                .padding(6.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(Color(0xFFBEC4C6)),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (previewBitmap != null) {
                            Image(
                                bitmap = previewBitmap.asImageBitmap(),
                                contentDescription = "Upload preview",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.width(14.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = summaryLabel,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "${projectSpec.width} × ${projectSpec.height} · ${projectSpec.colorCount}-Color display",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (switchIntervalSec != null) {
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = "Switches every ${SwitchIntervalPresets.formatDurationShort(switchIntervalSec)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column {
                    Text(
                        text = "Target Displays",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    if (compatibleDisplays.size > 1) {
                        Text(
                            text = "${selectedIds.size} of ${compatibleDisplays.size} selected",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (compatibleDisplays.size > 1 && !isBusy) {
                    val allSelected = selectedIds.size == compatibleDisplays.size
                    TextButton(
                        onClick = {
                            if (allSelected) {
                                selectedIds.clear()
                            } else {
                                compatibleDisplays.forEach { display ->
                                    if (display.id !in selectedIds) {
                                        selectedIds.add(display.id)
                                    }
                                }
                            }
                        },
                    ) {
                        Text(if (allSelected) "Clear all" else "Select all")
                    }
                }
            }
            Spacer(modifier = Modifier.height(6.dp))

            if (orderedDisplays.isEmpty()) {
                Text(
                    text = "No displays saved yet. Connect a display from the top-right pill first.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    orderedDisplays.forEach { display ->
                        val isCompatible = display.spec.isCompatibleWith(projectSpec)
                        val hasAddress = !display.bleAddress.isNullOrBlank()
                        val selectable = isCompatible && hasAddress && !isBusy
                        val checked = display.id in selectedIds
                        val hasDuplicateName = (nicknameCounts[display.nickname] ?: 0) > 1
                        val shortAddr = display.bleAddress?.takeLast(5)
                        val displayTitle =
                            if (hasDuplicateName && shortAddr != null) {
                                "${display.nickname} · $shortAddr"
                            } else {
                                display.nickname
                            }
                        val subtitle =
                            when {
                                !hasAddress -> "Offline profile · pair to upload"
                                !isCompatible ->
                                    "Different screen size (${display.spec.width} × ${display.spec.height})"
                                display.lastBatteryPercent != null -> "Battery ${display.lastBatteryPercent}%"
                                else -> "Ready to upload"
                            }

                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            border =
                                BorderStroke(
                                    1.dp,
                                    if (checked) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.outline
                                    },
                                ),
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .clickable(enabled = selectable) {
                                        if (checked) {
                                            selectedIds.remove(display.id)
                                        } else {
                                            selectedIds.add(display.id)
                                        }
                                    },
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Checkbox(
                                    checked = checked,
                                    onCheckedChange = { wantChecked ->
                                        if (!selectable) return@Checkbox
                                        if (wantChecked && display.id !in selectedIds) {
                                            selectedIds.add(display.id)
                                        } else if (!wantChecked) {
                                            selectedIds.remove(display.id)
                                        }
                                    },
                                    enabled = selectable,
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = displayTitle,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium,
                                        color =
                                            if (selectable || checked) {
                                                MaterialTheme.colorScheme.onSurface
                                            } else {
                                                MaterialTheme.colorScheme.onSurfaceVariant
                                            },
                                    )
                                    Text(
                                        text = subtitle,
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Live upload status bound to BleUploadService
            if (uploadState != UploadState.Idle) {
                Spacer(modifier = Modifier.height(16.dp))
                UploadProgressCard(uploadState = uploadState)
            }

            Spacer(modifier = Modifier.height(18.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (isRefreshing) {
                    val label =
                        uploadState.remainingSeconds?.let { "Refreshing display (${it}s)..." }
                            ?: "Refreshing display..."
                    OutlinedButton(
                        onClick = {},
                        enabled = false,
                        shape = RoundedCornerShape(14.dp),
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .height(48.dp),
                    ) {
                        Text(label, fontWeight = FontWeight.SemiBold)
                    }
                } else if (isCancellable) {
                    OutlinedButton(
                        onClick = onCancelUpload,
                        shape = RoundedCornerShape(14.dp),
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .height(48.dp),
                    ) {
                        Text("Cancel Upload", fontWeight = FontWeight.SemiBold)
                    }
                } else {
                    OutlinedButton(
                        onClick = onDismiss,
                        shape = RoundedCornerShape(14.dp),
                        modifier =
                            Modifier
                                .weight(1f)
                                .height(48.dp),
                    ) {
                        Text("Close")
                    }
                    val chosenDisplays = savedDisplays.filter { it.id in selectedIds }
                    Button(
                        onClick = { onStartUpload(chosenDisplays) },
                        enabled = chosenDisplays.isNotEmpty(),
                        shape = RoundedCornerShape(14.dp),
                        colors =
                            ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary,
                            ),
                        modifier =
                            Modifier
                                .weight(1.3f)
                                .height(48.dp),
                    ) {
                        val buttonText =
                            if (chosenDisplays.size > 1) {
                                "Upload to ${chosenDisplays.size}"
                            } else {
                                "Upload"
                            }
                        Text(buttonText, fontWeight = FontWeight.Bold)
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}

@Composable
private fun UploadProgressCard(uploadState: UploadState) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            val statusText =
                when (uploadState) {
                    UploadState.Idle -> ""
                    is UploadState.Preparing -> uploadState.message
                    is UploadState.Connecting -> "Connecting to ${uploadState.displayName}..."
                    is UploadState.Uploading ->
                        if (uploadState.totalSlides > 1) {
                            "${uploadState.displayName} · Uploading ${uploadState.currentSlide} of ${uploadState.totalSlides}..."
                        } else {
                            "${uploadState.displayName} · Uploading..."
                        }
                    is UploadState.Refreshing -> {
                        val secLabel = uploadState.remainingSeconds?.let { " (${it}s)" } ?: ""
                        if (uploadState.totalSlides > 1) {
                            "${uploadState.displayName} · " +
                                "Refreshing ${uploadState.currentSlide} of ${uploadState.totalSlides}$secLabel..."
                        } else {
                            "${uploadState.displayName} · Refreshing display$secLabel..."
                        }
                    }
                    is UploadState.Completed -> uploadState.summary
                    is UploadState.Failed -> uploadState.message
                }
            Text(
                text = statusText,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color =
                    when (uploadState) {
                        is UploadState.Failed -> MaterialTheme.colorScheme.error
                        is UploadState.Completed -> MaterialTheme.colorScheme.primary
                        else -> MaterialTheme.colorScheme.onSurface
                    },
            )
            when (uploadState) {
                is UploadState.Preparing,
                is UploadState.Connecting,
                is UploadState.Refreshing,
                -> {
                    Spacer(modifier = Modifier.height(8.dp))
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
                is UploadState.Uploading -> {
                    Spacer(modifier = Modifier.height(8.dp))
                    LinearProgressIndicator(
                        progress = { uploadState.clampedFraction },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                else -> Unit
            }
        }
    }
}
