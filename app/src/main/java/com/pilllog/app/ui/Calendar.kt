package com.pilllog.app.ui

import android.text.format.DateFormat
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalDensity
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
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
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
import androidx.compose.ui.unit.sp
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
import kotlin.math.roundToInt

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
private fun Modifier.calendarGestures(
    previous: LocalDate, following: LocalDate, monthly: Boolean,
    onDay: (LocalDate) -> Unit, onExpand: (Boolean) -> Unit, scroll: ScrollState,
): Modifier {
    val navigate by rememberUpdatedState(onDay)
    val expand by rememberUpdatedState(onExpand)
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val previousLabel = stringResource(if (monthly) R.string.previous_month else R.string.previous_week)
    val nextLabel = stringResource(if (monthly) R.string.next_month else R.string.next_week)
    return this
        .pointerInput(previous, following, monthly, rtl) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                var drag = Offset.Zero
                val start = awaitTouchSlopOrCancellation(down.id) { change, offset ->
                    // Leave vertical swipes in the other direction to the schedule list.
                    val horizontal = abs(offset.x) > abs(offset.y)
                    // Pan oversized weeks before turning the page at either edge.
                    val page = if (horizontal) {
                        if ((offset.x > 0f) != rtl) !scroll.canScrollBackward else !scroll.canScrollForward
                    } else (offset.y > 0f) != monthly
                    if (page) {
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

/** On small screens pan whole days, keeping the selected date in view and touch targets intact. */
@Composable
internal fun WeekColumns(
    selectedIndex: Int, modifier: Modifier, content: @Composable (Modifier, ScrollState) -> Unit,
) {
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val density = LocalDensity.current
        val minimum = maxOf(48.dp, with(density) { 27.sp.toDp() })
        // Use the side insets for dates before making a week scrollable.
        val inset = if (maxWidth >= minimum * 7) ((maxWidth - minimum * 7) / 2).coerceAtMost(5.dp) else 12.dp
        val available = (maxWidth - inset * 2).coerceAtLeast(0.dp)
        val visible = (available / minimum).toInt().coerceIn(1, 7)
        val cell = available / visible
        val scroll = rememberScrollState()
        LaunchedEffect(selectedIndex, visible, cell) {
            val step = with(density) { cell.toPx() }
            val first = (selectedIndex - visible / 2).coerceIn(0, 7 - visible)
            scroll.scrollTo((first * step).roundToInt())
            if (visible < 7 && step > 0) {
                snapshotFlow { scroll.isScrollInProgress }.collect { moving ->
                    if (!moving) {
                        val nearest = (scroll.value / step).roundToInt()
                        val target = (nearest * step).roundToInt().coerceAtMost(scroll.maxValue)
                        if (target != scroll.value) scroll.scrollTo(target)
                    }
                }
            }
        }
        content(Modifier.padding(horizontal = inset).horizontalScroll(scroll, enabled = visible < 7).width(cell * 7), scroll)
        if (scroll.canScrollBackward) Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, null,
            Modifier.align(Alignment.CenterStart).size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        if (scroll.canScrollForward) Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null,
            Modifier.align(Alignment.CenterEnd).size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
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
    val forest = LocalForest.current
    val weekdayStyle = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp, lineHeight = (12 * 1.23f).sp)
    val dayStyle = MaterialTheme.typography.titleSmall.copy(fontSize = 17.sp, lineHeight = (17 * 1.23f).sp)
    GroupCard(
        modifier = Modifier.padding(horizontal = if (forest.high) 2.dp else 12.dp),
        cornerRadius = 22.dp,
        color = if (landscape && !LocalForest.current.high) MaterialTheme.colorScheme.surface.copy(alpha = .95f) else null,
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
        val index = ((day.toEpochDay() - start.toEpochDay()) % 7).toInt()
        WeekColumns(index, Modifier.padding(vertical = 5.dp)) { weekLayout, scroll ->
            Column(
                weekLayout
                    .calendarGestures(previous, following, monthly, onDay, onExpand, scroll)
            ) {
                if (!compact) Row(Modifier.fillMaxWidth()) {
                    DayOfWeek.entries.forEach {
                        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                            Text(weekdayLabel(it),
                                style = weekdayStyle, maxLines = 1,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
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
                                active -> MaterialTheme.colorScheme.onPrimary
                                cell == today -> MaterialTheme.colorScheme.primary
                                outside -> MaterialTheme.colorScheme.onSurfaceVariant
                                else -> MaterialTheme.colorScheme.onSurface
                            }
                            Column(
                                Modifier.weight(1f)
                                    .clip(RoundedCornerShape(17.dp))
                                    .background(if (active) MaterialTheme.colorScheme.primary else Color.Transparent)
                                    .then(if (cell == today) {
                                        Modifier.border(LocalForest.current.stroke, MaterialTheme.colorScheme.primary, RoundedCornerShape(17.dp))
                                    } else Modifier)
                                    .selectable(active, role = Role.Button, enabled = cell.year in 1900..9999) { onDay(cell) }
                                    .semantics { contentDescription = description }
                                    .heightIn(min = LocalForest.current.target).padding(vertical = 2.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center,
                            ) {
                                if (compact) {
                                    Text(weekdayLabel(cell.dayOfWeek),
                                        style = weekdayStyle, maxLines = 1, color = foreground)
                                    Spacer(Modifier.height(3.dp))
                                }
                                Text(cell.dayOfMonth.toString(), color = foreground,
                                    style = dayStyle,
                                    fontWeight = when {
                                        active || cell == today -> FontWeight(750)
                                        forest.bold -> FontWeight.Bold
                                        else -> FontWeight(550)
                                    })
                                StatusDots(counts.keys, active)
                            }
                        }
                    }
                }
            }
        }
    }
}

// The selection reverses the background brightness. Keep the status hues and shapes.
internal fun ForestTokens.selectedDot(status: EventStatus): Color = when (status) {
    EventStatus.SCHEDULED -> colors.onPrimary
    EventStatus.TAKEN -> tone(0xFFA3F1D0, 0xFF155E45)
    EventStatus.SKIPPED -> tone(0xFFFFC1AA, 0xFF794033)
    EventStatus.UNCONFIRMED -> tone(0xFFFFD193, 0xFF783D06)
}

@Composable
private fun StatusDots(statuses: Set<EventStatus>, active: Boolean) {
    Row(Modifier.height(11.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically) {
        for (status in EventStatus.entries) {
            if (status !in statuses) continue
            val color = if (active) LocalForest.current.selectedDot(status) else statusColor(status)
            val dot = Modifier.size(6.dp)
            Box(when (status) {
                EventStatus.SCHEDULED -> dot.border(1.dp, color, CircleShape)
                EventStatus.TAKEN -> dot.background(color, CircleShape)
                EventStatus.SKIPPED -> dot.background(color)
                EventStatus.UNCONFIRMED -> dot.rotate(45f).background(color)
            })
        }
    }
}

@Composable
internal fun weekdayLabel(day: DayOfWeek): String {
    val locale = locale()
    return day.getDisplayName(TextStyle.SHORT_STANDALONE, locale).trimEnd('.').take(2)
        .replaceFirstChar { it.titlecase(locale) }
}

@Composable
fun compactDateLabel(day: LocalDate, today: LocalDate): String {
    val locale = locale()
    val skeleton = if (day.year == today.year) "EEEMMMd" else "yEEEMMMd"
    val pattern = DateFormat.getBestDateTimePattern(locale, skeleton)
    return day.format(DateTimeFormatter.ofPattern(pattern, locale)).replaceFirstChar { it.titlecase(locale) }
}

@Composable
fun fullDateLabel(day: LocalDate): String {
    val locale = locale()
    val pattern = DateFormat.getBestDateTimePattern(locale, "EEEEMMMMd")
    return day.format(DateTimeFormatter.ofPattern(pattern, locale))
        .replaceFirstChar { it.titlecase(locale) }
}
