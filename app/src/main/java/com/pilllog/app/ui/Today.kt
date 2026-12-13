package com.pilllog.app.ui

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.VibrationEffect
import android.os.Vibrator
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pilllog.app.R
import com.pilllog.app.TodayRequest
import com.pilllog.app.data.*
import com.pilllog.app.reminder.ReminderGroupRequest
import java.time.LocalDate
import java.time.LocalTime
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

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
    header: ForestActions,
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
    val snowEnabled by ui.app.seasonalSnow.enabled.collectAsStateWithLifecycle(false)
    val appContext = LocalContext.current
    var snowSinceMs by remember { mutableStateOf(0L) }
    var resumed by remember { mutableStateOf(true) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { resumed = true }
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { resumed = false }
    DisposableEffect(snowEnabled, resumed) {
        if (!snowEnabled || !resumed) {
            onDispose { }
        } else {
            val manager = appContext.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
            val sensor = manager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
            val vibrator = appContext.getSystemService(Vibrator::class.java)
            var lastShake = 0L
            var gravityX = 0f
            var gravityY = 0f
            var gravityZ = 9.8f
            var primed = false
            val listener = object : SensorEventListener {
                override fun onSensorChanged(event: SensorEvent) {
                    val now = System.currentTimeMillis()
                    val x = event.values[0]
                    val y = event.values[1]
                    val z = event.values[2]
                    if (!primed) {
                        gravityX = x
                        gravityY = y
                        gravityZ = z
                        primed = true
                        return
                    }
                    // Low-pass gravity, then the linear part left over by a shake.
                    gravityX = gravityX * .8f + x * .2f
                    gravityY = gravityY * .8f + y * .2f
                    gravityZ = gravityZ * .8f + z * .2f
                    val lx = x - gravityX
                    val ly = y - gravityY
                    val lz = z - gravityZ
                    val linear = kotlin.math.sqrt((lx * lx + ly * ly + lz * lz).toDouble()).toFloat()
                    if (linear > 7f && now - lastShake > 900) {
                        lastShake = now
                        snowSinceMs = now
                        vibrator?.vibrate(VibrationEffect.createOneShot(120, VibrationEffect.DEFAULT_AMPLITUDE))
                    }
                }

                override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
            }
            if (manager != null && sensor != null) {
                manager.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_GAME)
            }
            onDispose { manager?.unregisterListener(listener) }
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
    val statusInset = WindowInsets.statusBars.getTop(LocalDensity.current)
    LaunchedEffect(reminderRequest, day, loaded) {
        val request = reminderRequest ?: return@LaunchedEffect
        if (!loaded || request.group.day != day.toEpochDay()) return@LaunchedEffect
        val minute = request.group.minute
        if (minute in groups) {
            // Calendar and schedule are the only items before the individual event rows.
            val index = 2 + groups.filterKeys { it < minute }.values.sumOf { it.size }
            snapshotFlow { listState.layoutInfo.totalItemsCount }.first { it > index }
            listState.scrollToItem(index, -statusInset)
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

    val forest = LocalForest.current
    ForestList(state = listState, spacing = 0.dp,
        snowBurstMs = if (snowEnabled && animationsEnabled()) snowSinceMs else -1L) {
        item("calendar") {
            val landscape = !monthExpanded && !largeText()
            Box(Modifier.fillMaxWidth()) {
                if (landscape) ForestBackdrop(Modifier.matchParentSize(), tall = true, level = dayLevel)
                Column {
                    ForestTitle(if (day == today) stringResource(R.string.today) else compactDateLabel(day, today), header,
                        if (day == today) fullDateLabel(day) else null,
                        onToday = if (day == today) null else { { onDay(today) } })
                    Spacer(Modifier.height(16.dp))
                    CalendarCard(day, today, monthExpanded, clock, days + monthDays, onDay, first,
                        onExpand = { monthExpanded = it }, landscape = landscape)
                    if (!landscape) CalendarHandle(monthExpanded) { monthExpanded = it }
                    Box {
                        if (rows.isNotEmpty()) ForestDayProgress(takenCount, rows.size, dayLevel, landscape)
                        else if (landscape) Spacer(Modifier.fillMaxWidth().height(148.dp))
                        if (landscape) CalendarHandle(false) { monthExpanded = it }
                    }
                }
            }
        }
        if (day.toEpochDay() !in days) item("loading") {
            LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 16.dp))
        }
        if (day.toEpochDay() in days && rows.isEmpty()) {
            item("empty") {
                GroupCard(Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp)) {
                    EmptyState(stringResource(R.string.day_empty), stringResource(R.string.day_empty_body),
                        when {
                            showAdHoc -> stringResource(R.string.adhoc_title)
                            meds.none { !it.archived } -> stringResource(R.string.add_first)
                            else -> null
                        }, if (showAdHoc) { { adHoc = true } } else onAdd)
                }
            }
        }
        if (rows.isNotEmpty()) item("schedule") {
            Column(Modifier.padding(horizontal = 21.dp, vertical = 5.dp)) {
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.schedule), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                    if (showAdHoc) IconButton(onClick = { adHoc = true }) {
                        Icon(Icons.Default.Add, stringResource(R.string.adhoc_title), tint = forest.colors.primary)
                    }
                    Text(rows.size.toString(), Modifier.background(forest.colors.primary.copy(.10f), CircleShape)
                        .padding(horizontal = 11.dp, vertical = 4.dp),
                        style = MaterialTheme.typography.labelMedium, color = forest.colors.primary)
                }
                if (confirmAllEvents.size > 1) {
                    FilledTonalButton(onClick = { confirm(confirmAllEvents) }, modifier = Modifier.align(Alignment.End)) {
                        Text(stringResource(R.string.confirm_all))
                    }
                }
            }
        }
        groups.forEach { (minute, group) ->
            group.forEach { row ->
                item(key = row.event.id) {
                    val id = row.event.id
                    TodayEventRow(row, clock,
                        next = minute == nextMinute && row.mark == null,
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
            Text(stringResource(R.string.all_taken_today), Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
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
        val segments = total.coerceIn(1, 20)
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
private fun TodayEventRow(
    row: DayEntry, clock: Long, enabled: Boolean,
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
    val colors = forest.colors
    val focus = status == EventStatus.UNCONFIRMED || highlight
    val start = when {
        highlight -> colors.primaryContainer
        focus -> lerp(colors.surface, colors.primary, .095f)
        else -> colors.surface
    }
    val border = if (focus && !forest.clearBorders) BorderStroke(forest.stroke, colors.primary.copy(.42f)) else forest.border
    val time = localTime(LocalTime.ofSecondOfDay(event.minute * 60L))
    Surface(onClick = onClick, enabled = enabled, color = colors.surface, border = border,
        shape = MaterialTheme.shapes.large,
        modifier = Modifier.fillMaxWidth().padding(horizontal = forest.gutter).padding(bottom = 10.dp)
            .then(if (focus) Modifier.shadow(forest.elevation, MaterialTheme.shapes.large,
                spotColor = colors.primary.copy(.28f)) else Modifier)) {
        BoxWithConstraints(Modifier.background(Brush.horizontalGradient(listOf(start, colors.surface)))
            .padding(horizontal = 13.dp)) {
            val big = largeText() || maxWidth < 320.dp || LocalDensity.current.fontScale > 1.1f && maxWidth < 365.dp
            val below = big && maxWidth < 340.dp
            val action: @Composable () -> Unit = {
                if (status != EventStatus.SKIPPED) IntakeAction(event, status,
                    enabled && (status == EventStatus.TAKEN || event.canConfirmAt(clock, allowEarlyToday = true)),
                    if (status == EventStatus.TAKEN) onUndo else onConfirm)
            }
            Column(Modifier.fillMaxWidth()) {
                Row(Modifier.fillMaxWidth().heightIn(min = 92.dp).padding(vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!big) FormIcon(event.form, event.color, 44, iconShape = event.iconShape)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        if (big) Text(time, style = MaterialTheme.typography.labelLarge, color = colors.primary)
                        Text(event.name, style = MaterialTheme.typography.titleMedium)
                        if (event.isAdHoc) Text(stringResource(R.string.adhoc_badge),
                            style = MaterialTheme.typography.labelSmall, color = colors.primary)
                        Text(displayAmount(event.form, event.quantity), style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant)
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            val icon = Modifier.size(15.dp)
                            when (status) {
                                EventStatus.TAKEN -> Icon(Icons.Default.Check, null, icon, tint)
                                EventStatus.SKIPPED -> Icon(Icons.Default.Close, null, icon, tint)
                                EventStatus.UNCONFIRMED -> Icon(Icons.Default.Warning, null, icon, tint)
                                EventStatus.SCHEDULED -> Canvas(icon) {
                                    val stroke = 1.6.dp.toPx()
                                    drawCircle(tint, center.x - stroke, style = Stroke(stroke))
                                    drawLine(tint, center, center - Offset(0f, center.y * .55f), stroke)
                                    drawLine(tint, center, center + Offset(center.x * .4f, center.y * .2f), stroke)
                                }
                            }
                            Text(statusLabel, style = MaterialTheme.typography.labelMedium, color = tint)
                        }
                        if (next) Text(stringResource(R.string.next_group),
                            Modifier.background(colors.primaryContainer, RoundedCornerShape(10.dp))
                                .padding(horizontal = 7.dp, vertical = 3.dp),
                            style = MaterialTheme.typography.labelMedium, color = colors.onPrimaryContainer)
                        row.medication?.takeIf { it.stockEnabled }?.let { StockBadge(it) }
                    }
                    if (!big) Text(time, style = MaterialTheme.typography.labelLarge,
                        color = if (focus) colors.primary else colors.onSurfaceVariant)
                    if (!below) Box(Modifier.width(if (big) 142.dp else 88.dp)) { action() }
                }
                if (below && status != EventStatus.SKIPPED) Box(Modifier.padding(bottom = 8.dp)) { action() }
            }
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
    Column(Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(RoundedCornerShape(12.dp))
        .semantics { contentDescription = description }
        .clickable(source, null, enabled = enabled, role = Role.Button, onClick = action)
        .graphicsLayer { scaleX = scale; scaleY = scale },
        verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        if (!undo) Box(Modifier.size(26.dp).border(if (LocalForest.current.clearBorders) 3.dp else 2.dp, if (enabled) tint else MaterialTheme.colorScheme.outline, CircleShape))
        if (undo) Canvas(Modifier.size(26.dp)) {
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
        if (status != EventStatus.SCHEDULED || largeText() && enabled) {
            Text(stringResource(if (undo) R.string.undo else R.string.today_take),
                style = MaterialTheme.typography.labelMedium, color = tint, textAlign = TextAlign.Center)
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
        containerColor = MaterialTheme.colorScheme.surface,
        shape = MaterialTheme.shapes.large,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (!largeText()) FormIcon(event.form, event.color, 48, iconShape = event.iconShape)
                Text(event.name, style = MaterialTheme.typography.titleLarge)
            }
        },
        text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(9.dp)) {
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
            if (mark == null && event.canConfirmAt(clock, allowEarlyToday = onConfirm != null)) Button(onClick = {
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
