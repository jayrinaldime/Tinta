package com.tinta.feature.studio

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.NoteAdd
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.Category
import androidx.compose.material.icons.rounded.Compare
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material.icons.rounded.Upload
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.tinta.core.model.CanvasBackground
import com.tinta.core.model.ProjectOrientation
import com.tinta.core.model.SlideItem

/**
 * Docked bottom Studio toolbar: scrollable edit tools on the left separated by a divider from
 * pinned New, Save-to-Slideshow, and Upload buttons on the right.
 */
@Composable
internal fun StudioBottomToolbar(
    slide: SlideItem?,
    orientation: ProjectOrientation,
    showOriginal: Boolean,
    isInSlideshow: Boolean,
    onOpenShapeDialog: () -> Unit,
    onAction: (StudioAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    val hasSlide = slide != null
    val disabledIconTint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.38f)

    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(MaterialTheme.colorScheme.surface)
                .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(18.dp))
                .padding(horizontal = 6.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier =
                Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(
                onClick = { onAction(StudioAction.PickPhoto) },
                modifier = Modifier.size(40.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.PhotoLibrary,
                    contentDescription = "Pick photo",
                    tint = MaterialTheme.colorScheme.onSurface,
                )
            }
            IconButton(
                onClick = {
                    if (slide == null) {
                        onAction(StudioAction.StartSolid)
                    } else {
                        if (slide.usesPhotoBackground) {
                            onAction(StudioAction.SelectBackground(CanvasBackground.Solid("#FFFFFF")))
                        }
                        onAction(StudioAction.EnterBackgroundMode)
                    }
                },
                modifier = Modifier.size(40.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Palette,
                    contentDescription = "Solid or gradient background",
                    tint = MaterialTheme.colorScheme.onSurface,
                )
            }
            IconButton(
                onClick = { onAction(StudioAction.AddTextLayer) },
                modifier = Modifier.size(40.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.TextFields,
                    contentDescription = "Add text",
                    tint = MaterialTheme.colorScheme.onSurface,
                )
            }
            IconButton(
                onClick = { onAction(StudioAction.AddImageOverlay) },
                modifier = Modifier.size(40.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.AddPhotoAlternate,
                    contentDescription = "Add image overlay",
                    tint = MaterialTheme.colorScheme.onSurface,
                )
            }
            IconButton(
                onClick = onOpenShapeDialog,
                modifier = Modifier.size(40.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Category,
                    contentDescription = "Add shape",
                    tint = MaterialTheme.colorScheme.onSurface,
                )
            }
            IconButton(
                onClick = { onAction(StudioAction.ToggleOrientation) },
                modifier = Modifier.size(40.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.ScreenRotation,
                    contentDescription =
                        if (orientation.isLandscape) "Switch to portrait" else "Switch to landscape",
                    tint = MaterialTheme.colorScheme.onSurface,
                )
            }
            IconButton(
                onClick = { onAction(StudioAction.ToggleCompareOriginal) },
                enabled = hasSlide,
                modifier = Modifier.size(40.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Compare,
                    contentDescription = if (showOriginal) "Show dithered" else "Show original",
                    tint =
                        when {
                            !hasSlide -> disabledIconTint
                            showOriginal -> MaterialTheme.colorScheme.primary
                            else -> MaterialTheme.colorScheme.onSurface
                        },
                )
            }
        }

        // Vertical divider separating scrollable edit tools from static Save & Upload
        Box(
            modifier =
                Modifier
                    .width(1.dp)
                    .height(24.dp)
                    .background(MaterialTheme.colorScheme.outline),
        )

        // Pinned icon-only New, Save (hidden when already in slideshow), & Upload buttons
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                onClick = { onAction(StudioAction.NewCanvas) },
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier.size(40.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.NoteAdd,
                        contentDescription = "New canvas",
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
            if (!isInSlideshow) {
                Surface(
                    onClick = { onAction(StudioAction.AddToSlideshow) },
                    enabled = hasSlide,
                    shape = RoundedCornerShape(12.dp),
                    color =
                        if (hasSlide) {
                            MaterialTheme.colorScheme.surfaceVariant
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                        },
                    modifier = Modifier.size(40.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.Save,
                            contentDescription = "Save to slideshow",
                            tint =
                                if (hasSlide) {
                                    MaterialTheme.colorScheme.onSurface
                                } else {
                                    disabledIconTint
                                },
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
            Surface(
                onClick = { onAction(StudioAction.ReviewAndUpload) },
                enabled = hasSlide,
                shape = RoundedCornerShape(12.dp),
                color =
                    if (hasSlide) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                    },
                modifier = Modifier.size(40.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.Upload,
                        contentDescription = "Upload to display",
                        tint =
                            if (hasSlide) {
                                MaterialTheme.colorScheme.onPrimary
                            } else {
                                disabledIconTint
                            },
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
    }
}
