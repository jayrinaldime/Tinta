package com.tinta.feature.slideshow

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val PRESET_ROW_1 =
    listOf(
        "30s" to 30,
        "5m" to 300,
        "30m" to 1_800,
    )

private val PRESET_ROW_2 =
    listOf(
        "1h" to 3_600,
        "2h" to 7_200,
    )

/**
 * **Switch Every** card with a 3 × 2 chip grid (`30s`, `5m`, `30m`, `1h`, `2h`, `Custom`)
 * and inline Custom H/M/S inputs clamped to `30s..18h 12m 15s` (`65,535s`).
 */
@Composable
fun SwitchEveryPicker(
    intervalSec: Int,
    isCustomSelected: Boolean,
    onSelectPreset: (Int) -> Unit,
    onSelectCustomMode: () -> Unit,
    onCustomHmsChange: (hours: Int, minutes: Int, seconds: Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val (h, m, s) = SwitchIntervalPresets.splitHms(intervalSec)
    var hoursText by remember { mutableStateOf(h.toString()) }
    var minutesText by remember { mutableStateOf(m.toString()) }
    var secondsText by remember { mutableStateOf(s.toString()) }
    var lastEmittedInterval by remember { mutableStateOf<Int?>(null) }

    LaunchedEffect(intervalSec, isCustomSelected) {
        if (!isCustomSelected || lastEmittedInterval != intervalSec) {
            val (nh, nm, ns) = SwitchIntervalPresets.splitHms(intervalSec)
            hoursText = nh.toString()
            minutesText = nm.toString()
            secondsText = ns.toString()
        }
    }

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Switch Every",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = SwitchIntervalPresets.formatDurationShort(intervalSec),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                PRESET_ROW_1.forEach { (label, sec) ->
                    IntervalChip(
                        label = label,
                        selected = !isCustomSelected && intervalSec == sec,
                        onClick = { onSelectPreset(sec) },
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                PRESET_ROW_2.forEach { (label, sec) ->
                    IntervalChip(
                        label = label,
                        selected = !isCustomSelected && intervalSec == sec,
                        onClick = { onSelectPreset(sec) },
                        modifier = Modifier.weight(1f),
                    )
                }
                IntervalChip(
                    label = "Custom",
                    selected = isCustomSelected,
                    onClick = onSelectCustomMode,
                    modifier = Modifier.weight(1f),
                )
            }

            AnimatedVisibility(visible = isCustomSelected) {
                Column(modifier = Modifier.padding(top = 12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        HmsField(
                            label = "Hours",
                            value = hoursText,
                            onValueChange = { raw ->
                                val digits = raw.filter { it.isDigit() }.take(2)
                                hoursText = digits
                                val nh = digits.toIntOrNull() ?: 0
                                val nm = minutesText.toIntOrNull() ?: 0
                                val ns = secondsText.toIntOrNull() ?: 0
                                lastEmittedInterval = SwitchIntervalPresets.combineHmsClamped(nh, nm, ns)
                                onCustomHmsChange(nh, nm, ns)
                            },
                            modifier = Modifier.weight(1f),
                        )
                        HmsField(
                            label = "Min",
                            value = minutesText,
                            onValueChange = { raw ->
                                val digits = raw.filter { it.isDigit() }.take(2)
                                minutesText = digits
                                val nh = hoursText.toIntOrNull() ?: 0
                                val nm = digits.toIntOrNull() ?: 0
                                val ns = secondsText.toIntOrNull() ?: 0
                                lastEmittedInterval = SwitchIntervalPresets.combineHmsClamped(nh, nm, ns)
                                onCustomHmsChange(nh, nm, ns)
                            },
                            modifier = Modifier.weight(1f),
                        )
                        HmsField(
                            label = "Sec",
                            value = secondsText,
                            onValueChange = { raw ->
                                val digits = raw.filter { it.isDigit() }.take(2)
                                secondsText = digits
                                val nh = hoursText.toIntOrNull() ?: 0
                                val nm = minutesText.toIntOrNull() ?: 0
                                val ns = digits.toIntOrNull() ?: 0
                                lastEmittedInterval = SwitchIntervalPresets.combineHmsClamped(nh, nm, ns)
                                onCustomHmsChange(nh, nm, ns)
                            },
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Allowed range: 30s to 18h 12m 15s",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun IntervalChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val container =
        if (selected) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.surfaceVariant
        }
    val content =
        if (selected) {
            MaterialTheme.colorScheme.onPrimary
        } else {
            MaterialTheme.colorScheme.onSurface
        }
    Surface(
        modifier = modifier.clickable(onClick = onClick),
        shape = RoundedCornerShape(12.dp),
        color = container,
        border =
            if (selected) {
                null
            } else {
                BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
            },
    ) {
        Text(
            text = label,
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = content,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(vertical = 10.dp),
        )
    }
}

@Composable
private fun HmsField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        shape = RoundedCornerShape(12.dp),
        modifier = modifier,
    )
}
