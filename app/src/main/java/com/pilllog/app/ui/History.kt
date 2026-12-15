package com.pilllog.app.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.pilllog.app.R
import com.pilllog.app.data.*
import kotlin.math.roundToInt
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter

@Composable
fun HistoryScreen(
    ui: UiActions, day: LocalDate, today: LocalDate, clock: Long, medications: List<Medication>,
    schedules: Map<String, Schedule>, prefs: HistoryPreferences?, filter: String?,
    journal: Boolean, onJournal: (Boolean) -> Unit,
    onFilter: (String?) -> Unit, onDay: (LocalDate) -> Unit, onSettings: () -> Unit,
    onOpen: (Medication, LocalDate) -> Unit, header: ForestActions, onToday: (() -> Unit)?,
) {
    val first = today.minusDays(6)
    val days = if (!journal) calendarRows(ui, first, today) else emptyMap()
    val entries = remember(days) { days.values.flatten() }
    val byMedication = remember(entries) { entries.groupBy { it.event.medicationId } }
    val activity = remember(byMedication) { byMedication.mapValues { (_, entries) -> entries.count { it.mark != null } } }
    val cards = prefs?.ordered(
        medications.filter { prefs.shows(it, schedules[it.id], today.toEpochDay()) }, activity, locale(),
    ).orEmpty()
    val forest = LocalForest.current
    val heading: @Composable () -> Unit = {
        if (forest.paper) Column {
            ForestTitle(stringResource(R.string.history), header, onToday = onToday, page = "02")
            Box(Modifier.padding(horizontal = forest.gutter).padding(top = 12.dp)) {
                PaperTabs(listOf(R.string.history_cards, R.string.journal), if (journal) 1 else 0) { onJournal(it == 1) }
            }
        } else Box(Modifier.fillMaxWidth()) {
            if (!largeText()) ForestBackdrop(Modifier.matchParentSize(), tall = false)
            Column {
                ForestTitle(stringResource(R.string.history), header, onToday = onToday)
                Spacer(Modifier.height(if (largeText()) 12.dp else 82.dp))
                GroupCard(Modifier.padding(horizontal = forest.gutter).padding(bottom = 14.dp)) {
                    Row(Modifier.fillMaxWidth().padding(5.dp).selectableGroup(),
                        verticalAlignment = Alignment.CenterVertically) {
                        listOf(R.string.history_cards, R.string.journal).forEachIndexed { index, title ->
                            val active = journal == (index == 1)
                            Box(Modifier.weight(1f).clip(RoundedCornerShape(16.dp))
                                .background(if (active) MaterialTheme.colorScheme.primary else Color.Transparent)
                                .selectable(active, role = Role.Tab) { onJournal(index == 1) }
                                .heightIn(min = LocalForest.current.target).padding(5.dp),
                                contentAlignment = Alignment.Center) {
                                Text(stringResource(title), style = MaterialTheme.typography.titleSmall,
                                    textAlign = TextAlign.Center,
                                    color = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface)
                            }
                        }
                    }
                }
            }
        }
    }
    if (journal) HistoryJournal(ui, day, clock, medications, filter, onFilter, onDay, heading)
    else ForestList {
        item("header") { heading() }
        if (days.isEmpty() || prefs == null) item("loading") { LinearProgressIndicator(Modifier.fillMaxWidth()) }
        else {
            item("week-summary") {
                if (forest.paper) PaperWeekSummary(entries, first, today, clock)
                else WeekSummaryCard(entries)
            }
            if (cards.isEmpty()) item("empty") {
                GroupCard(Modifier.padding(horizontal = forest.gutter)) { EmptyState(stringResource(R.string.history_no_cards)) }
            }
            items(cards, key = { it.id }) { med ->
                Box(Modifier.padding(horizontal = forest.gutter)) {
                    MedicationWeek(med, schedules[med.id], prefs, first, today, clock, byMedication[med.id].orEmpty(),
                        onOpen = { onOpen(med, today) }, onDay = { onOpen(med, it) })
                }
            }
        }
        item("settings") {
            Row(Modifier.fillMaxWidth().padding(horizontal = forest.gutter), horizontalArrangement = Arrangement.End) {
                TextButton(onSettings, enabled = prefs != null) { Text(stringResource(R.string.history_configure)) }
            }
        }
    }
}

