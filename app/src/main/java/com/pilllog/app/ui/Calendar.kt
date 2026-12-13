package com.pilllog.app.ui

import android.text.format.DateFormat
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitTouchSlopOrCancellation
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.pilllog.app.R
import com.pilllog.app.data.DayEntry
import com.pilllog.app.data.MarkKind
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.TemporalAdjusters
import kotlin.math.abs

fun weekStart(date: LocalDate): LocalDate = date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

enum class EventStatus(val label: Int) {
    SCHEDULED(R.string.planned), TAKEN(R.string.taken), SKIPPED(R.string.skipped), UNCONFIRMED(R.string.unconfirmed)
}

fun DayEntry.status(clock: Long) = when (mark?.kind) {
    MarkKind.TAKEN -> EventStatus.TAKEN
    MarkKind.SKIPPED -> EventStatus.SKIPPED
    null -> if (event.timestamp() <= clock) EventStatus.UNCONFIRMED else EventStatus.SCHEDULED
}

@Composable
fun statusColor(status: EventStatus): Color = when (status) {
    EventStatus.SCHEDULED -> LocalForest.current.waiting
    EventStatus.TAKEN -> successInk()
    EventStatus.SKIPPED -> LocalForest.current.skipped
    EventStatus.UNCONFIRMED -> LocalForest.current.overdue
}

fun centeredWeekStart(date: LocalDate): LocalDate =
    date.minusDays(3).coerceIn(LocalDate.of(1900, 1, 1), LocalDate.of(9999, 12, 25))

@Composable
private fun calendarGestures(
    previous: LocalDate, following: LocalDate, monthly: Boolean,
    onDay: (LocalDate) -> Unit, onExpand: (Boolean) -> Unit,
): Modifier {
    val navigate by rememberUpdatedState(onDay)
    val expand by rememberUpdatedState(onExpand)
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val previousLabel = stringResource(if (monthly) R.string.previous_month else R.string.previous_week)
    val nextLabel = stringResource(if (monthly) R.string.next_month else R.string.next_week)
    return Modifier
        .pointerInput(previous, following, monthly, rtl) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                var drag = Offset.Zero
                val start = awaitTouchSlopOrCancellation(down.id) { change, offset ->
                    // Leave vertical swipes in the other direction to the schedule list.
                    val horizontal = abs(offset.x) > abs(offset.y)
                    if (horizontal || (offset.y > 0f) != monthly) {
                        drag = offset
                        change.consume()
                    }
                } ?: return@awaitEachGesture
                val horizontal = abs(drag.x) > abs(drag.y)
                do {
                    val change = awaitPointerEvent().changes.firstOrNull { it.id == start.id }
                        ?: return@awaitEachGesture
                    if (change.isConsumed) return@awaitEachGesture
                    drag += change.positionChange()
                    change.consume()
                } while (change.pressed)
                val x = if (rtl) -drag.x else drag.x
                val threshold = 36.dp.toPx()
                if (horizontal) {
                    when {
                        x > threshold && previous.year >= 1900 -> navigate(previous)
                        x < -threshold && following.year <= 9999 -> navigate(following)
                    }
                } else if ((!monthly && drag.y > threshold) || (monthly && drag.y < -threshold)) {
                    expand(!monthly)
                }
            }
        }
        .semantics {
            customActions = buildList {
                if (previous.year >= 1900) add(CustomAccessibilityAction(previousLabel) { navigate(previous); true })
                if (following.year <= 9999) add(CustomAccessibilityAction(nextLabel) { navigate(following); true })
            }
        }
}

