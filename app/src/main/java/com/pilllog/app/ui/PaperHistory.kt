package com.pilllog.app.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.pilllog.app.R
import com.pilllog.app.data.DayEntry
import com.pilllog.app.data.Event
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlin.math.roundToInt

@Composable
internal fun PaperMark(status: EventStatus) {
    val color = statusColor(status)
    val size = Modifier.size(20.dp)
    val clear = LocalForest.current.clearBorders
    when (status) {
        EventStatus.TAKEN -> Icon(Icons.Default.Check, null, size, color)
        EventStatus.SKIPPED -> Icon(Icons.Default.Close, null, size, color)
        else -> Canvas(size) {
            val width = if (clear) 2.5.dp.toPx() else 1.8.dp.toPx()
            val r = center.x * .78f
            if (status == EventStatus.UNCONFIRMED) {
                drawLine(color, center - Offset(r, 0f), center + Offset(r, 0f), width)
            } else {
                drawCircle(color, r, style = Stroke(width))
                drawLine(color, center, center - Offset(0f, r * .65f), width)
                drawLine(color, center, center + Offset(r * .45f, r * .25f), width)
            }
        }
    }
}

@Composable
private fun shortStatus(status: EventStatus) = stringResource(when (status) {
    EventStatus.TAKEN -> R.string.today_taken
    EventStatus.SKIPPED -> R.string.today_skipped
    EventStatus.SCHEDULED -> R.string.today_waiting
    EventStatus.UNCONFIRMED -> R.string.history_unmarked
})

@Composable
internal fun PaperWeekSummary(entries: List<DayEntry>, first: LocalDate, today: LocalDate, clock: Long) {
    val paper = LocalForest.current
    val colors = paper.colors
    val counts = entries.groupingBy { it.status(clock) }.eachCount()
    val taken = counts[EventStatus.TAKEN] ?: 0
    val total = entries.size
    val fraction = taken.toFloat() / total.coerceAtLeast(1)
    val level by animateFloatAsState(fraction, if (animationsEnabled()) spring(.8f, 380f) else snap(), label = "week ring")
    val big = largeText()
    val percent = if (total == 0) "—" else "${(fraction * 100).roundToInt()}%"
    val style = paper.textStyle(if (big) 19 else 27, 600, FontFamily.Serif)
    val diameter = maxOf(if (big) 126.dp else 104.dp, textWidth(percent, style) + 32.dp)
    Column(Modifier.padding(horizontal = paper.gutter), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val ring: @Composable () -> Unit = {
                Box(Modifier.size(diameter), contentAlignment = Alignment.Center) {
                    Canvas(Modifier.fillMaxSize().padding(5.dp)) {
                        drawCircle(colors.outlineVariant, style = Stroke(2.dp.toPx()))
                        drawArc(colors.primary, -90f, 360f * level, false,
                            style = Stroke(if (paper.clearBorders) 9.dp.toPx() else 7.dp.toPx()))
                    }
                    Text(percent, style = style)
                }
            }
            val summary: @Composable () -> Unit = {
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    val locale = locale()
                    val range = remember(first, today, locale) {
                        val zone = ZoneId.systemDefault()
                        val interval = android.icu.util.DateInterval(first.atStartOfDay(zone).toInstant().toEpochMilli(),
                            today.atStartOfDay(zone).toInstant().toEpochMilli())
                        android.icu.text.DateIntervalFormat.getInstance("MMMMd", locale).format(interval)
                    }
                    Text(range, color = colors.onSurfaceVariant)
                    if (total > 0) Text(stringResource(R.string.history_fraction, taken, total),
                        style = paper.textStyle(if (big) 22 else 30, 500, FontFamily.Serif))
                    Text(stringResource(if (total == 0) R.string.week_empty else R.string.history_week_summary))
                }
            }
            if (diameter + (if (big) 230.dp else 160.dp) > maxWidth) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { ring(); summary() }
            } else Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                ring()
                Box(Modifier.weight(1f)) { summary() }
            }
        }
        val labels = listOf(EventStatus.TAKEN, EventStatus.SKIPPED, EventStatus.UNCONFIRMED, EventStatus.SCHEDULED)
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                labels.chunked(if (big || this@BoxWithConstraints.maxWidth < 340.dp) 1 else 2).forEach { group ->
                    Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                        group.forEach { status ->
                            Row(Modifier.weight(1f).semantics(mergeDescendants = true) {},
                                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                PaperMark(status)
                                Text(shortStatus(status), Modifier.weight(1f), style = paper.textStyle(15, 400), color = colors.onSurfaceVariant)
                                Text("${counts[status] ?: 0}", style = paper.textStyle(16, 600))
                            }
                        }
                    }
                }
            }
        }
        HorizontalDivider(thickness = paper.stroke, color = colors.onBackground)
    }
}

@Composable
internal fun PaperTime(time: String) {
    val paper = LocalForest.current
    Text(time, style = paper.textStyle(15, 600, FontFamily.Monospace), color = paper.colors.primary)
}

@Composable
internal fun PaperTimeList(times: List<String>) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        times.forEach { PaperTime(it) }
    }
}

@Composable
internal fun PaperJournalRow(event: Event, status: EventStatus, planned: String, actual: String?, open: () -> Unit) {
    val paper = LocalForest.current
    val muted = paper.colors.onSurfaceVariant
    BoxWithConstraints(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = open).padding(vertical = 11.dp)) {
        val label = shortStatus(status)
        val time = if (event.isAdHoc && actual != null) actual else planned
        val timeStyle = paper.textStyle(15, 550, FontFamily.Monospace)
        val statusStyle = paper.textStyle(15, 500)
        // Reserve the same space for one- and two-digit hours in the 12-hour clock.
        val timeWidth = maxOf(textWidth(time, timeStyle), textWidth(localTime(LocalTime.NOON), timeStyle))
        val stacked = largeText() || timeWidth + textWidth(label, statusStyle) + 180.dp > maxWidth
        val timeLabel = stringResource(if (event.isAdHoc) R.string.history_actual else R.string.history_planned, time)
        val stamp: @Composable () -> Unit = {
            Text(time, Modifier.semantics { contentDescription = timeLabel }, style = timeStyle, color = muted)
        }
        val mark: @Composable () -> Unit = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                PaperMark(status)
                Text(label, style = statusStyle, color = statusColor(status))
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (!stacked) Box(Modifier.width(timeWidth), contentAlignment = Alignment.CenterEnd) { stamp() }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                if (stacked) stamp()
                Text(event.name, style = MaterialTheme.typography.titleLarge)
                if (event.isAdHoc) Text(stringResource(R.string.adhoc_badge), color = paper.colors.primary)
                Text(displayAmount(event.form, event.quantity), style = MaterialTheme.typography.bodyMedium, color = muted)
                if (actual != null && !event.isAdHoc) Text(stringResource(R.string.history_actual, actual),
                    style = MaterialTheme.typography.bodySmall, color = muted)
                if (stacked) mark()
            }
            if (!stacked) mark()
        }
    }
    HorizontalDivider(thickness = paper.stroke, color = paper.colors.outlineVariant)
}
