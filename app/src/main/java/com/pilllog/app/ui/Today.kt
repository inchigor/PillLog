package com.pilllog.app.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pilllog.app.R
import com.pilllog.app.TodayRequest
import com.pilllog.app.data.*
import com.pilllog.app.reminder.ReminderGroupRequest
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

// Stable sort preserves the user's medication order within the same minute.
internal fun todayGroups(rows: List<DayEntry>) =
    rows.groupBy { it.event.minute }.toSortedMap()

internal sealed interface TodayItem {
    data class Group(val minute: Int, val rows: List<DayEntry>) : TodayItem {
        fun available(clock: Long, working: Set<String>) = rows.mapNotNull { row ->
            row.event.takeIf {
                row.mark == null && it.id !in working && it.canConfirmAt(clock, allowEarlyToday = true)
            }
        }
    }

    data class Intake(val row: DayEntry, val grouped: Boolean = false) : TodayItem
    data class Completed(val count: Int) : TodayItem
}

internal fun todayItems(rows: List<DayEntry>, playing: Set<String>): List<TodayItem> = buildList {
    // Keep an intake in place until its confirmation animation finishes.
    val (pending, completed) = rows.partition { it.mark == null || it.event.id in playing }
    for ((minute, group) in todayGroups(pending)) {
        val grouped = group.size > 1
        if (grouped) add(TodayItem.Group(minute, group))
        group.forEach { add(TodayItem.Intake(it, grouped)) }
    }
    if (completed.isNotEmpty()) add(TodayItem.Completed(completed.size))
    completed.forEach { add(TodayItem.Intake(it)) }
}

internal fun List<TodayItem>.reminderIndex(minute: Int) = indexOfFirst {
    when (it) {
        is TodayItem.Group -> it.minute == minute
        is TodayItem.Intake -> it.row.event.minute == minute
        is TodayItem.Completed -> false
    }
}

