package com.pilllog.app.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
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
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.pilllog.app.R
import com.pilllog.app.TodayRequest
import com.pilllog.app.data.*
import com.pilllog.app.reminder.ReminderGroupRequest
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalTime

// Stable sort preserves the user's medication order within the same minute.
internal fun todayGroups(rows: List<DayEntry>) =
    rows.groupBy { it.event.minute }.toSortedMap()

@Composable
fun TodayScreen(
    ui: UiActions, day: LocalDate, today: LocalDate, clock: Long, meds: List<Medication>,
    onDay: (LocalDate) -> Unit, onAdd: () -> Unit, reminderRequest: ReminderGroupRequest? = null,
    todayRequest: TodayRequest? = null,
    onTodayRequestHandled: (TodayRequest) -> Unit = {},
    onReminderRequestHandled: (ReminderGroupRequest) -> Unit = {},
    onSettings: () -> Unit = {},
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
    val rows = days[day.toEpochDay()].orEmpty()
    val haptic = LocalHapticFeedback.current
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
            val job = ui.mark(available, MarkKind.TAKEN, allowEarlyToday = earlyApproved) {
                haptic.performHapticFeedback(HapticFeedbackType.Confirm)
            }
            ui.scope.launchSafely(job) { working = working - ids }
        }
    }

    val confirm: (List<Event>) -> Unit = { events ->
        ui.requestIntake(events, allowEarlyToday = true, onApproved = commitIntake)
    }
    val groups = remember(rows) { todayGroups(rows) }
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
    LaunchedEffect(reminderRequest, day, loaded, showAdHoc) {
        val request = reminderRequest ?: return@LaunchedEffect
        if (!loaded || request.group.day != day.toEpochDay()) return@LaunchedEffect
        val minute = request.group.minute
        if (minute in groups) {
            val index = (if (showAdHoc) 2 else 1) + groups.filterKeys { it < minute }.values.sumOf { 1 + it.size }
            snapshotFlow { listState.layoutInfo.totalItemsCount }.first { it > index }
            listState.scrollToItem(index)
            highlighted = request
        }
        onReminderRequestHandled(request)
    }

    val nextMinute = rows.asSequence()
        .filter { it.status(clock) == EventStatus.SCHEDULED }
        .minByOrNull { it.event.timestamp() }?.event?.minute
    val confirmAllEvents = groups.entries.firstOrNull { (_, group) ->
        val available = group.filter { it.mark == null && it.event.id !in working }
        available.size > 1 && group.first().event.canConfirmAt(clock, allowEarlyToday = true)
    }?.value?.filter { it.mark == null && it.event.id !in working }?.map { it.event }.orEmpty()

    LazyColumn(
        Modifier.fillMaxSize(),
        state = listState,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 12.dp),
    ) {
        item("calendar") {
            val showLandscape = !monthExpanded && LocalDensity.current.fontScale <= 1.6f
            Box(Modifier.fillMaxWidth()) {
                if (showLandscape) {
                    ForestLandscape(
                        Modifier.fillMaxWidth().height(304.dp).align(Alignment.TopCenter)
                            .clip(RoundedCornerShape(bottomStart = 28.dp, bottomEnd = 28.dp)),
                        level = dayLevel,
                        animate = animationsEnabled() && !LocalForest.current.high,
                    )
                }
                Column(Modifier.fillMaxWidth().statusBarsPadding().padding(top = 6.dp)) {
                    Row(Modifier.fillMaxWidth().padding(start = 19.dp, end = 10.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(R.string.today),
                                style = MaterialTheme.typography.headlineMedium.copy(
                                    fontWeight = androidx.compose.ui.text.font.FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onBackground)
                            Text(compactDateLabel(day, today), style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (day != today) IconButton(onClick = { onDay(today) }) {
                            Icon(Icons.Default.DateRange, stringResource(R.string.return_to_today),
                                tint = MaterialTheme.colorScheme.onBackground)
                        }
                        IconButton(onClick = onSettings) {
                            Icon(Icons.Default.Settings, stringResource(R.string.settings),
                                tint = MaterialTheme.colorScheme.onBackground)
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    CalendarCard(day, today, monthExpanded, clock, days + monthDays, onDay, first,
                        onExpand = { monthExpanded = it }, landscape = showLandscape)
                    if (showLandscape && rows.isNotEmpty()) ForestDayProgress(takenCount, rows.size, dayLevel)
                }
            }
        }
        if (showAdHoc) {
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
        if (rows.isNotEmpty()) item("schedule") {
            Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 14.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.schedule), Modifier.weight(1f),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                if (confirmAllEvents.size > 1) {
                    TextButton(onClick = { confirm(confirmAllEvents) }) {
                        Text(stringResource(R.string.confirm_all))
                    }
                }
                Surface(shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer) {
                    Text(rows.size.toString(), Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                        style = MaterialTheme.typography.labelLarge)
                }
            }
        }
        groups.forEach { (minute, group) ->
            group.forEachIndexed { index, row ->
                item(key = row.event.id) {
                    val id = row.event.id
                    TodayEventRow(row, clock, first = index == 0, last = index == group.lastIndex,
                        next = minute == nextMinute,
                        highlight = highlighted?.group?.minute == minute,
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
            Text(stringResource(R.string.all_taken_today), Modifier.padding(12.dp),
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

@Composable
private fun ForestDayProgress(taken: Int, total: Int, level: Float) {
    val forest = LocalForest.current
    val motion = animationsEnabled()
    val animatedLevel by animateFloatAsState(level,
        if (motion) spring(.8f, 380f) else snap(), label = "day progress")
    val shadow = forest.tint(Color(if (forest.dark) 0xFF0A2B29 else 0xFF0D372E))
    val track = forest.tint(Color(0xFFAAE8BF))
    val trackEnd = forest.tint(Color(0xFFFFE09E))
    Column(
        Modifier.fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color.Transparent, shadow.copy(.96f))))
            .padding(start = 23.dp, end = 23.dp, top = 24.dp, bottom = 16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.today_progress, taken, total),
                Modifier.weight(1f), style = MaterialTheme.typography.titleMedium,
                color = Color.White, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
            Text("${(animatedLevel * 100).toInt()}%", style = MaterialTheme.typography.titleSmall,
                color = Color.White, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            repeat(5) { i ->
                Box(Modifier.weight(1f).height(7.dp).clip(CircleShape).background(Color.White.copy(.27f))) {
                    Box(Modifier.fillMaxWidth((animatedLevel * 5 - i).coerceIn(0f, 1f)).height(7.dp)
                        .background(Brush.horizontalGradient(listOf(track, trackEnd))))
                }
            }
        }
    }
}

@Composable
private fun TodayEventRow(
    row: DayEntry, clock: Long, first: Boolean, last: Boolean, enabled: Boolean,
    highlight: Boolean, onClick: () -> Unit, onConfirm: () -> Unit, onUndo: () -> Unit,
    next: Boolean = false,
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
    val tint = statusColor(status)
    val color = when {
        highlight -> MaterialTheme.colorScheme.primaryContainer
        status == EventStatus.TAKEN -> successWash()
        else -> MaterialTheme.colorScheme.surface
    }
    Surface(onClick = onClick, enabled = enabled, color = color, border = forest.border,
        shape = RoundedCornerShape(22.dp), shadowElevation = 2.dp,
        modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp)) {
            Row(Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (LocalDensity.current.fontScale <= 1.3f) {
                    FormIcon(event.form, event.color, size = 44, cornerRadius = 13.dp, iconShape = event.iconShape)
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(event.name, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                    if (event.isAdHoc) Text(stringResource(R.string.adhoc_badge),
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                    Text(stockAmount(event.form, event.quantity), style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        val icon = Modifier.size(17.dp)
                        when (status) {
                            EventStatus.TAKEN -> Icon(Icons.Default.Check, null, icon, tint)
                            EventStatus.SKIPPED -> Icon(Icons.Default.Close, null, icon, tint)
                            EventStatus.UNCONFIRMED -> Icon(Icons.Default.Warning, null, icon, tint)
                            EventStatus.SCHEDULED -> Canvas(icon) {
                                val stroke = 1.7.dp.toPx()
                                drawCircle(tint, center.x - stroke, style = Stroke(stroke))
                                drawLine(tint, center, center - Offset(0f, center.y * .55f), stroke)
                                drawLine(tint, center, center + Offset(center.x * .4f, center.y * .2f), stroke)
                            }
                        }
                        Text(statusLabel, style = MaterialTheme.typography.labelLarge, color = tint)
                    }
                    if (next) Surface(shape = RoundedCornerShape(7.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer) {
                        Text(stringResource(R.string.next_group), Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                            style = MaterialTheme.typography.labelMedium)
                    }
                    row.medication?.takeIf { it.stockEnabled }?.let { StockBadge(it) }
                }
                if (LocalDensity.current.fontScale <= 1.3f) {
                    Text(localTime(LocalTime.ofSecondOfDay(event.minute * 60L)),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (status != EventStatus.SKIPPED) IntakeAction(event, status,
                    enabled && (status == EventStatus.TAKEN || event.canConfirmAt(clock, allowEarlyToday = true)),
                    if (status == EventStatus.TAKEN) onUndo else onConfirm)
            }
    }
}

@Composable
private fun IntakeAction(event: Event, status: EventStatus, enabled: Boolean, action: () -> Unit) {
    val undo = status == EventStatus.TAKEN
    val description = stringResource(if (undo) R.string.undo_named else R.string.confirm_named, event.name)
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val motion = animationsEnabled()
    val scale by animateFloatAsState(if (pressed && motion) .88f else 1f,
        if (motion) spring(.72f, 500f) else snap(), label = "intake press")
    val tint = if (status == EventStatus.UNCONFIRMED) warningInk() else MaterialTheme.colorScheme.primary
    val width = 86.dp * LocalDensity.current.fontScale.coerceIn(1f, 1.75f)
    Column(Modifier.width(width).heightIn(min = LocalForest.current.target)
        .semantics { contentDescription = description }
        .clickable(source, null, enabled = enabled, role = Role.Button, onClick = action)
        .graphicsLayer { scaleX = scale; scaleY = scale },
        verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        if (!undo) Box(Modifier.size(24.dp).border(2.dp, if (enabled) tint else MaterialTheme.colorScheme.outline, CircleShape))
        if (undo) Canvas(Modifier.size(24.dp)) {
            val u = size.width / 22f
            val arrow = Path().apply {
                moveTo(3 * u, 8 * u)
                lineTo(12 * u, 8 * u)
                cubicTo(21 * u, 8 * u, 21 * u, 19 * u, 12 * u, 19 * u)
                lineTo(9 * u, 19 * u)
                moveTo(8 * u, 3 * u)
                lineTo(3 * u, 8 * u)
                lineTo(8 * u, 13 * u)
            }
            drawPath(arrow, tint, style = Stroke(2 * u, cap = StrokeCap.Round))
        }
        if (status != EventStatus.SCHEDULED) {
            Text(stringResource(if (undo) R.string.undo else R.string.today_take),
                style = MaterialTheme.typography.labelLarge, color = tint)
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
