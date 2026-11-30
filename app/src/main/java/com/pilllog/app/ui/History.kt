package com.pilllog.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.pilllog.app.R
import com.pilllog.app.data.*
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle

@Composable
fun HistoryScreen(
    ui: UiActions, day: LocalDate, today: LocalDate, clock: Long, medications: List<Medication>,
    schedules: Map<String, Schedule>, prefs: HistoryPreferences?, filter: String?,
    journal: Boolean, onJournal: (Boolean) -> Unit,
    onFilter: (String?) -> Unit, onDay: (LocalDate) -> Unit, onSettings: () -> Unit,
    onOpen: (Medication, LocalDate) -> Unit,
) {
    val first = today.minusDays(6)
    val days = if (!journal) calendarRows(ui, first, today) else emptyMap()
    val byMedication = remember(days) { days.values.flatten().groupBy { it.event.medicationId } }
    val activity = remember(byMedication) { byMedication.mapValues { (_, entries) -> entries.count { it.mark != null } } }
    val cards = prefs?.ordered(
        medications.filter { prefs.shows(it, schedules[it.id], today.toEpochDay()) }, activity, locale(),
    ).orEmpty()
    Column(Modifier.fillMaxSize()) {
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 5.dp)) {
            listOf(R.string.history_cards, R.string.journal).forEachIndexed { index, title ->
                SegmentedButton(selected = journal == (index == 1), onClick = { onJournal(index == 1) },
                    shape = SegmentedButtonDefaults.itemShape(index, 2), label = { Text(stringResource(title)) })
            }
        }
        if (journal) HistoryJournal(ui, day, clock, medications, filter, onFilter, onDay)
        else LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item("settings") {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onSettings, enabled = prefs != null) { Text(stringResource(R.string.history_configure)) }
                }
            }
            if (days.isEmpty() || prefs == null) item("loading") { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            else if (cards.isEmpty()) item("empty") { GroupCard { EmptyState(stringResource(R.string.history_no_cards)) } }
            else items(cards, key = { it.id }) { med ->
                MedicationWeek(med, schedules[med.id], prefs, first, today, clock, byMedication[med.id].orEmpty(),
                    onOpen = { onOpen(med, today) }, onDay = { onOpen(med, it) })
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
    filter: String?, onFilter: (String?) -> Unit, onDay: (LocalDate) -> Unit,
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
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item("filters") {
            GroupCard {
                SettingRow(meds.firstOrNull { it.id == filter }?.name ?: stringResource(R.string.all_medications),
                    enabled = meds.isNotEmpty()) { choosing = true }
                RowDivider()
                SettingRow(status?.let { stringResource(it.label) } ?: stringResource(R.string.history_past)) {
                    choosingStatus = true
                }
            }
        }
        item("period") {
            GroupCard { HistoryPeriod(title, day.minusMonths(1), day.plusMonths(1), onDay) }
        }
        journalItems(filtered, rows.isNotEmpty(), clock) { details = it }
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
    rows: Map<Long, List<DayEntry>>, loaded: Boolean, clock: Long, open: (String) -> Unit,
) {
    val days = rows.entries.filter { it.value.isNotEmpty() }.sortedByDescending { it.key }
    if (!loaded) item("journal-loading") { LinearProgressIndicator(Modifier.fillMaxWidth()) }
    else if (days.isEmpty()) item("journal-empty") { GroupCard { EmptyState(stringResource(R.string.journal_empty)) } }
    days.forEach { (date, events) ->
        item("date/$date") { HistoryDateHeader(localDate(LocalDate.ofEpochDay(date))) }
        item("events/$date") { HistoryDayCard(events.asReversed(), clock, open) }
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
    SectionLabel(title, Modifier.padding(start = 4.dp))
}

@Composable
private fun MedicationWeek(
    med: Medication, schedule: Schedule?, prefs: HistoryPreferences, start: LocalDate, today: LocalDate,
    clock: Long, entries: List<DayEntry>, selected: LocalDate? = null, onOpen: (() -> Unit)? = null,
    onDay: (LocalDate) -> Unit,
) {
    val byDay = entries.groupBy { it.event.day }
    GroupCard {
        Row(Modifier.fillMaxWidth().then(if (onOpen == null) Modifier else Modifier.clickable(role = Role.Button, onClick = onOpen))
            .padding(horizontal = 13.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            FormIcon(med.form, med.color, 36, iconShape = med.iconShape)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(med.name, style = MaterialTheme.typography.titleMedium)
                if (prefs.dose && schedule != null) Text(stockAmount(schedule.form, schedule.quantity),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (prefs.notes && schedule != null && schedule.dosage.isNotBlank()) Text(schedule.dosage,
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            }
            if (onOpen != null) Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text(stringResource(R.string.history_last_seven), Modifier.padding(start = 13.dp),
            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp)) {
            repeat(7) { offset ->
                val date = start.plusDays(offset.toLong())
                val statuses = byDay[date.toEpochDay()].orEmpty().map { it.status(clock) }
                val counts = statuses.groupingBy { it }.eachCount()
                val label = stringResource(R.string.matrix_cell, "${med.name} · ${localDate(date).trimEnd('.')}",
                    counts[EventStatus.TAKEN] ?: 0, counts[EventStatus.SKIPPED] ?: 0,
                    counts[EventStatus.UNCONFIRMED] ?: 0, counts[EventStatus.SCHEDULED] ?: 0)
                val shape = RoundedCornerShape(10.dp)
                Column(Modifier.weight(1f).heightIn(min = 76.dp).clip(shape)
                    .clickable(enabled = date.year in 1900..9999, role = Role.Button) { onDay(date) }
                    .semantics { contentDescription = label }, horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically)) {
                    Text(date.dayOfWeek.getDisplayName(TextStyle.SHORT_STANDALONE, locale()).trimEnd('.'),
                        style = MaterialTheme.typography.labelSmall, maxLines = 1)
                    Text(date.dayOfMonth.toString(),
                        modifier = Modifier.then(if (date == selected) {
                            Modifier.background(MaterialTheme.colorScheme.primaryContainer, CircleShape)
                        } else Modifier).padding(horizontal = 5.dp),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (date == selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface)
                    Box(Modifier.size(38.dp).then(if (date == today) {
                        Modifier.border(1.5.dp, MaterialTheme.colorScheme.primary, CircleShape)
                    } else Modifier), contentAlignment = Alignment.Center) {
                        HistoryIndicator(statuses, Modifier.size(32.dp), weekly = true)
                    }
                }
            }
        }
    }
}

@Composable
private fun HistoryDayCard(rows: List<DayEntry>, clock: Long, open: (String) -> Unit) {
    GroupCard {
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
            FormIcon(event.form, event.color, 34, iconShape = event.iconShape)
            HistoryIndicator(listOf(status), Modifier.size(13.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(event.name, style = MaterialTheme.typography.titleSmall)
                Text("${stockAmount(event.form, event.quantity)} · ${stringResource(status.label)}",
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