@Composable
internal fun TodayScreen(
    ui: UiActions, day: LocalDate, today: LocalDate, clock: Long, meds: List<Medication>,
    onDay: (LocalDate) -> Unit, onAdd: () -> Unit, reminderRequest: ReminderGroupRequest? = null,
    todayRequest: TodayRequest? = null,
    onTodayRequestHandled: (TodayRequest) -> Unit = {},
    onReminderRequestHandled: (ReminderGroupRequest) -> Unit = {},
    header: ForestActions, snow: Snowfall?,
) {
    val firstDay by ui.app.weekStart.firstDay.collectAsStateWithLifecycle(DayOfWeek.MONDAY)
    val first = weekStart(day, firstDay)
    val days = calendarRows(ui, first, first.plusDays(6))
    var monthExpanded by rememberSaveable { mutableStateOf(false) }
    val start = if (monthExpanded) weekStart(day.withDayOfMonth(1), firstDay) else first
    val monthDays = if (monthExpanded) {
        val end = weekStart(YearMonth.from(day).atEndOfMonth(), firstDay).plusDays(6)
        calendarRows(ui, start, end)
    } else emptyMap()
    val rows = days[day.toEpochDay()].orEmpty()
    val haptic = LocalHapticFeedback.current
    val motion = animationsEnabled()
    val confirmations = remember(day) { mutableStateMapOf<String, Animatable<Float, AnimationVector1D>>() }
    var working by remember(day) { mutableStateOf(emptySet<String>()) }
    var detail by remember(day) { mutableStateOf<String?>(null) }
    var adHoc by remember(day) { mutableStateOf(false) }
    LaunchedEffect(todayRequest, day, today) {
        val request = todayRequest ?: return@LaunchedEffect
        if (day != today) return@LaunchedEffect
        detail = null
        adHoc = request == TodayRequest.AD_HOC && meds.any { !it.archived }
        if (request == TodayRequest.AD_HOC && !adHoc) ui.message(R.string.adhoc_no_medications)
        onTodayRequestHandled(request)
    }
    val commitIntake: (List<Event>, Boolean) -> Unit = { events, earlyApproved ->
        val at = System.currentTimeMillis()
        val available = events.filter {
            it.canConfirmAt(at, earlyApproved) && it.id !in working
        }
        if (available.isNotEmpty()) {
            val ids = available.map { it.id }.toSet()
            working = working + ids
            // Hold the original position until the check and rays have played, even for a group.
            val elapsed = if (motion) Animatable(0f) else null
            if (elapsed != null) ids.forEach { confirmations[it] = elapsed }
            val job = ui.mark(available, MarkKind.TAKEN, allowEarlyToday = earlyApproved) {
                haptic.performHapticFeedback(HapticFeedbackType.Confirm)
                elapsed?.animateTo(900f, tween(900, easing = LinearEasing))
            }
            ui.scope.launchSafely(job) {
                ids.forEach { confirmations.remove(it) }
                working = working - ids
            }
        }
    }

    val confirm: (List<Event>) -> Unit = { events ->
        ui.requestIntake(events, allowEarlyToday = true, onApproved = commitIntake)
    }
    val playing = if (motion) confirmations.toMap() else emptyMap()
    val schedule = remember(rows, playing) { todayItems(rows, playing.keys) }
    val showAdHoc = day <= today && meds.any { !it.archived }
    val loaded = day.toEpochDay() in days
    val allTaken = day == today && rows.isNotEmpty() && rows.all { it.mark?.kind == MarkKind.TAKEN }
    val takenCount = rows.count { it.mark?.kind == MarkKind.TAKEN }
    val dayLevel = if (rows.isEmpty()) 0f else takenCount.toFloat() / rows.size
    val listState = rememberLazyListState()
    var highlighted by remember(day) { mutableStateOf<ReminderGroupRequest?>(null) }
    LaunchedEffect(highlighted) {
        if (highlighted != null) {
            delay(2800)
            highlighted = null
        }
    }
    val statusInset = WindowInsets.statusBars.getTop(LocalDensity.current)
    LaunchedEffect(reminderRequest, day, loaded, schedule) {
        val request = reminderRequest ?: return@LaunchedEffect
        if (!loaded || request.group.day != day.toEpochDay()) return@LaunchedEffect
        val target = schedule.reminderIndex(request.group.minute)
        if (target >= 0) {
            // Keep the time heading visible above its first row. Calendar and schedule title come first.
            val index = 2 + target
            snapshotFlow { listState.layoutInfo.totalItemsCount }.first { it > index }
            listState.scrollToItem(index, -statusInset)
            highlighted = request
        }
        onReminderRequestHandled(request)
    }

    val forest = LocalForest.current
    ForestList(state = listState, spacing = 0.dp) {
        item("calendar") {
            val landscape = !forest.paper && !monthExpanded && !largeText()
            Box(Modifier.fillMaxWidth()) {
                if (landscape) ForestBackdrop(Modifier.matchParentSize(), tall = true, level = dayLevel)
                Column(Modifier.snowfall(if (landscape) snow else null)) {
                    ForestTitle(if (day == today) stringResource(R.string.today) else compactDateLabel(day, today), header,
                        if (day == today && (!forest.paper || rows.isEmpty())) fullDateLabel(day) else null,
                        onToday = if (day == today) null else { { onDay(today) } },
                        monthExpanded = monthExpanded, onToggleMonth = { monthExpanded = !monthExpanded })
                    if (forest.paper && rows.isNotEmpty()) {
                        val date = if (day == today) fullDateLabel(day) else calendarLabel(day, "EEEE")
                        PaperDayProgress(date, takenCount, rows.size, dayLevel)
                    } else Spacer(Modifier.height(16.dp))
                    CalendarCard(day, today, monthExpanded, clock, monthDays + days, onDay, start,
                        onExpand = { monthExpanded = it }, landscape = landscape)
                    if (!landscape && !forest.paper) Spacer(Modifier.height(12.dp))
                    Box(Modifier.snowfall(if (landscape) snow else null, landscape = true)) {
                        if (!forest.paper && rows.isNotEmpty()) ForestDayProgress(takenCount, rows.size, dayLevel, landscape)
                        else if (landscape) Spacer(Modifier.fillMaxWidth().height(148.dp))
                    }
                }
            }
        }
        if (day.toEpochDay() !in days) item("loading") {
            LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 16.dp))
        }
        if (day.toEpochDay() in days && rows.isEmpty()) {
            item("empty") {
                GroupCard(Modifier.padding(horizontal = if (forest.paper) forest.gutter else 16.dp).padding(top = 8.dp)) {
                    Box(Modifier.snowfall(snow)) {
                        EmptyState(stringResource(R.string.day_empty), stringResource(R.string.day_empty_body),
                            when {
                                showAdHoc -> stringResource(R.string.adhoc_title)
                                meds.none { !it.archived } -> stringResource(R.string.add_first)
                                else -> null
                            }, if (showAdHoc) { { adHoc = true } } else onAdd)
                    }
                }
            }
        }
        if (rows.isNotEmpty()) item("schedule") {
            Row(Modifier.fillMaxWidth().padding(horizontal = if (forest.paper) forest.gutter else 18.dp, vertical = 5.dp)
                .heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.schedule), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                if (showAdHoc) IconButton(onClick = { adHoc = true }) {
                    Icon(Icons.Default.Add, stringResource(R.string.adhoc_title), tint = forest.colors.primary)
                }
                if (!forest.paper) Text(rows.size.toString(), Modifier.background(forest.colors.primary.copy(.10f), CircleShape)
                    .padding(horizontal = 10.dp, vertical = 4.dp),
                    style = MaterialTheme.typography.labelMedium, color = forest.colors.primary)
            }
        }
        for (entry in schedule) {
            when (entry) {
                is TodayItem.Group -> item("time-${entry.minute}") {
                    TimeGroupHeader(entry, clock, working, confirm)
                }
                is TodayItem.Completed -> item("taken-label") {
                    if (forest.paper) PaperCompleted(entry.count)
                    else Text(stringResource(R.string.completed_count, entry.count),
                        Modifier.padding(start = 21.dp, end = 21.dp, top = 6.dp, bottom = 2.dp).semantics { heading() },
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                is TodayItem.Intake -> item(key = entry.row.event.id) {
                    val row = entry.row
                    val id = row.event.id
                    TodayEventRow(row, clock, snow, showTime = !entry.grouped,
                        modifier = if (motion) Modifier.animateItem() else Modifier,
                        confirmation = playing[id],
                        highlight = highlighted?.group?.minute == row.event.minute,
                        enabled = id !in working, onClick = { detail = id },
                        onConfirm = { confirm(listOf(row.event)) },
                        onUndo = {
                            working = working + id
                            val job = ui.undo(listOf(id)) { haptic.performHapticFeedback(HapticFeedbackType.Confirm) }
                            ui.scope.launchSafely(job) { working = working - id }
                        })
                }
            }
        }
        if (allTaken) item("all-taken") {
            Text(stringResource(R.string.all_taken_today), Modifier.padding(horizontal = if (forest.paper) forest.gutter else 16.dp, vertical = 12.dp),
                style = MaterialTheme.typography.titleSmall, color = successInk())
        }
    }
    rows.firstOrNull { it.event.id == detail }?.let { row ->
        EventDialog(row, clock, ui,
            onConfirm = { confirm(listOf(row.event)) },
        ) { detail = null }
    }
    if (adHoc) AdHocIntakeSheet(meds, day, ui) { adHoc = false }
}

