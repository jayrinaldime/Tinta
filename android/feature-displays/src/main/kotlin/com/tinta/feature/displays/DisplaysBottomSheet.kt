package com.tinta.feature.displays

import androidx.compose.foundation.LocalOverscrollFactory
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BatteryStd
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.LayersClear
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tinta.core.ble.DiscoveredBleDevice
import com.tinta.core.model.DisplayProfile

/**
 * Top-right Displays bottom sheet featuring the connected display hero card, saved & nearby
 * displays list, Color Test Card action, and Clear Display action.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DisplaysBottomSheet(
    uiState: DisplaysUiState,
    onDismiss: () -> Unit,
    onStartScan: () -> Unit,
    onSelectSavedDisplay: (DisplayProfile) -> Unit,
    onConnectNearbyDevice: (DiscoveredBleDevice) -> Unit,
    onSendColorTestCard: () -> Unit,
    onClearDisplay: () -> Unit,
    onRenameDisplay: (displayId: String, newName: String) -> Unit = { _, _ -> },
    onDeleteDisplay: (displayId: String) -> Unit = {},
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var renameTarget by remember { mutableStateOf<DisplayProfile?>(null) }
    var deleteTarget by remember { mutableStateOf<DisplayProfile?>(null) }
    // Consume leftover upward scroll/fling so ModalBottomSheet never bounces/wiggles
    // continuously when the user swipes up past the end of the sheet content.
    val stopUpwardBounce =
        remember {
            object : NestedScrollConnection {
                override fun onPostScroll(
                    consumed: Offset,
                    available: Offset,
                    source: NestedScrollSource,
                ): Offset = if (available.y < 0f) Offset(0f, available.y) else Offset.Zero

                override suspend fun onPostFling(
                    consumed: Velocity,
                    available: Velocity,
                ): Velocity = if (available.y < 0f) Velocity(0f, available.y) else Velocity.Zero
            }
        }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.background,
    ) {
        CompositionLocalProvider(LocalOverscrollFactory provides null) {
            LazyColumn(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .nestedScroll(stopUpwardBounce),
                contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                item(key = "header") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Displays",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onBackground,
                        )
                        TextButton(onClick = onStartScan) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.size(4.dp))
                            Text(if (uiState.isScanning) "Scanning..." else "Find nearby")
                        }
                    }
                }

                // Connected / active display hero card
                uiState.activeDisplay?.let { active ->
                    item(key = "hero_${active.id}") {
                        ActiveDisplayHeroCard(
                            display = active,
                            isConnected = uiState.isConnected,
                            onSendColorTestCard = onSendColorTestCard,
                            onClearDisplay = onClearDisplay,
                            onRenameClick = { renameTarget = active },
                        )
                    }
                }

                if (uiState.statusMessage != null) {
                    item(key = "status") {
                        Text(
                            text = uiState.statusMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }

                if (uiState.errorMessage != null) {
                    item(key = "error") {
                        Text(
                            text = uiState.errorMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }

                // Saved displays switcher (show delete icon on every row)
                if (uiState.savedDisplays.isNotEmpty()) {
                    item(key = "saved_header") {
                        Text(
                            text = "Saved displays",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    items(uiState.savedDisplays, key = { "saved_${it.id}" }) { saved ->
                        val isActive = saved.id == uiState.activeDisplay?.id
                        val identity = saved.displayIdentity()
                        val titleText = identity.primaryTitle
                        val dismissState = rememberSwipeToDismissBoxState()
                        LaunchedEffect(dismissState.currentValue) {
                            if (dismissState.currentValue == SwipeToDismissBoxValue.EndToStart) {
                                deleteTarget = saved
                                dismissState.snapTo(SwipeToDismissBoxValue.Settled)
                            }
                        }

                        SwipeToDismissBox(
                            state = dismissState,
                            enableDismissFromStartToEnd = false,
                            enableDismissFromEndToStart = !isActive,
                            backgroundContent = {
                                Box(
                                    modifier =
                                        Modifier
                                            .fillMaxWidth()
                                            .height(64.dp)
                                            .clip(RoundedCornerShape(14.dp))
                                            .background(MaterialTheme.colorScheme.error.copy(alpha = 0.85f))
                                            .padding(horizontal = 20.dp),
                                    contentAlignment = Alignment.CenterEnd,
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Delete,
                                        contentDescription = "Remove $titleText",
                                        tint = MaterialTheme.colorScheme.onError,
                                    )
                                }
                            },
                        ) {
                            Row(
                                modifier =
                                    Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(MaterialTheme.colorScheme.surface)
                                        .border(
                                            1.dp,
                                            if (isActive) {
                                                MaterialTheme.colorScheme.primary
                                            } else {
                                                MaterialTheme.colorScheme.outline
                                            },
                                            RoundedCornerShape(14.dp),
                                        ).clickable { onSelectSavedDisplay(saved) }
                                        .padding(horizontal = 14.dp, vertical = 12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = titleText,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    if (identity.hasCustomLabel && identity.secondarySubtitle.isNotEmpty()) {
                                        Text(
                                            text = identity.secondarySubtitle,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            fontSize = 12.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    Text(
                                        text =
                                            if (saved.bleAddress.isNullOrBlank()) {
                                                identity.secondarySubtitle
                                            } else {
                                                "${saved.spec.width} × ${saved.spec.height} · " +
                                                    "${saved.spec.colorCount}-Color"
                                            },
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        fontSize = 12.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                if (isActive) {
                                    Icon(
                                        imageVector = Icons.Rounded.CheckCircle,
                                        contentDescription = "Active",
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                            }
                        }
                    }
                }

                // Nearby displays list (exclude already-saved displays)
                val savedAddresses =
                    uiState.savedDisplays
                        .mapNotNull { it.bleAddress?.uppercase() }
                        .toSet()
                val unsavedNearby =
                    uiState.discoveredDevices.filterNot { it.address.uppercase() in savedAddresses }

                if (unsavedNearby.isNotEmpty() || uiState.isScanning) {
                    item(key = "nearby_header") {
                        Text(
                            text = "Nearby displays",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (unsavedNearby.isEmpty()) {
                        item(key = "nearby_searching") {
                            Text(
                                text = "Searching for new E-Ink displays...",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    } else {
                        items(unsavedNearby, key = { "nearby_${it.address}" }) { device ->
                            DiscoveredDisplayRow(
                                device = device,
                                enabled = !uiState.isConnecting,
                                onClick = { onConnectNearbyDevice(device) },
                            )
                        }
                    }
                }
            }
        }
    }

    renameTarget?.let { target ->
        val identity = target.displayIdentity()
        RenameDisplayDialog(
            initialName = if (identity.hasCustomLabel) identity.primaryTitle else "",
            macAddressHint = target.bleAddress,
            onDismiss = { renameTarget = null },
            onConfirm = { newName ->
                renameTarget = null
                onRenameDisplay(target.id, newName)
            },
        )
    }

    deleteTarget?.let { target ->
        val label = target.displayIdentity().primaryTitle
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Remove display?") },
            text = { Text("Remove \"$label\" from your saved displays?") },
            confirmButton = {
                Button(
                    onClick = {
                        deleteTarget = null
                        onDeleteDisplay(target.id)
                    },
                    colors =
                        ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error,
                            contentColor = MaterialTheme.colorScheme.onError,
                        ),
                ) {
                    Text("Remove")
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) {
                    Text("Cancel")
                }
            },
        )
    }
}

@Composable
private fun RenameDisplayDialog(
    initialName: String,
    macAddressHint: String?,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var text by remember(initialName) { mutableStateOf(initialName) }
    val trimmed = text.trim()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Display Label") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text("Custom label (optional)") },
                    placeholder = { Text(macAddressHint ?: "Meeting Room") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (!macAddressHint.isNullOrBlank()) {
                    Text(
                        text = "Leave blank to show $macAddressHint",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(trimmed) },
            ) {
                Text(if (trimmed.isEmpty() && !macAddressHint.isNullOrBlank()) "Use MAC" else "Save")
            }
        },
        dismissButton = {
            Row {
                if (text.isNotEmpty() && !macAddressHint.isNullOrBlank()) {
                    TextButton(onClick = { onConfirm("") }) {
                        Text("Clear")
                    }
                }
                TextButton(onClick = onDismiss) {
                    Text("Cancel")
                }
            }
        },
    )
}

@Composable
private fun ActiveDisplayHeroCard(
    display: DisplayProfile,
    isConnected: Boolean,
    onSendColorTestCard: () -> Unit,
    onClearDisplay: () -> Unit,
    onRenameClick: () -> Unit,
) {
    val canUpload = !display.bleAddress.isNullOrBlank()
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(MaterialTheme.colorScheme.surface)
                .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(18.dp))
                .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MiniatureEInkIcon(modifier = Modifier.size(width = 30.dp, height = 40.dp))
                Column(modifier = Modifier.weight(1f)) {
                    val identity = display.displayIdentity()
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier =
                            Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable(onClick = onRenameClick)
                                .padding(end = 4.dp, top = 2.dp, bottom = 2.dp),
                    ) {
                        Box(
                            modifier =
                                Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (isConnected) {
                                            MaterialTheme.colorScheme.tertiary
                                        } else {
                                            MaterialTheme.colorScheme.secondary
                                        },
                                    ),
                        )
                        Text(
                            text = identity.primaryTitle,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        Icon(
                            imageVector = Icons.Rounded.Edit,
                            contentDescription = "Edit display label",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(14.dp),
                        )
                    }
                    if (identity.hasCustomLabel && identity.secondarySubtitle.isNotEmpty()) {
                        Text(
                            text = identity.secondarySubtitle,
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Text(
                        text =
                            if (display.bleAddress.isNullOrBlank()) {
                                identity.secondarySubtitle
                            } else {
                                "${display.spec.width} × ${display.spec.height} · " +
                                    "${display.spec.colorCount}-Color"
                            },
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            if (display.lastBatteryPercent != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.BatteryStd,
                        contentDescription = "Battery",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = "${display.lastBatteryPercent}%",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            StatChip(
                label = "Slideshow",
                value =
                    "${display.lastStoredCount ?: 0} / ${display.spec.maxSlideshowSlots}",
                modifier = Modifier.weight(1f),
            )
            StatChip(
                label = "Panel",
                value = "${display.spec.colorCount}-Color",
                modifier = Modifier.weight(1f),
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Button(
                onClick = onSendColorTestCard,
                enabled = canUpload,
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(12.dp),
                colors =
                    ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                    ),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Palette,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(modifier = Modifier.size(6.dp))
                Text("Color Test", fontSize = 13.sp)
            }
            OutlinedButton(
                onClick = onClearDisplay,
                enabled = canUpload,
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(12.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.LayersClear,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(modifier = Modifier.size(6.dp))
                Text("Clear Display", fontSize = 13.sp, maxLines = 1)
            }
        }
    }
}

@Composable
private fun StatChip(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier =
            modifier
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Text(
            text = label,
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = value,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}