@Composable
fun MedicationHistoryScreen(
    ui: UiActions, med: Medication, schedule: Schedule?, prefs: HistoryPreferences,
    initialDay: LocalDate, today: LocalDate, clock: Long,
) {
    var selected by rememberSaveable { mutableLongStateOf(initialDay.toEpochDay()) }
    var monthAnchor by rememberSaveable { mutableLongStateOf(initialDay.toEpochDay()) }
    var details by rememberSaveable { mutableStateOf<String?>(null) }
    val day = LocalDate.ofEpochDay(selected)
    val monthDay = LocalDate.ofEpochDay(monthAnchor)
    val recent = calendarRows(ui, today.minusDays(6), today)
    val month = YearMonth.from(monthDay)
    val rows = calendarRows(ui, month.atDay(1), month.atEndOfMonth())
    val selectedRows = recent[selected].orEmpty().filter { it.event.medicationId == med.id }
    val journal = rows.mapValues { (_, values) ->
        values.filter { it.event.medicationId == med.id && it.status(clock) != EventStatus.SCHEDULED }
    }
    val title = monthLabel(monthDay)
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp, 5.dp, 16.dp, 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item("recent") {
            MedicationWeek(med, schedule, prefs, today.minusDays(6), today, clock,
                recent.values.flatten().filter { it.event.medicationId == med.id }, selected = day) {
                selected = it.toEpochDay()
                monthAnchor = selected
            }
        }
        item("day-title") { HistoryDateHeader(localDate(day)) }
        if (recent.isEmpty()) item("loading") { LinearProgressIndicator(Modifier.fillMaxWidth()) }
        else if (selectedRows.isEmpty()) item("empty") { GroupCard { EmptyState(stringResource(R.string.journal_empty)) } }
        else item("day") { HistoryDayCard(selectedRows, clock) { details = it } }
        item("journal-title") { HistoryDateHeader(stringResource(R.string.journal)) }
        item("period") {
            GroupCard { HistoryPeriod(title, monthDay.minusMonths(1), monthDay.plusMonths(1)) { monthAnchor = it.toEpochDay() } }
        }
        journalItems(journal, rows.isNotEmpty(), clock) { details = it }
    }
    (selectedRows.asSequence() + journal.values.asSequence().flatten()).firstOrNull { it.event.id == details }?.let {
        EventDialog(it, clock, ui) { details = null }
    }
}