@Composable
fun CalendarCard(
    day: LocalDate,
    today: LocalDate,
    monthly: Boolean,
    clock: Long,
    rows: Map<Long, List<DayEntry>>,
    onDay: (LocalDate) -> Unit,
    compactFirst: LocalDate,
    onExpand: (Boolean) -> Unit,
    landscape: Boolean = false,
) {
    val previous = if (monthly) day.minusMonths(1) else compactFirst.plusDays(3).minusWeeks(1)
    val following = if (monthly) day.plusMonths(1) else compactFirst.plusDays(3).plusWeeks(1)
    val currentMonth = YearMonth.from(day)
    val compact = !monthly
    val start = if (monthly) weekStart(currentMonth.atDay(1)) else compactFirst
    val last = currentMonth.atEndOfMonth()
    val weeks = if (monthly) ((last.toEpochDay() - start.toEpochDay()) / 7 + 1).toInt() else 1
    val locale = locale()
    val monthHeader = day.format(DateTimeFormatter.ofPattern("LLLL yyyy", locale))
    GroupCard(
        modifier = Modifier.animateContentSize().then(calendarGestures(previous, following, monthly, onDay, onExpand)),
        cornerRadius = if (landscape) 24.dp else 14.dp,
        color = if (landscape && !LocalForest.current.high) MaterialTheme.colorScheme.surface.copy(alpha = .92f) else null,
        shadowElevation = if (landscape) 3.dp else 0.dp,
    ) {
        if (!compact) Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { onDay(previous) }, enabled = previous.year >= 1900) {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, stringResource(R.string.previous))
            }
            Text(monthHeader.replaceFirstChar { it.titlecase(locale) }, Modifier.weight(1f),
                style = MaterialTheme.typography.titleSmall, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            IconButton(onClick = { onDay(following) }, enabled = following.year <= 9999) {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, stringResource(R.string.next))
            }
        }
        if (!compact) Row(Modifier.fillMaxWidth().padding(horizontal = 5.dp)) {
            DayOfWeek.entries.forEach {
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    Text(it.getDisplayName(TextStyle.SHORT_STANDALONE, locale).trimEnd('.'),
                        style = MaterialTheme.typography.labelSmall, maxLines = 1,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        Column(Modifier.padding(horizontal = 5.dp)) {
            repeat(weeks) { week ->
                Row(Modifier.fillMaxWidth()) {
                    repeat(7) { offset ->
                        val cell = start.plusDays((week * 7 + offset).toLong())
                        val active = cell == day
                        val outside = monthly && YearMonth.from(cell) != currentMonth
                        val counts = rows[cell.toEpochDay()].orEmpty().groupingBy { it.status(clock) }.eachCount()
                        val statusDescription = stringResource(R.string.matrix_cell, localDate(cell).trimEnd('.'),
                            counts[EventStatus.TAKEN] ?: 0, counts[EventStatus.SKIPPED] ?: 0,
                            counts[EventStatus.UNCONFIRMED] ?: 0, counts[EventStatus.SCHEDULED] ?: 0)
                        val description = if (cell == today) {
                            stringResource(R.string.calendar_today_description, statusDescription)
                        } else statusDescription
                        val foreground = when {
                            active -> MaterialTheme.colorScheme.onPrimaryContainer
                            cell == today -> MaterialTheme.colorScheme.primary
                            outside -> MaterialTheme.colorScheme.onSurfaceVariant
                            else -> MaterialTheme.colorScheme.onSurface
                        }
                        Column(
                            Modifier.weight(1f).padding(horizontal = 1.dp)
                                .clip(RoundedCornerShape(11.dp))
                                .background(if (active) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
                                .then(if (cell == today) {
                                    Modifier.border(LocalForest.current.stroke, MaterialTheme.colorScheme.primary, RoundedCornerShape(11.dp))
                                } else Modifier)
                                .selectable(active, role = Role.Button, enabled = cell.year in 1900..9999) { onDay(cell) }
                                .semantics { contentDescription = description }
                                .heightIn(min = LocalForest.current.target).padding(vertical = 2.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            if (compact) {
                                Text(cell.dayOfWeek.getDisplayName(TextStyle.SHORT_STANDALONE, locale).trimEnd('.'),
                                    style = MaterialTheme.typography.labelSmall, maxLines = 1, color = foreground)
                            }
                            Text(cell.dayOfMonth.toString(), color = foreground,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = if (active || cell == today) FontWeight.Bold else FontWeight.Normal)
                            Row(Modifier.height(7.dp), horizontalArrangement = Arrangement.spacedBy(2.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                EventStatus.entries.filter { it in counts }.forEach {
                                    Box(Modifier.size(4.dp).background(statusColor(it), CircleShape))
                                }
                            }
                        }
                    }
                }
            }
        }
        val handleLabel = stringResource(if (monthly) R.string.calendar_collapse else R.string.calendar_expand)
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Box(
                Modifier.size(width = 96.dp, height = LocalForest.current.target)
                    .clip(RoundedCornerShape(16.dp))
                    .clickable(role = Role.Button, onClickLabel = handleLabel) { onExpand(!monthly) }
                    .semantics { contentDescription = handleLabel },
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.size(width = 32.dp, height = 4.dp)
                    .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .45f), CircleShape))
            }
        }
    }
}

@Composable
fun compactDateLabel(day: LocalDate, today: LocalDate): String {
    val locale = locale()
    val skeleton = if (day.year == today.year) "EEEMMMd" else "yEEEMMMd"
    val pattern = DateFormat.getBestDateTimePattern(locale, skeleton)
    return day.format(DateTimeFormatter.ofPattern(pattern, locale)).replaceFirstChar { it.titlecase(locale) }
}
