package tinta.jayrinaldi.me.ui

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tinta.core.model.DisplayProfile
import com.tinta.core.model.ProjectOrientation
import com.tinta.core.model.TargetDeviceSpec
import com.tinta.core.model.UploadState
import com.tinta.feature.slideshow.SwitchIntervalPresets
import kotlinx.coroutines.delay
import tinta.jayrinaldi.me.ui.theme.TintaColors

/**
 * Resolves whether [activeDisplay] is ready to accept an upload for [projectSpec], returning a
 * user-facing disabled reason when it cannot be uploaded to.
 */
fun resolveActiveTargetIssue(
    activeDisplay: DisplayProfile?,
    projectSpec: TargetDeviceSpec,
): String? =
    when {
        activeDisplay == null -> "No display selected. Choose one from the top-right pill first."
        activeDisplay.bleAddress.isNullOrBlank() ->
            "This is an offline profile. Connect a physical display from the top-right pill to upload."
        !activeDisplay.spec.isCompatibleWith(projectSpec) ->
            "Incompatible display (${activeDisplay.spec.width} × ${activeDisplay.spec.height})."
        else -> null
    }

/**
 * Unified **Review & Upload** bottom sheet shared across Studio, Slideshow, Color Test Card, and
 * Clear Display.
 *
 * Always targets the single active display selected in the top-right header pill and locks sheet
 * dismissal while a transfer or `~22s` display refresh is active.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReviewAndUploadSheet(
    title: String,
    summaryLabel: String,
    previewBitmap: Bitmap?,
    projectSpec: TargetDeviceSpec,
    orientation: ProjectOrientation = ProjectOrientation.PORTRAIT,
    showPortraitOrientationPicker: Boolean = false,
    showLandscapeOrientationPicker: Boolean = false,
    portraitOrientation: ProjectOrientation = ProjectOrientation.PORTRAIT,
    landscapeOrientation: ProjectOrientation = ProjectOrientation.LANDSCAPE_CW,
    onSelectOrientation: ((ProjectOrientation) -> Unit)? = null,
    orientationSummaryOverride: String? = null,
    switchIntervalSec: Int?,
    activeDisplay: DisplayProfile?,
    uploadState: UploadState,
    actionButtonLabel: String = "Upload",
    noteText: String? = null,
    onDismiss: () -> Unit,
    onStartUpload: (targetDisplay: DisplayProfile) -> Unit,
    onCancelUpload: () -> Unit,
) {
    val isRefreshing = uploadState is UploadState.Refreshing
    val isCancellable =
        uploadState is UploadState.Preparing ||
            uploadState is UploadState.Connecting ||
            uploadState is UploadState.Uploading
    val isBusy = isCancellable || isRefreshing
    val latestIsBusy by rememberUpdatedState(isBusy)
    val latestOnDismiss by rememberUpdatedState(onDismiss)

    LaunchedEffect(uploadState) {
        if (uploadState is UploadState.Completed) {
            delay(5_000L)
            latestOnDismiss()
        }
    }

    val sheetState =
        rememberModalBottomSheetState(
            skipPartiallyExpanded = true,
            confirmValueChange = { targetValue ->
                !(latestIsBusy && targetValue == SheetValue.Hidden)
            },
        )

    BackHandler(enabled = isBusy) {
        // Block system Back dismissal while uploading or refreshing the E-Ink panel.
    }

    val targetIssue = resolveActiveTargetIssue(activeDisplay, projectSpec)
    val canUpload = targetIssue == null && activeDisplay != null

    ModalBottomSheet(
        onDismissRequest = {
            if (!isBusy) onDismiss()
        },
        sheetState = sheetState,
        properties = ModalBottomSheetProperties(shouldDismissOnBackPress = !isBusy),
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
                    color = TintaColors.WarmPaperBezel,
                    border = BorderStroke(1.dp, TintaColors.WarmHairline),
                    modifier =
                        Modifier
                            .width(if (orientation.isLandscape) 96.dp else 72.dp)
                            .aspectRatio(orientation.aspectRatio(projectSpec)),
                ) {
                    Box(
                        modifier =
                            Modifier
                                .padding(6.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(TintaColors.InkWhite),
                        contentAlignment = Alignment.Center,
                    ) {
                        val previewImage = remember(previewBitmap) { previewBitmap?.asImageBitmap() }
                        if (previewImage != null) {
                            Image(
                                bitmap = previewImage,
                                contentDescription = "Upload preview",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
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
                    val logicalW = projectSpec.logicalWidth(orientation)
                    val logicalH = projectSpec.logicalHeight(orientation)
                    val specLine =
                        orientationSummaryOverride
                            ?: "$logicalW × $logicalH · ${orientation.shortLabel} · ${projectSpec.colorCount}-Color"
                    Text(
                        text = specLine,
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
                    if (!noteText.isNullOrBlank()) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = noteText,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            if ((showPortraitOrientationPicker || showLandscapeOrientationPicker) && onSelectOrientation != null) {
                Spacer(modifier = Modifier.height(14.dp))
                UploadOrientationPicker(
                    showPortraitRow = showPortraitOrientationPicker,
                    showLandscapeRow = showLandscapeOrientationPicker,
                    portraitOrientation = portraitOrientation,
                    landscapeOrientation = landscapeOrientation,
                    displayPillTitle = activeDisplay?.displayIdentity()?.pillTitle,
                    enabled = !isBusy,
                    onSelectOrientation = onSelectOrientation,
                )
            }

            if (targetIssue != null) {
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = targetIssue,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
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
                    Button(
                        onClick = { activeDisplay?.let(onStartUpload) },
                        enabled = canUpload,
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
                        Text(actionButtonLabel, fontWeight = FontWeight.Bold)
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}

@Composable
private fun UploadOrientationPicker(
    showPortraitRow: Boolean,
    showLandscapeRow: Boolean,
    portraitOrientation: ProjectOrientation,
    landscapeOrientation: ProjectOrientation,
    displayPillTitle: String?,
    enabled: Boolean,
    onSelectOrientation: (ProjectOrientation) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Display Mounting Direction",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            if (!displayPillTitle.isNullOrBlank()) {
                Text(
                    text = "Saved for $displayPillTitle",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
        if (showPortraitRow) {
            OrientationOptionRow(
                options =
                    listOf(
                        ProjectOrientation.PORTRAIT to "Portrait",
                        ProjectOrientation.PORTRAIT_UPSIDE_DOWN to "Upside-Down",
                    ),
                selectedOption = portraitOrientation,
                enabled = enabled,
                onSelect = onSelectOrientation,
            )
        }
        if (showLandscapeRow) {
            OrientationOptionRow(
                options =
                    listOf(
                        ProjectOrientation.LANDSCAPE_CCW to "Landscape Left",
                        ProjectOrientation.LANDSCAPE_CW to "Landscape Right",
                    ),
                selectedOption = landscapeOrientation,
                enabled = enabled,
                onSelect = onSelectOrientation,
            )
        }
    }
}

@Composable
private fun OrientationOptionRow(
    options: List<Pair<ProjectOrientation, String>>,
    selectedOption: ProjectOrientation,
    enabled: Boolean,
    onSelect: (ProjectOrientation) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        options.forEach { (option, title) ->
            val selected = selectedOption == option
            Surface(
                onClick = { onSelect(option) },
                enabled = enabled,
                shape = RoundedCornerShape(12.dp),
                color =
                    if (selected) {
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
                    },
                border =
                    BorderStroke(
                        width = if (selected) 1.5.dp else 1.dp,
                        color =
                            if (selected) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.outline
                            },
                    ),
                modifier = Modifier.weight(1f),
            ) {
                Box(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = title,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color =
                            if (selected) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                        maxLines = 1,
                    )
                }
            }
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
            val titleText: String?
            val statusText: String
            when (uploadState) {
                UploadState.Idle -> {
                    titleText = null
                    statusText = ""
                }
                is UploadState.Preparing -> {
                    titleText = null
                    statusText = uploadState.message
                }
                is UploadState.Connecting -> {
                    titleText = uploadState.displayName
                    statusText = "Connecting..."
                }
                is UploadState.Uploading -> {
                    titleText = uploadState.displayName
                    statusText =
                        if (uploadState.totalSlides > 1) {
                            "Uploading ${uploadState.currentSlide} of ${uploadState.totalSlides}..."
                        } else {
                            "Uploading..."
                        }
                }
                is UploadState.Refreshing -> {
                    titleText = uploadState.displayName
                    val secLabel = uploadState.remainingSeconds?.let { " (${it}s)" } ?: ""
                    statusText =
                        if (uploadState.totalSlides > 1) {
                            "Refreshing ${uploadState.currentSlide} of ${uploadState.totalSlides}$secLabel..."
                        } else {
                            "Refreshing display$secLabel..."
                        }
                }
                is UploadState.Completed -> {
                    titleText = null
                    statusText = uploadState.summary
                }
                is UploadState.Failed -> {
                    titleText = null
                    statusText = uploadState.message
                }
            }
            if (!titleText.isNullOrBlank()) {
                Text(
                    text = titleText,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                )
                Spacer(modifier = Modifier.height(2.dp))
            }
            Text(
                text = statusText,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (titleText.isNullOrBlank()) FontWeight.Medium else FontWeight.Normal,
                color =
                    when (uploadState) {
                        is UploadState.Failed -> MaterialTheme.colorScheme.error
                        is UploadState.Completed -> MaterialTheme.colorScheme.primary
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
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