@Composable
private fun HistoryJournal(
    ui: UiActions, day: LocalDate, clock: Long, meds: List<Medication>,
    filter: String?, onFilter: (String?) -> Unit, onDay: (LocalDate) -> Unit, heading: @Composable () -> Unit,
) {
    var status by rememberSaveable { mutableStateOf<EventStatus?>(null) }
    var choosing by remember { mutableStateOf(false) }
    var choosingStatus by remember { mutableStateOf(false) }
    var details by remember(day) { mutableStateOf<String?>(null) }
    val month = YearMonth.from(day)
    val rows = calendarRows(ui, month.atDay(1), month.atEndOfMonth())
    val filtered = rows.mapValues { (_, entries) -> entries.filter {
        (filter == null || it.event.medicationId == filter) &&
            (status?.let { selected -> it.status(clock) == selected } ?: (it.status(clock) != EventStatus.SCHEDULED))
    } }
    val title = monthLabel(day)
    val forest = LocalForest.current
    ForestList {
        item("header") { heading() }
        item("filters") {
            GroupCard(Modifier.padding(horizontal = forest.gutter)) {
                SettingRow(meds.firstOrNull { it.id == filter }?.name ?: stringResource(R.string.all_medications),
                    enabled = meds.isNotEmpty()) { choosing = true }
                RowDivider()
                SettingRow(status?.let { stringResource(it.label) } ?: stringResource(R.string.history_past)) {
                    choosingStatus = true
                }
            }
        }
        item("period") {
            GroupCard(Modifier.padding(horizontal = forest.gutter)) { HistoryPeriod(title, day.minusMonths(1), day.plusMonths(1), onDay) }
        }
        journalItems(filtered, rows.isNotEmpty(), clock, Modifier.padding(horizontal = forest.gutter)) { details = it }
    }
    if (choosing) ChoiceDialog(stringResource(R.string.medications), listOf<String?>(null) + meds.map { it.id }, filter,
        { id -> meds.firstOrNull { it.id == id }?.name ?: stringResource(R.string.all_medications) },
        { choosing = false }, onFilter)
    if (choosingStatus) ChoiceDialog(stringResource(R.string.history_status), listOf<EventStatus?>(null) + EventStatus.entries,
        status, { it?.let { value -> stringResource(value.label) } ?: stringResource(R.string.history_past) },
        { choosingStatus = false }) { status = it }
    filtered.values.asSequence().flatten().firstOrNull { it.event.id == details }?.let { EventDialog(it, clock, ui) { details = null } }
}

private fun androidx.compose.foundation.lazy.LazyListScope.journalItems(
    rows: Map<Long, List<DayEntry>>, loaded: Boolean, clock: Long, modifier: Modifier = Modifier, open: (String) -> Unit,
) {
    val days = rows.entries.filter { it.value.isNotEmpty() }.sortedByDescending { it.key }
    if (!loaded) item("journal-loading") { LinearProgressIndicator(Modifier.fillMaxWidth()) }
    else if (days.isEmpty()) item("journal-empty") { GroupCard(modifier) { EmptyState(stringResource(R.string.journal_period_empty)) } }
    days.forEach { (date, events) ->
        item("date/$date") { Box(modifier) { HistoryDateHeader(localDate(LocalDate.ofEpochDay(date))) } }
        item("events/$date") { Box(modifier) { HistoryDayCard(events.asReversed(), clock, open) } }
    }
}

@Composable
private fun monthLabel(day: LocalDate): String {
    val locale = locale()
    return day.format(DateTimeFormatter.ofPattern("LLLL yyyy", locale)).replaceFirstChar { it.titlecase(locale) }
}

@Composable
private fun HistoryPeriod(title: String, previous: LocalDate, next: LocalDate, onDay: (LocalDate) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = { onDay(previous) }, enabled = previous.year >= 1900) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, stringResource(R.string.previous))
        }
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        IconButton(onClick = { onDay(next) }, enabled = next.year <= 9999) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, stringResource(R.string.next))
        }
    }
}

@Composable
private fun HistoryDateHeader(title: String) {
    if (LocalForest.current.paper) Column {
        Text(title, style = MaterialTheme.typography.headlineSmall)
        HorizontalDivider(Modifier.padding(top = 6.dp), LocalForest.current.stroke, MaterialTheme.colorScheme.onBackground)
    } else SectionLabel(title, Modifier.padding(start = 4.dp))
}

