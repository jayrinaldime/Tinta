package com.tinta.feature.displays

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tinta.core.model.DisplayProfile

private val PillSurface = Color(0xFF171A1F)
private val PillBorder = Color(0xFF2A3038)
private val StatusGreen = Color(0xFF22C55E)
private val StatusAmber = Color(0xFFF59E0B)
private val StatusMuted = Color(0xFF6B7280)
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
            isConnected -> StatusGreen
            activeDisplay?.bleAddress != null -> StatusAmber
            else -> StatusMuted
        }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier =
            modifier
                .clip(RoundedCornerShape(50))
                .background(PillSurface)
                .border(1.dp, PillBorder, RoundedCornerShape(50))
                .clickable(onClick = onClick)
                .padding(horizontal = 10.dp, vertical = 6.dp),
    ) {
        Box(contentAlignment = Alignment.TopEnd) {
            MiniatureEInkIcon(modifier = Modifier.size(width = 16.dp, height = 21.dp))
            Box(
                modifier =
                    Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(dotColor)
                        .border(1.dp, PillSurface, CircleShape),
            )
        }

        Text(
            text = activeDisplay?.nickname ?: "No Display",
            color = MaterialTheme.colorScheme.onSurface,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )

        val battery = activeDisplay?.lastBatteryPercent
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

@Composable
internal fun MiniatureEInkIcon(modifier: Modifier = Modifier) {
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
            color = StatusAmber,
            radius = size.width * 0.10f,
            center = Offset(size.width / 2f, topInset + (size.height - topInset - bottomInset) / 2f),
        )
        drawRoundRect(
            color = PillBorder,
            cornerRadius = corner,
            style = Stroke(width = 0.8.dp.toPx()),
        )
    }
}