private fun kotlinx.coroutines.CoroutineScope.launchSafely(job: kotlinx.coroutines.Job, after: () -> Unit) =
    launch { job.join(); after() }

internal fun progressSegments(total: Int) = total.coerceIn(1, 20)

@Composable
private fun ForestDayProgress(taken: Int, total: Int, level: Float, landscape: Boolean) {
    val forest = LocalForest.current
    val progress by animateFloatAsState(level,
        if (animationsEnabled()) spring(.83f, 115f) else snap(), label = "day progress")
    val shadow = forest.shadow
    Column(
        Modifier.fillMaxWidth().heightIn(min = if (landscape) 152.dp else 96.dp)
            .background(Brush.verticalGradient(0f to (if (landscape) Color.Transparent else shadow),
                .5f to shadow.copy(.95f), 1f to shadow))
            .padding(start = 23.dp, end = 23.dp, top = if (landscape) 74.dp else 14.dp, bottom = 22.dp),
        verticalArrangement = Arrangement.Bottom,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.today_progress, taken, total), Modifier.weight(1f),
                style = MaterialTheme.typography.titleLarge, color = Color.White)
            if (!largeText()) Text("${(level * 100).roundToInt()}%",
                style = MaterialTheme.typography.labelLarge, color = Color.White)
        }
        Spacer(Modifier.height(13.dp))
        val segments = progressSegments(total)
        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            repeat(segments) { i ->
                Box(Modifier.weight(1f).height(7.dp).clip(CircleShape).background(Color.White.copy(.27f))) {
                    Box(Modifier.fillMaxWidth((progress * segments - i).coerceIn(0f, 1f)).height(7.dp)
                        .background(Brush.horizontalGradient(listOf(forest.trackStart, forest.trackEnd))))
                }
            }
        }
    }
}