@Composable
private fun WeekRing(level: Float, modifier: Modifier = Modifier) {
    val motion = animationsEnabled()
    val animated by animateFloatAsState(level.coerceIn(0f, 1f),
        if (motion) spring(.8f, 380f) else snap(), label = "week ring")
    val accent = MaterialTheme.colorScheme.primary
    val warm = if (LocalForest.current.high) accent else LocalForest.current.trackEnd
    val track = MaterialTheme.colorScheme.surfaceContainerHigh
    Canvas(modifier) {
        val stroke = 13.dp.toPx()
        val inset = stroke / 2
        val arcSize = Size(size.width - stroke, size.height - stroke)
        drawArc(color = track, startAngle = 0f, sweepAngle = 360f,
            useCenter = false, topLeft = Offset(inset, inset), size = arcSize, style = Stroke(stroke))
        if (animated > 0f) {
            drawArc(brush = Brush.linearGradient(listOf(accent, warm)), startAngle = -90f,
                sweepAngle = 360f * animated, useCenter = false,
                topLeft = Offset(inset, inset), size = arcSize,
                style = Stroke(stroke, cap = StrokeCap.Round))
        }
    }
}

@Composable
private fun WeekSummaryCard(entries: List<DayEntry>) {
    val taken = entries.count { it.mark?.kind == MarkKind.TAKEN }
    val total = entries.size
    val level = if (total == 0) 0f else taken.toFloat() / total
    val percent = (level * 100).roundToInt()
    val forest = LocalForest.current
    GroupCard(Modifier.padding(horizontal = forest.gutter), shadowElevation = forest.elevation) {
        val ring: @Composable () -> Unit = {
            Box(Modifier.size(if (largeText()) 146.dp else 112.dp), contentAlignment = Alignment.Center) {
                WeekRing(level, Modifier.fillMaxSize())
                Text(if (total == 0) "—" else "$percent%", style = MaterialTheme.typography.titleLarge,
                    color = forest.colors.primary)
            }
        }
        val summary: @Composable () -> Unit = {
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(stringResource(R.string.history_week_summary), style = MaterialTheme.typography.titleMedium)
                Text(if (total == 0) stringResource(R.string.week_empty) else stringResource(R.string.today_progress, taken, total),
                    style = MaterialTheme.typography.bodyMedium, color = forest.colors.onSurfaceVariant)
            }
        }
        if (largeText()) Column(Modifier.fillMaxWidth().padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            ring()
            summary()
        } else Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            ring()
            summary()
        }
    }
}

