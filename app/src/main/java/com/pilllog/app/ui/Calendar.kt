package com.pilllog.app.ui

import android.text.format.DateFormat
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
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
    EventStatus.SCHEDULED -> MaterialTheme.colorScheme.primary
    EventStatus.TAKEN -> successInk()
    EventStatus.SKIPPED -> MaterialTheme.colorScheme.error
    EventStatus.UNCONFIRMED -> MaterialTheme.colorScheme.onSurfaceVariant
}

fun centeredWeekStart(date: LocalDate): LocalDate =
    date.minusDays(3).coerceIn(LocalDate.of(1900, 1, 1), LocalDate.of(9999, 12, 25))

@Composable
fun weekSwipe(day: LocalDate, onDay: (LocalDate) -> Unit): Modifier {
    val previous = day.minusWeeks(1)
    val following = day.plusWeeks(1)
    val navigate by rememberUpdatedState(onDay)
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val previousLabel = stringResource(R.string.previous_week)
    val nextLabel = stringResource(R.string.next_week)
    return Modifier
        .pointerInput(day, rtl) {
            var drag = 0f
            detectHorizontalDragGestures(
                onDragStart = { drag = 0f },
                onDragEnd = {
                    val direction = if (rtl) -drag else drag
                    when {
                        direction > 36.dp.toPx() && previous.year >= 1900 -> navigate(previous)
                        direction < -36.dp.toPx() && following.year <= 9999 -> navigate(following)
                    }
                },
            ) { _, amount -> drag += amount }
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
    compactFirst: LocalDate? = null,
) {
    val previous = if (monthly) day.minusMonths(1) else day.minusWeeks(1)
    val following = if (monthly) day.plusMonths(1) else day.plusWeeks(1)
    val currentMonth = YearMonth.from(day)
    val compact = compactFirst != null
    val start = compactFirst ?: weekStart(if (monthly) currentMonth.atDay(1) else day)
    val last = if (monthly) currentMonth.atEndOfMonth() else day
    val weeks = if (monthly) ((last.toEpochDay() - start.toEpochDay()) / 7 + 1).toInt() else 1
    val locale = locale()
    val monthHeader = if (monthly) day.format(DateTimeFormatter.ofPattern("LLLL yyyy", locale))
    else {
        val end = start.plusDays(6)
        val firstLabel = start.format(DateTimeFormatter.ofPattern(if (start.month == end.month) "d" else "d MMM", locale))
        val lastLabel = end.format(DateTimeFormatter.ofPattern("d MMM", locale))
        "$firstLabel – $lastLabel"
    }
    val weekNavigation = if (compact) weekSwipe(start.plusDays(3), onDay) else Modifier
    GroupCard(modifier = weekNavigation, cornerRadius = if (compact) 14.dp else 19.dp) {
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
        if (!compact) Row(Modifier.fillMaxWidth().padding(horizontal = 5.dp, vertical = 2.dp)) {
            DayOfWeek.entries.forEach {
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    Text(it.getDisplayName(TextStyle.SHORT_STANDALONE, locale).trimEnd('.'),
                        style = MaterialTheme.typography.labelSmall, maxLines = 1,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        Column(Modifier.padding(start = 5.dp, end = 5.dp, bottom = if (compact) 4.dp else 7.dp)) {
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
                        val statuses = rows[cell.toEpochDay()].orEmpty().map { it.status(clock) }
                        val foreground = when {
                            active -> MaterialTheme.colorScheme.onPrimaryContainer
                            cell == today -> MaterialTheme.colorScheme.primary
                            outside -> MaterialTheme.colorScheme.onSurfaceVariant
                            else -> MaterialTheme.colorScheme.onSurface
                        }
                        Column(
                            Modifier.weight(1f).padding(horizontal = 1.dp, vertical = 1.dp)
                                .clip(RoundedCornerShape(11.dp))
                                .background(if (active) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
                                .then(if (cell == today) {
                                    Modifier.border(1.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(11.dp))
                                } else Modifier)
                                .selectable(active, role = Role.Button, enabled = cell.year in 1900..9999) { onDay(cell) }
                                .semantics { contentDescription = description }
                                .heightIn(min = 48.dp).padding(vertical = if (compact) 2.dp else 5.dp),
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
                            if (!compact) HistoryIndicator(statuses, Modifier.size(11.dp))
                            else Row(Modifier.height(7.dp), horizontalArrangement = Arrangement.spacedBy(2.dp),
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
    }
}

@Composable
fun compactDateLabel(day: LocalDate, today: LocalDate): String {
    val locale = locale()
    val skeleton = if (day.year == today.year) "EEEMMMd" else "yEEEMMMd"
    val pattern = DateFormat.getBestDateTimePattern(locale, skeleton)
    return day.format(DateTimeFormatter.ofPattern(pattern, locale)).replaceFirstChar { it.titlecase(locale) }
}
