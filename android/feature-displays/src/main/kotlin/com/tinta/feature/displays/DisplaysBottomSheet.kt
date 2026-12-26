package com.tinta.feature.displays

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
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
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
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
    var renameTargetId by rememberSaveable { mutableStateOf<String?>(null) }
    var deleteTargetId by rememberSaveable { mutableStateOf<String?>(null) }
    val allKnownDisplays =
        remember(uiState.savedDisplays, uiState.activeDisplay) {
            buildList {
                addAll(uiState.savedDisplays)
                uiState.activeDisplay?.let { active ->
                    if (none { it.id == active.id }) add(active)
                }
            }
        }
    val renameTarget = allKnownDisplays.firstOrNull { it.id == renameTargetId }
    val deleteTarget = allKnownDisplays.firstOrNull { it.id == deleteTargetId }
    val unsavedNearby =
        remember(uiState.savedDisplays, uiState.discoveredDevices) {
            val savedAddresses =
                uiState.savedDisplays
                    .mapNotNull { it.bleAddress?.uppercase() }
                    .toSet()
            uiState.discoveredDevices.filterNot { it.address.uppercase() in savedAddresses }
        }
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
                        TextButton(
                            onClick = onStartScan,
                            enabled = !uiState.isScanning && !uiState.isConnecting,
                        ) {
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

                // Transient action status banner (skip redundant "Connected to ..." since the
                // selected display card renders an inline connection badge).
                val bannerStatus =
                    uiState.statusMessage?.takeUnless { it.startsWith("Connected to ", ignoreCase = true) }
                if (bannerStatus != null) {
                    item(key = "status") {
                        Box(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f))
                                    .border(
                                        1.dp,
                                        MaterialTheme.colorScheme.primary.copy(alpha = 0.28f),
                                        RoundedCornerShape(12.dp),
                                    ).padding(horizontal = 12.dp, vertical = 8.dp),
                        ) {
                            Text(
                                text = bannerStatus,
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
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

                // Fallback if active display is not present in savedDisplays
                val activeOutsideSaved =
                    uiState.activeDisplay?.takeIf { active ->
                        uiState.savedDisplays.none { it.id == active.id }
                    }
                if (activeOutsideSaved != null) {
                    item(key = "active_unsaved_${activeOutsideSaved.id}") {
                        SavedDisplayCard(
                            display = activeOutsideSaved,
                            isSelected = true,
                            isConnected = uiState.isConnected,
                            isConnecting = uiState.isConnecting,
                            onSelect = {},
                            onSendColorTestCard = onSendColorTestCard,
                            onClearDisplay = onClearDisplay,
                            onRenameClick = { renameTargetId = activeOutsideSaved.id },
                        )
                    }
                }

                // Saved displays list — the selected display expands in place with full details
                // and actions instead of duplicating a separate hero card above.
                if (uiState.savedDisplays.isNotEmpty()) {
                    item(key = "saved_header") {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Saved displays",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            if (uiState.savedDisplays.size > 1) {
                                Text(
                                    text = "Tap to switch · Swipe to remove",
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
                                )
                            }
                        }
                    }
                    items(uiState.savedDisplays, key = { "saved_${it.id}" }) { saved ->
                        val isActive = saved.id == uiState.activeDisplay?.id
                        val titleText = saved.displayIdentity().primaryTitle
                        val latestSavedId by rememberUpdatedState(saved.id)
                        val dismissState = rememberSwipeToDismissBoxState()
                        LaunchedEffect(dismissState.currentValue) {
                            if (dismissState.currentValue == SwipeToDismissBoxValue.EndToStart) {
                                deleteTargetId = latestSavedId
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
                                            .fillMaxSize()
                                            .clip(RoundedCornerShape(18.dp))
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
                            SavedDisplayCard(
                                display = saved,
                                isSelected = isActive,
                                isConnected = uiState.isConnected,
                                isConnecting = uiState.isConnecting,
                                onSelect = { onSelectSavedDisplay(saved) },
                                onSendColorTestCard = onSendColorTestCard,
                                onClearDisplay = onClearDisplay,
                                onRenameClick = { renameTargetId = saved.id },
                            )
                        }
                    }
                }

                // Nearby displays list (exclude already-saved displays)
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
            onDismiss = { renameTargetId = null },
            onConfirm = { newName ->
                renameTargetId = null
                onRenameDisplay(target.id, newName)
            },
        )
    }

    deleteTarget?.let { target ->
        val label = target.displayIdentity().primaryTitle
        AlertDialog(
            onDismissRequest = { deleteTargetId = null },
            title = { Text("Remove display?") },
            text = { Text("Remove \"$label\" from your saved displays?") },
            confirmButton = {
                Button(
                    onClick = {
                        deleteTargetId = null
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
                TextButton(onClick = { deleteTargetId = null }) {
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
    var text by rememberSaveable(initialName) { mutableStateOf(initialName) }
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
private fun SavedDisplayCard(
    display: DisplayProfile,
    isSelected: Boolean,
    isConnected: Boolean,
    isConnecting: Boolean,
    onSelect: () -> Unit,
    onSendColorTestCard: () -> Unit,
    onClearDisplay: () -> Unit,
    onRenameClick: () -> Unit,
) {
    val canUpload = !display.bleAddress.isNullOrBlank() && !isConnecting
    val identity = display.displayIdentity()
    val cardShape = RoundedCornerShape(18.dp)

    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(cardShape)
                .background(MaterialTheme.colorScheme.surface)
                .border(
                    width = 1.dp,
                    color =
                        if (isSelected) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.outline
                        },
                    shape = cardShape,
                ).then(
                    if (isSelected) {
                        Modifier
                    } else {
                        Modifier.clickable(onClick = onSelect)
                    },
                ).animateContentSize()
                .padding(horizontal = 14.dp, vertical = if (isSelected) 14.dp else 12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MiniatureEInkIcon(modifier = Modifier.size(width = 28.dp, height = 38.dp))

            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier =
                        if (isSelected) {
                            Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable(onClick = onRenameClick)
                                .padding(end = 4.dp, top = 1.dp, bottom = 1.dp)
                        } else {
                            Modifier
                        },
                ) {
                    Text(
                        text = identity.primaryTitle,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (isSelected) {
                        Icon(
                            imageVector = Icons.Rounded.Edit,
                            contentDescription = "Edit display label",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(14.dp),
                        )
                    }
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
                val baseSpecText =
                    if (display.bleAddress.isNullOrBlank()) {
                        identity.secondarySubtitle
                    } else {
                        "${display.spec.width} × ${display.spec.height} · " +
                            "${display.spec.colorCount}-Color"
                    }
                val specLineText =
                    if (display.lastBatteryPercent != null) {
                        "$baseSpecText · ${display.lastBatteryPercent}%"
                    } else {
                        baseSpecText
                    }
                Text(
                    text = specLineText,
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            if (isSelected) {
                if (isConnected || isConnecting) {
                    ConnectionStatusBadge(isConnected = isConnected)
                } else {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = "Selected",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp),
                    )
                }
            } else {
                Box(
                    modifier =
                        Modifier
                            .size(20.dp)
                            .clip(CircleShape)
                            .border(1.5.dp, MaterialTheme.colorScheme.outline, CircleShape),
                )
            }
        }

        AnimatedVisibility(
            visible = isSelected,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut(),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f),
                    thickness = 1.dp,
                )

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
                        Text("Color Test", fontSize = 13.sp, maxLines = 1)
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
                        Text("Clear", fontSize = 13.sp, maxLines = 1)
                    }
                }
            }
        }
    }
}

@Composable
private fun ConnectionStatusBadge(isConnected: Boolean) {
    val accent =
        if (isConnected) {
            MaterialTheme.colorScheme.tertiary
        } else {
            MaterialTheme.colorScheme.primary
        }
    val label =
        if (isConnected) {
            "Connected"
        } else {
            "Connecting…"
        }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        modifier =
            Modifier
                .clip(RoundedCornerShape(50))
                .background(accent.copy(alpha = 0.14f))
                .padding(horizontal = 8.dp, vertical = 3.dp),
    ) {
        Box(
            modifier =
                Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(accent),
        )
        Text(
            text = label,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            color = accent,
            maxLines = 1,
        )
    }
}
