package com.pilllog.app.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pilllog.app.R
import com.pilllog.app.TodayRequest
import com.pilllog.app.data.*
import com.pilllog.app.reminder.ReminderGroupRequest
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalTime
import kotlin.math.roundToInt

@Composable
fun TodayScreen(
    ui: UiActions, day: LocalDate, today: LocalDate, clock: Long, meds: List<Medication>,
    onDay: (LocalDate) -> Unit, onAdd: () -> Unit, reminderRequest: ReminderGroupRequest? = null,
    todayRequest: TodayRequest? = null,
    onTodayRequestHandled: (TodayRequest) -> Unit = {},
    onReminderRequestHandled: (ReminderGroupRequest) -> Unit = {},
) {
    var periodStart by rememberSaveable { mutableLongStateOf(centeredWeekStart(day).toEpochDay()) }
    val previousFirst = LocalDate.ofEpochDay(periodStart)
    val first = if (day == today || day !in previousFirst..previousFirst.plusDays(6)) centeredWeekStart(day) else previousFirst
    LaunchedEffect(first) { periodStart = first.toEpochDay() }
    val days = calendarRows(ui, first, first.plusDays(6))
    var monthExpanded by rememberSaveable { mutableStateOf(false) }
    val monthDays = if (monthExpanded) {
        val month = java.time.YearMonth.from(day)
        val start = weekStart(month.atDay(1))
        val end = weekStart(month.atEndOfMonth()).plusDays(6)
        calendarRows(ui, start, end)
    } else emptyMap()
    val expanded by ui.app.completedExpanded.collectAsStateWithLifecycle(true)
    val rows = days[day.toEpochDay()].orEmpty()
    val haptic = LocalHapticFeedback.current
    val staged = remember(day) { mutableStateMapOf<String, Animatable<Float, AnimationVector1D>>() }
    val arrivingTaken = remember(day) { mutableStateMapOf<String, Animatable<Float, AnimationVector1D>>() }
    val arrivingPending = remember(day) { mutableStateMapOf<String, Animatable<Float, AnimationVector1D>>() }
    val motionScope = rememberCoroutineScope()

    fun reveal(ids: List<String>, rows: MutableMap<String, Animatable<Float, AnimationVector1D>>, from: Float = 0f) {
        if (ids.isEmpty() || from >= 1f) return
        val height = Animatable(from)
        ids.forEach { rows[it] = height }
        motionScope.launch {
            try {
                height.animateTo(1f, tween(200))
            } finally {
                ids.forEach { if (rows[it] === height) rows.remove(it) }
            }
        }
    }

    fun restoreRows(ids: List<String>) {
        ids.groupBy { staged[it]?.let { progress -> confirmationHeight(progress.value) } ?: 0f }.forEach { (height, restored) ->
            restored.forEach { arrivingTaken.remove(it); staged.remove(it) }
            reveal(restored, arrivingPending, from = height)
        }
    }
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
    val done = rows.filter { it.mark?.kind == MarkKind.TAKEN && it.event.id !in staged && it.event.id !in working && it.event.id !in arrivingPending }
    val missed = rows.filter { it.mark?.kind == MarkKind.SKIPPED }
    val pending = rows.filter { it.mark == null || it.event.id in staged || it.event.id in working || it.event.id in arrivingPending }
    val commitIntake: (List<Event>, Boolean) -> Unit = { events, earlyApproved ->
        val at = System.currentTimeMillis()
        val available = events.filter {
            it.canConfirmAt(at, earlyApproved) && it.id !in working && it.id !in staged
        }
        if (available.isNotEmpty()) {
            val ids = available.map { it.id }.toSet()
            working = working + ids
            val job = ui.mark(available, MarkKind.TAKEN, allowEarlyToday = earlyApproved, onUndo = ::restoreRows) { saved ->
                haptic.performHapticFeedback(HapticFeedbackType.Confirm)
                val elapsed = Animatable(0f)
                saved.forEach { arrivingPending.remove(it); staged[it] = elapsed }
                working = working - ids
                try {
                    elapsed.animateTo(ConfirmationEnd.toFloat(), tween(ConfirmationEnd, easing = LinearEasing))
                    reveal(saved.filter { staged[it] === elapsed }, arrivingTaken)
                } finally {
                    saved.forEach { if (staged[it] === elapsed) staged.remove(it) }
                }
            }
            ui.scope.launchSafely(job) { working = working - ids }
        }
    }

    val confirm: (List<Event>) -> Unit = { events ->
        ui.requestIntake(events, allowEarlyToday = true, onApproved = commitIntake)
    }
    val groups = pending.groupBy { it.event.minute }
    val loaded = day.toEpochDay() in days
    val allTaken = day == today && rows.isNotEmpty() && pending.isEmpty() && missed.isEmpty()
    val listState = rememberLazyListState()
    var highlighted by remember(day) { mutableStateOf<ReminderGroupRequest?>(null) }
    LaunchedEffect(highlighted) {
        if (highlighted != null) {
            delay(2800)
            highlighted = null
        }
    }
    LaunchedEffect(reminderRequest, day, loaded) {
        val request = reminderRequest ?: return@LaunchedEffect
        if (!loaded || request.group.day != day.toEpochDay()) return@LaunchedEffect
        val minute = request.group.minute
        val index = when {
            minute in groups -> 1 + groups.entries.takeWhile { it.key != minute }.sumOf { 1 + it.value.size }
            else -> {
                val afterPending = 1 + (if (allTaken) 1 else 0) + groups.values.sumOf { 1 + it.size }
                val missedIndex = missed.indexOfFirst { it.event.minute == minute }
                val doneIndex = done.indexOfFirst { it.event.minute == minute }
                when {
                    missedIndex >= 0 -> afterPending + 1 + missedIndex
                    doneIndex >= 0 -> afterPending + (if (missed.isEmpty()) 0 else 1 + missed.size) +
                        if (expanded) 1 + doneIndex else 0
                    else -> null
                }
            }
        }
        if (index != null) {
            snapshotFlow { listState.layoutInfo.totalItemsCount }.first { it > index }
            listState.scrollToItem(index)
            highlighted = request
        }
        onReminderRequestHandled(request)
    }

    val nextMinute = pending.asSequence()
        .filter { it.mark == null && it.event.id !in staged && it.status(clock) == EventStatus.SCHEDULED }
        .minByOrNull { it.event.timestamp() }?.event?.minute

    LazyColumn(
        Modifier.fillMaxSize(),
        state = listState,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 12.dp),
    ) {
        item("calendar") {
            CalendarCard(day, today, monthExpanded, clock, days + monthDays, onDay, first) { monthExpanded = it }
        }
        if (day <= today && meds.any { !it.archived }) {
            item("adhoc") {
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.End) {
                    FilledTonalButton(onClick = { adHoc = true }) {
                        Icon(Icons.Default.Add, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(5.dp))
                        Text(stringResource(R.string.adhoc_title))
                    }
                }
            }
        }
        if (day.toEpochDay() !in days) item("loading") { LinearProgressIndicator(Modifier.fillMaxWidth()) }
        if (day.toEpochDay() in days && rows.isEmpty()) {
            item("empty") {
                GroupCard(Modifier.padding(top = 8.dp)) {
                    EmptyState(stringResource(R.string.day_empty), stringResource(R.string.day_empty_body),
                        if (meds.none { !it.archived }) stringResource(R.string.add_first) else null, onAdd)
                }
            }
        }
        if (allTaken) {
            item("all-taken") {
                GroupCard(Modifier.padding(top = 12.dp)) {
                    Row(Modifier.padding(horizontal = 13.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Default.Check, null, Modifier.size(18.dp), tint = successInk())
                        Text(stringResource(R.string.all_taken_today), style = MaterialTheme.typography.titleSmall)
                    }
                }
            }
        }
        groups.forEach { (minute, group) ->
            item("time/$minute") {
                val available = group.filter { it.mark == null && it.event.id !in staged && it.event.id !in working }
                val next = minute == nextMinute
                val past = group.first().event.timestamp() <= clock
                val tint by animateColorAsState(
                    if (highlighted?.group?.minute == minute) MaterialTheme.colorScheme.primaryContainer
                    else androidx.compose.ui.graphics.Color.Transparent,
                    label = "reminder group header",
                )
                Row(
                    Modifier.shrinkWithConfirmation {
                        group.maxOf { staged[it.event.id]?.let { elapsed -> confirmationHeight(elapsed.value) }
                            ?: arrivingPending[it.event.id]?.value ?: 1f }
                    }
                        .fillMaxWidth().padding(top = 4.dp).background(tint, RoundedCornerShape(10.dp))
                        .padding(start = 3.dp, end = 2.dp).heightIn(min = 48.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(localTime(LocalTime.ofSecondOfDay(minute * 60L)),
                            style = MaterialTheme.typography.titleMedium,
                            color = if (next) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
                        if (next) Surface(shape = RoundedCornerShape(7.dp),
                            color = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer) {
                            Text(stringResource(R.string.next_group), Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                                style = MaterialTheme.typography.labelMedium)
                        } else if (past && available.isNotEmpty()) {
                            Text(stringResource(R.string.group_unconfirmed), style = MaterialTheme.typography.labelMedium,
                                color = warningInk())
                        }
                    }
                    if (available.size > 1 && group.first().event.canConfirmAt(clock, allowEarlyToday = true)) {
                        TextButton(onClick = { confirm(available.map { it.event }) }) {
                            Text(stringResource(R.string.confirm_all))
                        }
                    }
                }
            }
            group.forEachIndexed { index, row ->
                item(key = row.event.id) {
                    val confirming = staged[row.event.id]
                    val returning = arrivingPending[row.event.id]
                    val motion = if (confirming == null) Modifier.withHeightProgress(returning)
                        else Modifier.shrinkWithConfirmation { confirmationHeight(confirming.value) }
                    TodayEventRow(row, clock, motion,
                        first = index == 0, last = index == group.lastIndex, confirmation = confirming, restoring = returning != null,
                        highlight = highlighted?.group?.minute == minute,
                        enabled = confirming == null && row.event.id !in working, onClick = { detail = row.event.id },
                        onConfirm = if (row.mark == null && row.event.canConfirmAt(clock, allowEarlyToday = true) &&
                            row.event.id !in working && row.event.id !in staged) {
                            { confirm(listOf(row.event)) }
                        } else null)
                }
            }
        }
        if (missed.isNotEmpty()) {
            item("missed") { SectionLabel(stringResource(R.string.marked_missed), Modifier.padding(start = 3.dp, top = 14.dp, bottom = 8.dp)) }
            missed.forEachIndexed { index, row ->
                item(key = row.event.id) {
                    TodayEventRow(row, clock, Modifier, first = index == 0, last = index == missed.lastIndex,
                        showTime = true, completed = true, highlight = highlighted?.group?.minute == row.event.minute, onClick = { detail = row.event.id })
                }
            }
        }
        if (done.isNotEmpty()) {
            item("done") {
                val label = stringResource(if (day == today) R.string.taken_today else R.string.completed_count, done.size)
                Row(Modifier.fillMaxWidth().padding(start = 3.dp, top = 6.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(label, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, color = successInk())
                    IconButton(onClick = { ui.update { ui.app.setCompletedExpanded(!expanded) } },
                        modifier = Modifier.semantics { stateDescription = label }) {
                        Icon(if (expanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                            if (expanded) stringResource(R.string.collapse) else stringResource(R.string.expand))
                    }
                }
            }
            if (expanded) done.forEachIndexed { index, row ->
                item(key = row.event.id) {
                    TodayEventRow(row, clock, Modifier.withHeightProgress(arrivingTaken[row.event.id]),
                        first = index == 0, last = index == done.lastIndex,
                        showTime = true, completed = true, highlight = highlighted?.group?.minute == row.event.minute, onClick = { detail = row.event.id })
                }
            }
        }
    }
    rows.firstOrNull { it.event.id == detail }?.let { row ->
        EventDialog(row, clock, ui,
            onConfirm = { confirm(listOf(row.event)) },
            onUndo = { if (row.mark?.kind == MarkKind.TAKEN) restoreRows(listOf(row.event.id)) },
        ) { detail = null }
    }
    if (adHoc) AdHocIntakeSheet(meds, day, ui) { adHoc = false }
}

private fun kotlinx.coroutines.CoroutineScope.launchSafely(job: kotlinx.coroutines.Job, after: () -> Unit) =
    launch { job.join(); after() }

private const val ConfirmationHold = 1_600
private const val ConfirmationCollapse = 350
private const val ConfirmationEnd = ConfirmationHold + ConfirmationCollapse

private fun confirmationHeight(elapsed: Float): Float =
    1f - FastOutSlowInEasing.transform(((elapsed - ConfirmationHold) / ConfirmationCollapse).coerceIn(0f, 1f))

private fun Modifier.withHeightProgress(height: Animatable<Float, AnimationVector1D>?) =
    if (height == null) this else shrinkWithConfirmation { height.value }

// Keep each row inside its measured slot while its neighbors reflow. Lazy placement animation
// would retain the old screen position and could draw over those neighbors.
private fun Modifier.shrinkWithConfirmation(progress: () -> Float) =
    clipToBounds().layout { measurable, constraints ->
        val child = measurable.measure(constraints)
        layout(child.width, (child.height * progress()).roundToInt()) { child.placeRelative(0, 0) }
    }.graphicsLayer { alpha = progress() }

@Composable
private fun TodayEventRow(
    row: DayEntry, clock: Long, modifier: Modifier, first: Boolean, last: Boolean,
    confirmation: Animatable<Float, AnimationVector1D>? = null, restoring: Boolean = false, showTime: Boolean = false, completed: Boolean = false, enabled: Boolean = true,
    highlight: Boolean = false, onClick: () -> Unit, onConfirm: (() -> Unit)? = null,
) {
    val event = row.event
    val status = when {
        confirmation != null -> EventStatus.TAKEN
        restoring -> row.copy(mark = null).status(clock)
        else -> row.status(clock)
    }
    val statusLabel = stringResource(status.label)
    val taken = status == EventStatus.TAKEN
    val checkDrawn by remember(confirmation) { derivedStateOf { confirmation?.value?.let { it >= 360f } ?: true } }
    val muted = taken && checkDrawn
    val mutedText = MaterialTheme.colorScheme.onSurfaceVariant
    val top = if (first) 14.dp else 0.dp
    val bottom = if (last) 14.dp else 0.dp
    val nameColor by animateColorAsState(if (muted) mutedText else MaterialTheme.colorScheme.onSurface, tween(160), label = "confirmed name")
    val color by animateColorAsState(if (confirmation != null) successWash() else if (highlight) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface, tween(200), label = "confirmation")
    Surface(onClick = onClick, enabled = enabled, color = color,
        shape = RoundedCornerShape(topStart = top, topEnd = top, bottomStart = bottom, bottomEnd = bottom),
        modifier = modifier.fillMaxWidth().semantics { stateDescription = statusLabel }) {
        Column {
            if (!first) HorizontalDivider(Modifier.padding(horizontal = 12.dp), color = MaterialTheme.colorScheme.outlineVariant)
            val verticalPad = if (completed) 3.dp else 6.dp
            Row(Modifier.heightIn(min = if (completed) 48.dp else 62.dp)
                .padding(start = 11.dp, end = 4.dp, top = verticalPad, bottom = verticalPad),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                Box(Modifier.graphicsLayer { alpha = if (muted) .62f else 1f }) {
                    FormIcon(event.form, event.color, size = if (completed) 28 else 34, cornerRadius = 10.dp, iconShape = event.iconShape)
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(event.name, style = MaterialTheme.typography.titleSmall,
                        color = nameColor,
                        textDecoration = if (muted) TextDecoration.LineThrough else null)
                    if (event.isAdHoc) Text(stringResource(R.string.adhoc_badge),
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                    val time = if (showTime) localTime(event.dateTime.toLocalTime()) else null
                    val amount = stockAmount(event.form, event.quantity)
                    val summary = if (completed && time != null) "$time · $amount" else amount
                    Text(summary, style = MaterialTheme.typography.bodySmall, color = mutedText)
                    if (!completed) {
                        val med = row.medication
                        if (time != null || med?.stockEnabled == true) FlowRowCompat {
                            if (time != null) Text(time, style = MaterialTheme.typography.labelMedium, color = mutedText)
                            if (med?.stockEnabled == true) StockBadge(med)
                        }
                    }
                }
                if (onConfirm != null) {
                    val confirmLabel = stringResource(R.string.confirm_named, event.name)
                    IconButton(onClick = onConfirm, modifier = Modifier.semantics {
                        contentDescription = confirmLabel
                    }) {
                        Box(Modifier.size(22.dp).border(1.5.dp,
                            if (status == EventStatus.UNCONFIRMED) warningInk() else MaterialTheme.colorScheme.primary, CircleShape))
                    }
                } else {
                    Box(Modifier.width(48.dp).height(if (completed) 32.dp else 48.dp), contentAlignment = Alignment.Center) {
                        when (status) {
                            EventStatus.TAKEN -> ConfirmationMark(confirmation, Modifier.fillMaxSize())
                            EventStatus.SKIPPED -> Icon(Icons.Default.Close, null, Modifier.size(18.dp), tint = statusColor(status))
                            EventStatus.SCHEDULED, EventStatus.UNCONFIRMED -> Box(
                                Modifier.size(22.dp).border(1.5.dp, MaterialTheme.colorScheme.outline, CircleShape))
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun StockLabel(med: Medication?) {
    if (med == null) return
    val color = MaterialTheme.colorScheme.onSurfaceVariant
    if (!med.stockEnabled) {
        Text(stringResource(R.string.stock_off), style = MaterialTheme.typography.bodySmall, color = color)
    } else {
        val low = med.threshold?.let { med.stock <= it } == true
        Text(stringResource(if (low) R.string.stock_low else R.string.stock_value, formattedQuantity(med.stock)),
            style = MaterialTheme.typography.bodySmall, color = if (low) warningInk() else color)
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
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(event.name) },
        text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                Text(stockAmount(event.form, event.quantity))
                if (event.dosage.isNotBlank()) Text(event.dosage)
                if (event.isAdHoc) Text(stringResource(R.string.adhoc_badge),
                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                Text(stringResource(row.status(clock).label), color = statusColor(row.status(clock)))
                if (!event.isAdHoc) {
                    SectionLabel(stringResource(R.string.planned_time))
                    Text("${localDate(planned.toLocalDate())} · ${localTime(planned.toLocalTime())}")
                }
                if (actual != null) {
                    SectionLabel(stringResource(if (event.isAdHoc) R.string.adhoc_time else R.string.actual_time))
                    Text("${localDate(actual.toLocalDate())} · ${localTime(actual.toLocalTime())}")
                    OutlinedButton(onClick = {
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
                    OutlinedButton(onClick = {
                        ui.mark(listOf(event), MarkKind.SKIPPED)
                        onClose()
                    }) { Text(stringResource(R.string.mark_skipped)) }
                }
                if (mark != null) {
                    OutlinedButton(onClick = { ui.undo(listOf(event.id), onUndo); onClose() }) {
                        Text(stringResource(R.string.remove_mark))
                    }
                }
            }
        },
        confirmButton = {
            if (mark == null && event.canConfirmAt(clock, allowEarlyToday = onConfirm != null)) TextButton(onClick = {
                if (onConfirm != null) onConfirm()
                else ui.requestIntake(listOf(event)) { approved, _ ->
                    ui.mark(approved, MarkKind.TAKEN) { haptic.performHapticFeedback(HapticFeedbackType.Confirm) }
                }
                onClose()
            }) { Text(stringResource(R.string.confirm)) }
        },
        dismissButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.close)) } },
    )
}
