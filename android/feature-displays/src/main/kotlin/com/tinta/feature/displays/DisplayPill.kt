package com.tinta.feature.displays

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tinta.core.model.DisplayProfile

private val BezelMini = Color(0xFFE8E6DF)
private val ScreenMini = Color(0xFF2E2931)

/**
 * Persistent top-right display pill showing a miniature E-Ink display icon, live status dot,
 * display nickname, and battery percentage when known.
 */
@Composable
fun DisplayPill(
    activeDisplay: DisplayProfile?,
    isConnected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val dotColor =
        when {
            isConnected -> MaterialTheme.colorScheme.tertiary
            activeDisplay?.bleAddress != null -> MaterialTheme.colorScheme.secondary
            else -> MaterialTheme.colorScheme.onSurfaceVariant
        }
    val title = activeDisplay?.displayIdentity()?.pillTitle ?: "No Display"
    val battery = activeDisplay?.lastBatteryPercent
    val statusText =
        when {
            isConnected -> "Connected"
            activeDisplay?.bleAddress != null -> "Saved display"
            else -> "Offline profile"
        }
    val accessibilityLabel =
        buildString {
            append(title)
            append(", ")
            append(statusText)
            if (battery != null) {
                append(", battery ")
                append(battery)
                append(" percent")
            }
        }

    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(50),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier =
            modifier
                .minimumInteractiveComponentSize()
                .semantics(mergeDescendants = true) {
                    role = Role.Button
                    contentDescription = accessibilityLabel
                },
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
        ) {
            Box(contentAlignment = Alignment.TopEnd) {
                MiniatureEInkIcon(modifier = Modifier.size(width = 16.dp, height = 21.dp))
                Box(
                    modifier =
                        Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(dotColor)
                            .border(1.dp, MaterialTheme.colorScheme.surface, CircleShape),
                )
            }

            Text(
                text = title,
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )

            if (battery != null) {
                Text(
                    text = "$battery%",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

@Composable
internal fun MiniatureEInkIcon(modifier: Modifier = Modifier) {
    val accentDot = MaterialTheme.colorScheme.secondary
    val borderColor = MaterialTheme.colorScheme.outline
    Canvas(modifier = modifier) {
        val corner = CornerRadius(size.width * 0.18f, size.width * 0.18f)
        drawRoundRect(
            color = BezelMini,
            cornerRadius = corner,
        )
        val inset = size.width * 0.16f
        val topInset = size.height * 0.12f
        val bottomInset = size.height * 0.18f
        drawRoundRect(
            color = ScreenMini,
            topLeft = Offset(inset, topInset),
            size = Size(size.width - inset * 2f, size.height - topInset - bottomInset),
            cornerRadius = CornerRadius(1.dp.toPx(), 1.dp.toPx()),
        )
        // Tiny accent ink dot in center
        drawCircle(
            color = accentDot,
            radius = size.width * 0.10f,
            center = Offset(size.width / 2f, topInset + (size.height - topInset - bottomInset) / 2f),
        )
        drawRoundRect(
            color = borderColor,
            cornerRadius = corner,
            style = Stroke(width = 0.8.dp.toPx()),
        )
    }
}