@Composable
private fun TimeGroupHeader(
    group: TodayItem.Group, clock: Long, working: Set<String>, confirm: (List<Event>) -> Unit,
) {
    val forest = LocalForest.current
    val time = localTime(group.rows.first().event.dateTime.toLocalTime())
    val available = group.available(clock, working)
    FlowRow(Modifier.fillMaxWidth().padding(horizontal = forest.gutter).heightIn(min = forest.target),
        horizontalArrangement = Arrangement.SpaceBetween, itemVerticalAlignment = Alignment.CenterVertically) {
        Text(time, Modifier.semantics { heading() },
            style = if (forest.paper) forest.textStyle(18, 600, FontFamily.Monospace) else MaterialTheme.typography.titleMedium,
            color = forest.colors.onBackground)
        if (available.isNotEmpty()) TextButton(
            onClick = { confirm(available) },
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
        ) {
            Text(stringResource(R.string.confirm_all_at, time), style = MaterialTheme.typography.labelLarge,
                textAlign = TextAlign.Center)
        }
    }
}

@Composable
private fun TodayEventRow(
    row: DayEntry, clock: Long, snow: Snowfall?, showTime: Boolean, enabled: Boolean,
    highlight: Boolean, onClick: () -> Unit, onConfirm: () -> Unit, onUndo: () -> Unit,
    modifier: Modifier, confirmation: Animatable<Float, AnimationVector1D>?,
) {
    val event = row.event
    val status = row.status(clock)
    val statusLabel = stringResource(when (status) {
        EventStatus.TAKEN -> R.string.today_taken
        EventStatus.SKIPPED -> R.string.today_skipped
        EventStatus.SCHEDULED -> R.string.today_waiting
        EventStatus.UNCONFIRMED -> R.string.today_overdue
    })
    val forest = LocalForest.current
    val colors = forest.colors
    val overdue = status == EventStatus.UNCONFIRMED
    val compact = row.mark != null && confirmation == null
    val time = if (showTime) localTime(event.dateTime.toLocalTime()) else null
    val amount = displayAmount(event.form, event.quantity)
    val actionLabel = stringResource(when {
        !compact -> R.string.today_take
        forest.paper && status == EventStatus.SKIPPED -> R.string.today_restore
        else -> R.string.undo
    })
    val action: @Composable (Boolean) -> Unit = { inline ->
        if (confirmation != null && status == EventStatus.TAKEN) {
            Box(Modifier.size(forest.target), contentAlignment = Alignment.Center) {
                ConfirmationMark(confirmation, Modifier.size(48.dp))
            }
        } else {
            IntakeAction(event, status, enabled && (compact || event.canConfirmAt(clock, allowEarlyToday = true)),
                label = actionLabel, inline = inline, action = if (compact) onUndo else onConfirm)
        }
    }
    if (forest.paper) {
        PaperEventRow(event, status, statusLabel, time, amount, compact, highlight, enabled, onClick, modifier) {
            action(false)
        }
        return
    }
    val focus = overdue || highlight
    // A settled intake recedes to the page tone instead of another white card.
    val base = if (compact) colors.background else colors.surface
    val start = when {
        highlight -> colors.primaryContainer
        overdue -> lerp(colors.surface, colors.primary, .095f)
        else -> base
    }
    val border = if (focus && !forest.clearBorders) BorderStroke(forest.stroke, colors.primary.copy(.42f)) else forest.border
    Surface(onClick = onClick, enabled = enabled, color = base, border = border,
        shape = MaterialTheme.shapes.large,
        modifier = modifier.fillMaxWidth().padding(horizontal = forest.gutter).padding(bottom = 10.dp)
            .semantics { stateDescription = statusLabel }
            .then(if (focus) Modifier.shadow(forest.elevation, MaterialTheme.shapes.large,
                spotColor = colors.primary.copy(.28f)) else Modifier)) {
        BoxWithConstraints(Modifier.background(Brush.horizontalGradient(listOf(start, base)))
            .snowfall(snow).then(if (animationsEnabled()) Modifier.animateContentSize(tween(300)) else Modifier)
            .padding(horizontal = 10.dp)) {
            val type = MaterialTheme.typography
            val stacked = largeText() || maxWidth < 300.dp
            val actionWidth = maxOf(72.dp, textWidth(actionLabel, type.labelMedium) + 8.dp)
            val name: @Composable () -> Unit = {
                val style = if (compact) forest.textStyle(15, 500) else type.titleMedium
                BasicText(event.name, style = style.copy(color = colors.onSurface), maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    autoSize = TextAutoSize.StepBased(if (compact) 12.sp else 14.sp, style.fontSize, 1.sp))
            }
            val details: @Composable () -> Unit = {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp),
                    itemVerticalAlignment = Alignment.CenterVertically) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (overdue) Icon(Icons.Default.Warning, null, Modifier.size(16.dp), tint = forest.overdue)
                        Text(time ?: statusLabel, style = if (compact) forest.textStyle(11, 600) else type.labelLarge,
                            color = if (time == null || overdue) statusColor(status) else colors.onSurfaceVariant)
                    }
                    Text(amount, style = if (compact) forest.textStyle(11, 400) else type.bodySmall,
                        color = colors.onSurfaceVariant)
                }
            }
            val icon: @Composable () -> Unit = {
                when {
                    !compact -> FormIcon(event.form, event.color, if (stacked) 36 else 44, iconShape = event.iconShape)
                    status == EventStatus.TAKEN -> ConfirmationMark(null, Modifier.size(28.dp))
                    else -> Icon(Icons.Default.Close, null, Modifier.size(28.dp), tint = forest.skipped)
                }
            }
            if (stacked) {
                Column(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        icon()
                        name()
                    }
                    if (!showTime && largeText()) {
                        details()
                        Box(Modifier.align(Alignment.End)) { action(stacked) }
                    } else {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.weight(1f)) { details() }
                            action(stacked)
                        }
                    }
                }
            } else {
                Row(Modifier.fillMaxWidth().heightIn(min = if (compact) 56.dp else 80.dp).padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    icon()
                    if (compact) {
                        FlowRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(10.dp),
                            itemVerticalAlignment = Alignment.CenterVertically) {
                            name()
                            details()
                        }
                    } else {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            name()
                            details()
                        }
                    }
                    Box(Modifier.width(actionWidth), contentAlignment = Alignment.Center) { action(stacked) }
                }
            }
        }
    }
}

