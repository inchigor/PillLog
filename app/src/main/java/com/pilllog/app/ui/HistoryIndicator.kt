package com.pilllog.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.luminance

@Composable
internal fun HistoryIndicator(statuses: List<EventStatus>, modifier: Modifier, weekly: Boolean = false) {
    val neutral = MaterialTheme.colorScheme.outline
    val parts = when {
        statuses.isNotEmpty() && statuses.all { it == EventStatus.TAKEN } -> listOf(EventStatus.TAKEN)
        statuses.size <= 8 -> statuses
        else -> statuses.distinct()
    }
    val colors = parts.map { statusColor(it) }
    Canvas(modifier) {
        val radius = size.minDimension / 2
        if (parts.isEmpty()) {
            if (weekly) drawCircle(neutral.copy(alpha = .45f), 4.5.dp.toPx())
            else drawCircle(neutral.copy(alpha = .45f), radius * .60f, style = Stroke(radius * .13f))
        } else if (parts.size == 1) {
            when (parts.single()) {
                EventStatus.SCHEDULED -> drawCircle(colors.single(), radius * .77f, style = Stroke(radius * .18f))
                EventStatus.UNCONFIRMED -> {
                    drawCircle(colors.single().copy(alpha = .20f), radius * .86f)
                    drawLine(colors.single(), center.copy(x = center.x - radius * .38f),
                        center.copy(x = center.x + radius * .38f), radius * .19f)
                }
                else -> {
                    val taken = parts.single() == EventStatus.TAKEN
                    val fill = if (weekly && taken) Color(0xFF287456) else colors.single()
                    drawCircle(fill, radius * if (weekly) .94f else .87f)
                    val color = if (fill.luminance() > .42f) Color.Black else Color.White
                    if (weekly && taken) {
                        val corner = center + Offset(-radius * .17f, radius * .32f)
                        val thickness = radius * .16f
                        drawLine(Color.White, center + Offset(-radius * .48f, 0f), corner, thickness, StrokeCap.Round)
                        drawLine(Color.White, corner, center + Offset(radius * .48f, -radius * .34f), thickness, StrokeCap.Round)
                    } else if (taken) {
                        val elbow = center + Offset(-radius * .10f, radius * .27f)
                        drawLine(color, center + Offset(-radius * .39f, 0f), elbow, radius * .15f)
                        drawLine(color, elbow, center + Offset(radius * .43f, -radius * .29f), radius * .15f)
                    } else {
                        drawLine(color, center + Offset(-radius * .30f, -radius * .30f),
                            center + Offset(radius * .30f, radius * .30f), radius * .15f)
                        drawLine(color, center + Offset(radius * .30f, -radius * .30f),
                            center + Offset(-radius * .30f, radius * .30f), radius * .15f)
                    }
                }
            }
        } else {
            val sweep = 360f / parts.size
            parts.forEachIndexed { index, status ->
                val width = radius * if (status == EventStatus.SCHEDULED) .21f else .43f
                val color = colors[index].let { if (status == EventStatus.UNCONFIRMED) it.copy(alpha = .57f) else it }
                drawArc(color, -90f + index * sweep + 5f, sweep - 10f, false,
                    topLeft = Offset(radius * .25f, radius * .25f),
                    size = Size(radius * 1.5f, radius * 1.5f), style = Stroke(width))
            }
        }
    }
}