@Composable
private fun MedicationWeek(
    med: Medication, schedule: Schedule?, prefs: HistoryPreferences, start: LocalDate, today: LocalDate,
    clock: Long, entries: List<DayEntry>, selected: LocalDate? = null, onOpen: (() -> Unit)? = null,
    onDay: (LocalDate) -> Unit,
) {
    val forest = LocalForest.current
    val byDay = entries.groupBy { it.event.day }
    GroupCard {
        Row(Modifier.fillMaxWidth().then(if (onOpen == null) Modifier else Modifier.clickable(role = Role.Button, onClick = onOpen))
            .padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            val times = if (forest.paper && schedule != null) scheduleTimeLabels(schedule) else emptyList()
            val inlineTime = times.size == 1 && !largeText()
            if (!largeText()) FormIcon(med.form, med.color, 44, iconShape = med.iconShape)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(med.name, style = MaterialTheme.typography.titleMedium)
                if (prefs.dose && schedule != null) Text(scheduleDose(schedule),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (prefs.notes && schedule != null && schedule.dosage.isNotBlank()) Text(schedule.dosage,
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (!inlineTime && times.isNotEmpty()) PaperTimeList(times)
            }
            if (inlineTime) PaperTime(times.single())
            if (onOpen != null) Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (forest.paper) RowDivider()
        val index = ((selected ?: today).toEpochDay() - start.toEpochDay()).toInt()
        WeekColumns(index, Modifier.padding(bottom = 8.dp)) { weekLayout, _ ->
            Row(weekLayout) {
                repeat(7) { offset ->
                    val date = start.plusDays(offset.toLong())
                    val statuses = byDay[date.toEpochDay()].orEmpty().map { it.status(clock) }
                    val counts = statuses.groupingBy { it }.eachCount()
                    val label = stringResource(R.string.matrix_cell, "${med.name} · ${localDate(date).trimEnd('.')}",
                        counts[EventStatus.TAKEN] ?: 0, counts[EventStatus.SKIPPED] ?: 0,
                        counts[EventStatus.UNCONFIRMED] ?: 0, counts[EventStatus.SCHEDULED] ?: 0)
                    val shape = RoundedCornerShape(if (forest.paper) forest.radius else 10.dp)
                    Column(Modifier.weight(1f).heightIn(min = 66.dp).clip(shape)
                        .selectable(date == selected, enabled = date.year in 1900..9999, role = Role.Button) { onDay(date) }
                        .semantics { contentDescription = label }, horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically)) {
                        Text(weekdayLabel(date.dayOfWeek),
                            style = if (forest.paper) forest.textStyle(14, 500) else MaterialTheme.typography.labelSmall, maxLines = 1)
                        Text(date.dayOfMonth.toString(),
                            modifier = Modifier.then(if (date == selected || date == today) {
                                Modifier.background(if (date == selected) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.primaryContainer, if (forest.paper) shape else CircleShape)
                            } else Modifier).padding(horizontal = 5.dp),
                            style = if (forest.paper) forest.textStyle(16, 550) else MaterialTheme.typography.labelSmall,
                            color = when (date) {
                                selected -> MaterialTheme.colorScheme.onPrimary
                                today -> MaterialTheme.colorScheme.onPrimaryContainer
                                else -> MaterialTheme.colorScheme.onSurface
                            })
                        if (forest.paper && statuses.isNotEmpty() && statuses.distinct().size == 1) {
                            PaperMark(statuses.first())
                        } else HistoryIndicator(statuses, Modifier.size(if (forest.paper) 22.dp else 32.dp), weekly = true)
                    }
                }
            }
        }
    }
}

@Composable
private fun HistoryDayCard(rows: List<DayEntry>, clock: Long, open: (String) -> Unit) {
    if (LocalForest.current.paper) {
        Column {
            rows.forEach { row ->
                val event = row.event
                val planned = row.mark?.plannedAt?.let(::localDateTime) ?: event.dateTime
                val actual = row.mark?.actualAt?.let(::localDateTime)
                PaperJournalRow(event, row.status(clock), timeOnDay(planned, event.dateTime.toLocalDate()),
                    actual?.let { timeOnDay(it, event.dateTime.toLocalDate()) }) { open(event.id) }
            }
        }
    } else GroupCard {
        rows.forEachIndexed { index, row ->
            if (index > 0) RowDivider()
            HistoryEventRow(row, clock) { open(row.event.id) }
        }
    }
}

@Composable
private fun HistoryEventRow(row: DayEntry, clock: Long, open: () -> Unit) {
    val event = row.event
    val status = row.status(clock)
    Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = open).padding(11.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (!largeText()) FormIcon(event.form, event.color, 44, iconShape = event.iconShape)
            HistoryIndicator(listOf(status), Modifier.size(13.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(event.name, style = MaterialTheme.typography.titleMedium)
                if (event.isAdHoc) Text(stringResource(R.string.adhoc_badge),
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                Text("${displayAmount(event.form, event.quantity)} · ${stringResource(status.label)}",
                    style = MaterialTheme.typography.bodySmall, color = statusColor(status))
                val planned = row.mark?.plannedAt?.let(::localDateTime) ?: event.dateTime
                val actual = row.mark?.actualAt?.let(::localDateTime)
                val plannedLabel = timeOnDay(planned, event.dateTime.toLocalDate())
                Text(stringResource(R.string.history_planned, plannedLabel), style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (actual != null) Text(stringResource(R.string.history_actual, timeOnDay(actual, event.dateTime.toLocalDate())),
                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
}

@Composable
private fun timeOnDay(time: java.time.LocalDateTime, reference: LocalDate): String =
    if (time.toLocalDate() == reference) localTime(time.toLocalTime())
    else "${localDate(time.toLocalDate())} · ${localTime(time.toLocalTime())}"