@Composable
private fun IntakeAction(
    event: Event, status: EventStatus, enabled: Boolean, label: String,
    inline: Boolean, action: () -> Unit,
) {
    val undo = status == EventStatus.TAKEN || status == EventStatus.SKIPPED
    val description = stringResource(when (status) {
        EventStatus.TAKEN -> R.string.undo_named
        EventStatus.SKIPPED -> R.string.undo_skip_named
        else -> R.string.confirm_named
    }, event.name)
    if (LocalForest.current.paper) {
        PaperIntakeAction(label, description, status, enabled, action)
        return
    }
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val motion = animationsEnabled()
    val scale by animateFloatAsState(if (pressed && motion) .88f else 1f,
        if (motion) spring(.72f, 500f) else snap(), label = "intake press")
    val tint = if (status == EventStatus.UNCONFIRMED) warningInk() else MaterialTheme.colorScheme.primary
    val modifier = Modifier.sizeIn(minWidth = LocalForest.current.target, minHeight = LocalForest.current.target)
        .clip(RoundedCornerShape(12.dp))
        .semantics { contentDescription = description }
        .clickable(source, null, enabled = enabled, role = Role.Button, onClick = action)
        .graphicsLayer { scaleX = scale; scaleY = scale }
    val content: @Composable () -> Unit = {
        if (!undo) Box(Modifier.size(26.dp).border(if (LocalForest.current.clearBorders) 3.dp else 2.dp,
            if (enabled) tint else MaterialTheme.colorScheme.outline, CircleShape))
        Text(label, style = if (undo) LocalForest.current.textStyle(11, 600) else MaterialTheme.typography.labelMedium,
            color = if (enabled) tint else MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center)
    }
    if (inline) {
        Row(modifier.padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)) { content() }
    } else {
        Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally) { content() }
    }
}

@Composable
fun EventDialog(
    row: DayEntry, clock: Long, ui: UiActions,
    onConfirm: (() -> Unit)? = null, onUndo: () -> Unit = {}, onClose: () -> Unit,
) {
    val context = LocalContext.current
    val picker = pickerTheme()
    val haptic = LocalHapticFeedback.current
    val event = row.event
    val mark = row.mark
    val actual = mark?.actualAt?.let(::localDateTime)
    val planned = mark?.plannedAt?.let(::localDateTime) ?: event.dateTime
    PillAlertDialog(
        onDismissRequest = onClose,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = MaterialTheme.shapes.large,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (!largeText()) FormIcon(event.form, event.color, 48, iconShape = event.iconShape)
                Text(event.name, style = MaterialTheme.typography.titleLarge)
            }
        },
        text = {
            Column(Modifier.fillMaxWidth().dialogBodyScroll(), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                Text(displayAmount(event.form, event.quantity), style = MaterialTheme.typography.titleSmall)
                if (event.dosage.isNotBlank()) Text(event.dosage)
                if (event.isAdHoc) Text(stringResource(R.string.adhoc_badge),
                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                val status = row.status(clock)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    HistoryIndicator(listOf(status), Modifier.size(18.dp))
                    Text(stringResource(status.label), color = statusColor(status), style = MaterialTheme.typography.labelLarge)
                }
                RowDivider()
                if (!event.isAdHoc) {
                    SectionLabel(stringResource(R.string.planned_time))
                    Text("${localDate(planned.toLocalDate())} · ${localTime(planned.toLocalTime())}")
                }
                if (actual != null) {
                    SectionLabel(stringResource(if (event.isAdHoc) R.string.adhoc_time else R.string.actual_time))
                    Text("${localDate(actual.toLocalDate())} · ${localTime(actual.toLocalTime())}")
                    SecondaryAction(onClick = {
                        datePicker(context, picker, actual.toLocalDate()) { date ->
                            timePicker(context, picker, actual.toLocalTime()) { time ->
                                val at = date.atTime(time).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
                                if (at > System.currentTimeMillis()) ui.message(R.string.actual_future)
                                else ui.update(R.string.actual_saved) { ui.repo.editActualTime(event.id, at) }
                            }
                        }
                    }) { Text(stringResource(R.string.edit_actual)) }
                }
                if (mark == null && event.timestamp() <= clock) {
                    SecondaryAction(onClick = {
                        ui.mark(listOf(event), MarkKind.SKIPPED)
                        onClose()
                    }) { Text(stringResource(R.string.mark_skipped)) }
                }
                if (mark != null) {
                    SecondaryAction(onClick = { ui.undo(listOf(event.id), onUndo); onClose() }) {
                        Text(stringResource(R.string.remove_mark))
                    }
                }
            }
        },
        confirmButton = {
            if (mark == null && event.canConfirmAt(clock, allowEarlyToday = onConfirm != null)) MainAction(onClick = {
                if (onConfirm != null) onConfirm()
                else ui.requestIntake(listOf(event)) { approved, _ ->
                    ui.mark(approved, MarkKind.TAKEN) { haptic.performHapticFeedback(HapticFeedbackType.Confirm) }
                }
                onClose()
            }) { Text(stringResource(R.string.confirm)) }
        },
        dismissButton = { DialogAction(primary = false, onClick = onClose) { Text(stringResource(R.string.close)) } },
    )
}
