package com.pilllog.app.ui

import android.text.format.DateFormat
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pilllog.app.R
import com.pilllog.app.data.*
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.LocalTime
import java.util.UUID

@Composable
fun MedicationsScreen(meds: List<Medication>, schedules: List<Schedule>, today: LocalDate, clock: Long, ui: UiActions,
                      onAdd: () -> Unit, onOrder: () -> Unit, onOpen: (String) -> Unit) {
    val active = meds.filter { !it.archived && !it.schedulePaused }
    val paused = meds.filter { !it.archived && it.schedulePaused }
    val archived = meds.filter { it.archived }
    val scheduleIndex = remember(schedules) { schedules.associateBy { it.medicationId } }
    val day = today.toEpochDay()
    val marked by remember(day) { ui.repo.dao.observeMarkIdsFrom(day) }.collectAsStateWithLifecycle(null)
    var showPaused by rememberSaveable { mutableStateOf(false) }
    var showArchive by rememberSaveable { mutableStateOf(false) }
    var refillId by rememberSaveable { mutableStateOf<String?>(null) }

    LazyColumn(Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 5.dp, bottom = 14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item("list-header") {
            Row(Modifier.fillMaxWidth().padding(start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (meds.size > 1) FilledTonalIconButton(onOrder) {
                        Icon(painterResource(R.drawable.ic_medication_sort), stringResource(R.string.medication_order))
                    }
                }
                Spacer(Modifier.width(8.dp))
                FilledTonalButton(onAdd) {
                    Icon(Icons.Default.Add, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(5.dp))
                    Text(stringResource(R.string.add))
                }
            }
        }
        if (meds.isEmpty()) item("empty") {
            GroupCard {
                EmptyState(stringResource(R.string.empty_medications), stringResource(R.string.empty_medications_body),
                    stringResource(R.string.add_first), onAdd)
            }
        }
        items(active, key = { it.id }) { med ->
            val schedule = scheduleIndex[med.id]
            val status = when {
                schedule?.endDay?.let { it < day } == true -> stringResource(R.string.schedule_finished)
                med.paused -> stringResource(R.string.paused)
                else -> null
            }
            val forecast = remember(med, schedule, clock, marked) { marked?.let { stockForecast(med, schedule, clock, it) } }
            MedicationCard(med, schedule, status, forecast, Modifier.animateItem(),
                onRefill = if (med.stockEnabled) { { refillId = med.id } } else null) { onOpen(med.id) }
        }
        if (paused.isNotEmpty()) item("paused") {
            GroupCard(Modifier.animateItem()) {
                SectionDisclosure(stringResource(R.string.schedule_paused_count, paused.size), showPaused) { showPaused = !showPaused }
            }
        }
        if (showPaused) items(paused, key = { it.id }) { med ->
            MedicationCard(med, scheduleIndex[med.id], null, null, Modifier.animateItem(), compact = true,
                onRefill = if (med.stockEnabled) { { refillId = med.id } } else null) { onOpen(med.id) }
        }
        if (archived.isNotEmpty()) item("archive") {
            GroupCard(Modifier.animateItem()) {
                SectionDisclosure(stringResource(R.string.archive_count, archived.size), showArchive) { showArchive = !showArchive }
            }
        }
        if (showArchive) items(archived, key = { it.id }) { med ->
            MedicationCard(med, scheduleIndex[med.id], null, null, Modifier.animateItem(), compact = true) { onOpen(med.id) }
        }
    }
    meds.firstOrNull { !it.archived && it.stockEnabled && it.id == refillId }?.let { med ->
        StockRefillSheet(med, ui) { refillId = null }
    }
}

@Composable
private fun MedicationCard(
    med: Medication, schedule: Schedule?, status: String?, forecast: StockForecast?, modifier: Modifier,
    compact: Boolean = false, onRefill: (() -> Unit)? = null, onOpen: () -> Unit,
) {
    Surface(onClick = onOpen, color = MaterialTheme.colorScheme.surface,
        shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp), modifier = modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.alpha(if (compact) .48f else 1f)) {
                    FormIcon(med.form, med.color, if (compact) 32 else 36, iconShape = med.iconShape)
                }
                Text(med.name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            schedule?.let {
                val amount = stockAmount(it.form, it.quantity)
                MedicationSummary(if (compact) amount else "$amount · ${scheduleDays(it)}")
                if (!compact) {
                    MedicationSummary(scheduleTimes(it))
                    courseSummary(it)?.let { end -> MedicationSummary(end) }
                }
            }
            if (status != null) Text(status, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            if (med.stockEnabled) {
                if (schedule != null) HorizontalDivider(color = MaterialTheme.colorScheme.surfaceContainerHigh)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Box(Modifier.weight(1f, fill = false)) { StockBadge(med) }
                    if (onRefill != null) {
                        IconButton(onClick = onRefill) {
                            Icon(Icons.Default.Add, stringResource(R.string.stock_refill_named, med.name),
                                Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
                forecast?.let { Text(forecastLabel(it), style = MaterialTheme.typography.bodySmall) }
            }
        }
    }
}

@Composable
private fun MedicationSummary(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 2, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun scheduleDays(schedule: Schedule): String {
    if (schedule.weekdays == 127) return stringResource(R.string.schedule_daily)
    val locale = locale()
    return DayOfWeek.entries.filter { schedule.weekdays and (1 shl (it.value - 1)) != 0 }
        .joinToString(", ") { it.getDisplayName(TextStyle.SHORT_STANDALONE, locale).trimEnd('.') }
}

@Composable
private fun scheduleTimes(schedule: Schedule): String {
    val times = mutableListOf<String>()
    for (minute in schedule.minutes) times.add(localTime(LocalTime.ofSecondOfDay(minute * 60L)))
    return times.joinToString(" · ")
}

@Composable
private fun courseSummary(schedule: Schedule): String? {
    val end = schedule.endDay?.let(LocalDate::ofEpochDay) ?: return null
    return if (schedule.courseDays != null) stringResource(R.string.course_days_end, schedule.courseDays, localDate(end))
    else stringResource(R.string.course_calculated_end, localDate(end))
}

@Composable
private fun forecastLabel(forecast: StockForecast): String {
    if (forecast.coversCourse) return stringResource(R.string.stock_forecast_course)
    val date = forecast.date ?: return stringResource(R.string.stock_forecast_insufficient)
    val locale = locale()
    val skeleton = if (date.year == LocalDate.now().year) "MMMMd" else "yMMMMd"
    val pattern = DateFormat.getBestDateTimePattern(locale, skeleton)
    val lastDay = date.format(DateTimeFormatter.ofPattern(pattern, locale))
    return pluralStringResource(R.plurals.stock_forecast, forecast.days.toInt(), forecast.days, lastDay)
}

@Composable
private fun SectionDisclosure(title: String, expanded: Boolean, onClick: () -> Unit) {
    val state = stringResource(if (expanded) R.string.section_expanded else R.string.section_collapsed)
    Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).semantics { stateDescription = state }
        .heightIn(min = 48.dp).padding(horizontal = 13.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
        Icon(if (expanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
            null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun MedicationScreen(med: Medication, schedule: Schedule?, clock: Long, ui: UiActions, onEdit: () -> Unit, onStock: () -> Unit,
                     onAlerts: () -> Unit, onHistory: () -> Unit, onDeleted: () -> Unit) {
    var archiveDialog by remember { mutableStateOf(false) }
    var pauseDialog by remember { mutableStateOf(false) }
    var deleteDialog by rememberSaveable { mutableStateOf(false) }
    val today = localDateTime(clock).toLocalDate().toEpochDay()
    val marked by remember(today) { ui.repo.dao.observeMarkIdsFrom(today) }.collectAsStateWithLifecycle(null)
    val forecast = remember(med, schedule, clock, marked) { marked?.let { stockForecast(med, schedule, clock, it) } }
    val editSchedule = if (med.archived) null else onEdit
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        GroupCard {
            Row(Modifier.padding(15.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.alpha(if (med.archived || med.schedulePaused) .48f else 1f)) {
                    FormIcon(med.form, med.color, 46, iconShape = med.iconShape)
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(med.name, style = MaterialTheme.typography.headlineSmall)
                    Text(stringResource(when {
                        med.archived -> R.string.archived
                        med.schedulePaused -> R.string.schedule_paused
                        else -> formLabel(med.form)
                    }),
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        if (schedule != null) {
            SectionLabel(stringResource(R.string.general), Modifier.padding(start = 4.dp))
            GroupCard {
                MedicationDetail(R.string.med_intake_amount_field, stockAmount(schedule.form, schedule.quantity), editSchedule)
                if (schedule.dosage.isNotBlank()) {
                    RowDivider()
                    MedicationDetail(R.string.intake_optional_note, schedule.dosage, editSchedule)
                }
                RowDivider()
                MedicationDetail(R.string.schedule, "${scheduleDays(schedule)} · ${scheduleTimes(schedule)}", editSchedule)
                RowDivider()
                MedicationDetail(R.string.course_duration,
                    listOfNotNull(
                        stringResource(R.string.schedule_since, localDate(LocalDate.ofEpochDay(schedule.startDay))),
                        courseSummary(schedule),
                    ).joinToString("\n"),
                    editSchedule)
                if (med.notes.isNotBlank()) {
                    RowDivider()
                    MedicationDetail(R.string.notes, med.notes, editSchedule)
                }
            }
        }
        SectionLabel(stringResource(R.string.stock), Modifier.padding(start = 4.dp))
        GroupCard {
            SettingRow(stringResource(R.string.stock_balance),
                if (med.stockEnabled) stockAmount(med.form, med.stock) else stringResource(R.string.stock_off),
                onClick = onStock)
            if (forecast != null) {
                RowDivider()
                MedicationDetail(R.string.stock_forecast_title, forecastLabel(forecast), null)
            }
        }
        GroupCard {
            if (!med.archived) {
                SettingRow(stringResource(R.string.reminders),
                    if (med.paused) stringResource(R.string.paused) else stringResource(alertLabel(med.alertMode)), onClick = onAlerts)
                RowDivider()
            }
            SettingRow(stringResource(R.string.review_history), onClick = onHistory)
        }
        FlowRowCompat {
            if (!med.archived && schedule != null) OutlinedButton(onEdit) { Text(stringResource(R.string.edit_medication)) }
            if (!med.archived && schedule != null) TextButton(onClick = {
                if (med.schedulePaused) ui.update(R.string.schedule_resumed) {
                    ui.repo.setSchedulePaused(med.id, false)
                    ui.refreshReminders()
                } else pauseDialog = true
            }) { Text(stringResource(if (med.schedulePaused) R.string.schedule_resume else R.string.schedule_pause)) }
            TextButton(onClick = {
                if (med.archived) ui.update(R.string.unarchived_saved) {
                    ui.repo.setArchived(med.id, false)
                    ui.refreshReminders()
                } else archiveDialog = true
            }) { Text(stringResource(if (med.archived) R.string.unarchive else R.string.archive)) }
        }
        TextButton(
            onClick = { deleteDialog = true },
            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
        ) { Text(stringResource(R.string.delete_medication)) }
    }
    if (deleteDialog) AlertDialog(
        onDismissRequest = { deleteDialog = false },
        title = { Text(stringResource(R.string.delete_medication_title)) },
        text = { Text(stringResource(R.string.delete_medication_body, med.name)) },
        confirmButton = {
            Button(
                onClick = {
                    deleteDialog = false
                    ui.update(R.string.medication_deleted) {
                        ui.repo.deleteMedication(med.id)
                        ui.refreshReminders()
                        onDeleted()
                    }
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError,
                ),
            ) { Text(stringResource(R.string.delete_medication_action)) }
        },
        dismissButton = { TextButton(onClick = { deleteDialog = false }) { Text(stringResource(R.string.cancel)) } },
    )
    if (pauseDialog) AlertDialog(
        onDismissRequest = { pauseDialog = false },
        title = { Text(stringResource(R.string.schedule_pause)) },
        text = { Text(stringResource(R.string.schedule_pause_body)) },
        confirmButton = {
            TextButton(onClick = {
                pauseDialog = false
                ui.update(R.string.schedule_paused) {
                    ui.repo.setSchedulePaused(med.id, true)
                    ui.refreshReminders()
                }
            }) { Text(stringResource(R.string.pause_action)) }
        },
        dismissButton = { TextButton(onClick = { pauseDialog = false }) { Text(stringResource(R.string.cancel)) } },
    )
    if (archiveDialog) AlertDialog(
        onDismissRequest = { archiveDialog = false },
        title = { Text(stringResource(R.string.archive)) },
        text = { Text(stringResource(R.string.archive_body)) },
        confirmButton = {
            TextButton(onClick = {
                archiveDialog = false
                ui.update(R.string.archived_saved) {
                    ui.repo.setArchived(med.id, true)
                    ui.refreshReminders()
                }
            }) { Text(stringResource(R.string.archive)) }
        },
        dismissButton = { TextButton(onClick = { archiveDialog = false }) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun MedicationDetail(label: Int, value: String, edit: (() -> Unit)?) {
    if (edit != null) SettingRow(stringResource(label), value, onClick = edit)
    else Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp)) {
        Text(stringResource(label), style = MaterialTheme.typography.bodyLarge)
        Text(value, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FlowRowCompat(content: @Composable FlowRowScope.() -> Unit) =
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), content = content)

private enum class CourseMode { OPEN, DATE, DAYS }

private fun courseLabel(mode: CourseMode) = when (mode) {
    CourseMode.OPEN -> R.string.course_open
    CourseMode.DATE -> R.string.course_date
    CourseMode.DAYS -> R.string.course_days
}

@Composable
fun MedicationEditor(med: Medication?, schedule: Schedule?, today: LocalDate, ui: UiActions, onClose: () -> Unit,
                     onEditingState: (dirty: Boolean, saving: Boolean) -> Unit) {
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val originalStart = rememberSaveable { schedule?.startDay ?: today.toEpochDay() }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var name by rememberSaveable { mutableStateOf(med?.name.orEmpty()) }
    var form by rememberSaveable { mutableStateOf(med?.form ?: Form.CAPSULE) }
    var iconShape by rememberSaveable { mutableStateOf(med?.iconShape) }
    var chooseForm by rememberSaveable { mutableStateOf(false) }
    var color by rememberSaveable { mutableIntStateOf(med?.color ?: DEFAULT_MEDICATION_COLOR) }
    var dosage by rememberSaveable { mutableStateOf(schedule?.dosage.orEmpty()) }
    var amount by rememberSaveable { mutableStateOf(schedule?.let { quantityString(it.quantity) }.orEmpty()) }
    var notes by rememberSaveable { mutableStateOf(med?.notes.orEmpty()) }
    var start by rememberSaveable { mutableLongStateOf(originalStart) }
    var dateEnd by rememberSaveable { mutableStateOf(schedule?.endDay) }
    var courseMode by rememberSaveable { mutableStateOf(
        when { schedule?.courseDays != null -> CourseMode.DAYS; schedule?.endDay != null -> CourseMode.DATE; else -> CourseMode.OPEN }
    ) }
    var chooseCourse by rememberSaveable { mutableStateOf(false) }
    var daysText by rememberSaveable { mutableStateOf(schedule?.courseDays?.toString().orEmpty()) }
    val duration = if (courseMode == CourseMode.DAYS) daysText.toIntOrNull() else null
    val end = when (courseMode) {
        CourseMode.OPEN -> null
        CourseMode.DATE -> dateEnd
        CourseMode.DAYS -> duration?.let { courseEndDay(start, it) }
    }
    var weekdays by rememberSaveable { mutableIntStateOf(schedule?.weekdays ?: 127) }
    var times by rememberSaveable(
        stateSaver = listSaver<List<Int>, Int>(save = { it }, restore = { it.toList() }),
    ) { mutableStateOf(schedule?.minutes.orEmpty()) }
    var stockEnabled by rememberSaveable { mutableStateOf(false) }
    var opening by rememberSaveable { mutableStateOf("") }
    var appearance by rememberSaveable { mutableStateOf(false) }
    var editingDate by rememberSaveable { mutableStateOf<Boolean?>(null) }
    var editingMinute by rememberSaveable { mutableStateOf<Int?>(null) }
    var error by remember { mutableStateOf<Int?>(null) }
    var saving by remember { mutableStateOf(false) }
    val id = rememberSaveable { med?.id ?: UUID.randomUUID().toString() }
    val parsed = parseQuantity(amount)
    val initial = if (opening.isBlank()) 0L else parseQuantity(opening)
    val dirty = name != med?.name.orEmpty() || form != (med?.form ?: Form.CAPSULE) || color != (med?.color ?: DEFAULT_MEDICATION_COLOR) || iconShape != med?.iconShape ||
        dosage != schedule?.dosage.orEmpty() || amount != schedule?.let { quantityString(it.quantity) }.orEmpty() ||
        notes != med?.notes.orEmpty() || start != originalStart || end != schedule?.endDay || duration != schedule?.courseDays ||
        (courseMode == CourseMode.DAYS && end == null) ||
        weekdays != (schedule?.weekdays ?: 127) || times != schedule?.minutes.orEmpty() || stockEnabled
    SideEffect { onEditingState(dirty, saving) }
    val tabs = listOf(R.string.general, R.string.schedule, if (med == null) R.string.stock else R.string.notes)
    Column(Modifier.fillMaxSize().imePadding()) {
        PrimaryTabRow(selectedTabIndex = tab, containerColor = MaterialTheme.colorScheme.background) {
            tabs.forEachIndexed { index, label ->
                Tab(selected = tab == index, onClick = { focus.clearFocus(); tab = index; error = null }, text = { Text(stringResource(label)) })
            }
        }
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 13.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            when (tab) {
                0 -> {
                    Text(stringResource(R.string.required_fields), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    MedicationField(name, { name = it.take(80) }, R.string.med_name, required = true)
                    GroupCard(cornerRadius = 13.dp) {
                        Row(Modifier.fillMaxWidth().padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            FormIcon(form, color, cornerRadius = 10.dp, iconShape = iconShape)
                            Box(Modifier.weight(1f)) {
                                SettingRow(stringResource(R.string.med_appearance),
                                    stringResource(R.string.appearance_summary, stringResource(iconLabel(iconShape ?: form.defaultIcon)), stringResource(medicationColorLabel(color)))) {
                                    focus.clearFocus()
                                    keyboard?.hide()
                                    appearance = true
                                }
                            }
                        }
                    }
                    GroupCard(cornerRadius = 13.dp) {
                        SettingRow(stringResource(R.string.accounting_form), stringResource(formLabel(form))) { chooseForm = true }
                    }
                    QuantityField(amount, { amount = it }, R.string.med_intake_amount_field, R.string.dose_amount_help, required = true)
                    MedicationField(dosage, { dosage = it.take(120) }, R.string.intake_optional_note, maxLines = 3)
                }
                1 -> {
                    GroupCard {
                        SettingRow(stringResource(R.string.date_start), localDate(LocalDate.ofEpochDay(start))) {
                            editingDate = false
                        }
                        RowDivider()
                        SettingRow(stringResource(R.string.course_duration), stringResource(courseLabel(courseMode))) { chooseCourse = true }
                        if (courseMode == CourseMode.DATE) {
                            RowDivider()
                            SettingRow(stringResource(R.string.date_end), localDate(LocalDate.ofEpochDay(dateEnd ?: start))) {
                                editingDate = true
                            }
                        }
                    }
                    if (courseMode == CourseMode.DAYS) {
                        MedicationField(daysText, { daysText = it.filter { ch -> ch in '0'..'9' }.take(7) },
                            R.string.course_days_count, required = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                        if (end != null) SectionLabel(stringResource(R.string.course_calculated_end, localDate(LocalDate.ofEpochDay(end))))
                    }
                    SectionLabel(stringResource(R.string.days_of_week))
                    WeekdaySelector(weekdays) { weekdays = it }
                    SectionLabel(stringResource(R.string.times))
                    GroupCard {
                        times.forEach { minute ->
                            val time = LocalTime.ofSecondOfDay(minute * 60L)
                            Row(Modifier.fillMaxWidth().padding(start = 1.dp), verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.weight(1f)) {
                                    SettingRow(localTime(time)) {
                                        editingMinute = minute
                                    }
                                }
                                IconButton(onClick = { times = times - minute }) {
                                    Icon(Icons.Default.Close, stringResource(R.string.remove_time, localTime(time)))
                                }
                            }
                            RowDivider()
                        }
                        SettingRow(stringResource(R.string.add_time)) {
                            editingMinute = -1
                        }
                    }
                }
                2 -> {
                    if (med == null) {
                        GroupCard { ToggleRow(stringResource(R.string.stock_tracking), stockEnabled, onChange = { stockEnabled = it }) }
                        if (stockEnabled) QuantityField(opening, { opening = it }, R.string.stock_start)
                    }
                    MedicationField(notes, { notes = it.take(2000) }, R.string.optional_notes, minLines = 3, maxLines = 8)
                }
            }
            error?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        }
        Button(onClick = {
            val issue = when {
                name.isBlank() -> 0 to R.string.name_required
                parsed == null || parsed < 1 -> 0 to R.string.invalid_quantity
                weekdays == 0 || times.isEmpty() -> 1 to R.string.invalid_schedule
                courseMode == CourseMode.DAYS && end == null -> 1 to R.string.course_invalid_days
                end?.let { it < start } == true -> 1 to R.string.invalid_range
                stockEnabled && initial == null -> 2 to R.string.invalid_quantity
                else -> null
            }
            if (issue != null) {
                tab = issue.first
                error = issue.second
            } else {
                saving = true
                focus.clearFocus()
                keyboard?.hide()
                ui.update {
                    try {
                        val draft = (med ?: Medication(id, name, form, color, stockEnabled = stockEnabled))
                            .copy(name = name.trim(), notes = notes.trim(), form = form, color = color, iconShape = iconShape)
                        val plan = Schedule("", id, draft.name, form, color, dosage.trim(), requireNotNull(parsed),
                            start, end, weekdays, times.toList(), 0, iconShape = iconShape, courseDays = duration)
                        ui.repo.saveMedication(draft, plan, if (med == null && stockEnabled) initial else null)
                        ui.refreshReminders()
                        onClose()
                    } finally {
                        saving = false
                    }
                }
            }
        }, enabled = !saving, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 9.dp)) {
            Text(stringResource(R.string.save))
        }
    }
    if (appearance) MedicationAppearanceSheet(name, iconShape ?: form.defaultIcon, color, onDismiss = { appearance = false }) { pickedShape, pickedColor ->
        iconShape = pickedShape.takeUnless { it == form.defaultIcon }
        color = pickedColor
        appearance = false
    }
    if (chooseForm) ChoiceDialog(stringResource(R.string.accounting_form), Form.entries, form,
        { stringResource(formLabel(it)) }, onDismiss = { chooseForm = false }, onSelect = { selection ->
            val visibleIcon = iconShape ?: form.defaultIcon
            form = selection
            iconShape = visibleIcon.takeUnless { it == selection.defaultIcon }
        })
    if (chooseCourse) ChoiceDialog(stringResource(R.string.course_duration), CourseMode.entries, courseMode,
        { stringResource(courseLabel(it)) }, onDismiss = { chooseCourse = false }, onSelect = {
            if (it == CourseMode.DATE && dateEnd == null) dateEnd = start
            courseMode = it
        })
    editingDate?.let { isEnd ->
        ScheduleDatePicker(LocalDate.ofEpochDay(if (isEnd) dateEnd ?: start else start), onDismiss = { editingDate = null }) { date ->
            if (isEnd) dateEnd = date.toEpochDay() else start = date.toEpochDay()
            editingDate = null
        }
    }
    editingMinute?.let { minute ->
        val initialTime = if (minute >= 0) LocalTime.ofSecondOfDay(minute * 60L) else LocalTime.now()
        ScheduleTimePicker(initialTime, onDismiss = { editingMinute = null }) { time ->
            times = (times - minute + (time.hour * 60 + time.minute)).distinct().sorted()
            editingMinute = null
        }
    }
}

@Composable
fun QuantityField(value: String, onChange: (String) -> Unit, label: Int, helper: Int? = null, required: Boolean = false) {
    MedicationField(value, { onChange(it.take(24)) }, label, required, helper,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
}

@Composable
fun StockScreen(med: Medication, ui: UiActions) {
    val history by remember(med.id) { ui.repo.dao.observeStock(med.id) }.collectAsStateWithLifecycle(emptyList())
    var refill by rememberSaveable { mutableStateOf(false) }
    var editCount by remember { mutableStateOf(false) }
    var historyExpanded by rememberSaveable(med.id) { mutableStateOf(false) }
    var editThreshold by remember { mutableStateOf(false) }
    LazyColumn(Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 7.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item("balance") {
            GroupCard {
                Column(Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    SectionLabel(med.name)
                    Text(if (med.stockEnabled) stockAmount(med.form, med.stock) else stringResource(R.string.stock_off),
                        style = MaterialTheme.typography.headlineSmall)
                    if (med.stockEnabled && med.threshold?.let { med.stock <= it } == true) {
                        Text(stringResource(R.string.stock_low_warning), style = MaterialTheme.typography.labelMedium,
                            color = warningInk())
                    }
                }
                RowDivider()
                ToggleRow(stringResource(R.string.stock_tracking), med.stockEnabled, onChange = { value ->
                    ui.update { ui.repo.saveOptions(med.id) { it.copy(stockEnabled = value) } }
                })
                if (med.stockEnabled) {
                    RowDivider()
                    SettingRow(stringResource(R.string.stock_threshold), med.threshold?.let { stockAmount(med.form, it) }) { editThreshold = true }
                }
            }
        }
        if (med.stockEnabled) item("actions") {
            FlowRowCompat {
                FilledTonalButton(onClick = { refill = true }) { Text(stringResource(R.string.stock_add)) }
                OutlinedButton(onClick = { editCount = true }) { Text(stringResource(R.string.stock_count)) }
            }
        }
        item("heading") {
            GroupCard {
                SectionDisclosure(stringResource(R.string.stock_history_count, history.size), historyExpanded) {
                    historyExpanded = !historyExpanded
                }
            }
        }
        if (historyExpanded && history.isEmpty()) item("empty") {
            GroupCard { Text(stringResource(R.string.stock_empty), Modifier.padding(13.dp), style = MaterialTheme.typography.bodyMedium) }
        }
        if (historyExpanded) items(history, key = { it.seq }) { change ->
            val label = when (change.kind) {
                StockKind.ADD -> R.string.stock_change_add
                StockKind.COUNT -> R.string.stock_change_count
                StockKind.TAKEN -> R.string.stock_change_taken
                StockKind.UNDO -> R.string.stock_change_undo
            }
            val date = localDateTime(change.recordedAt)
            GroupCard {
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(stringResource(label), style = MaterialTheme.typography.titleSmall)
                        Text("${localDate(date.toLocalDate())} · ${localTime(date.toLocalTime())}",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text((if (change.delta > 0) "+" else "") + stockAmount(med.form, change.delta),
                            style = MaterialTheme.typography.titleSmall)
                        Text(stringResource(R.string.stock_after, stockAmount(med.form, change.balance)),
                            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
    if (refill && med.stockEnabled) StockRefillSheet(med, ui) { refill = false }
    if (editCount) QuantityDialog(R.string.stock_count, start = "", allowEmpty = false,
        onDismiss = { editCount = false },
    ) { value -> ui.update(R.string.saved) { ui.repo.changeStock(med.id, StockKind.COUNT, requireNotNull(value)) } }
    if (editThreshold) QuantityDialog(R.string.stock_threshold, med.threshold?.let(::quantityString).orEmpty(),
        allowEmpty = true, onDismiss = { editThreshold = false }) { threshold ->
        ui.update(R.string.saved) { ui.repo.saveOptions(med.id) { it.copy(threshold = threshold) } }
    }
}

@Composable
private fun QuantityDialog(title: Int, start: String, allowEmpty: Boolean,
                           onDismiss: () -> Unit, onSave: (Long?) -> Unit) {
    var value by remember { mutableStateOf(start) }
    val parsed = parseQuantity(value)
    val valid = (allowEmpty && value.isBlank()) || parsed != null
    AlertDialog(onDismissRequest = onDismiss, title = { Text(stringResource(title)) },
        text = {
            QuantityField(value, { value = it }, R.string.quantity,
                if (allowEmpty) R.string.stock_threshold_hint else null)
        }, confirmButton = {
            TextButton(enabled = valid, onClick = { onSave(parsed); onDismiss() }) { Text(stringResource(R.string.save)) }
        }, dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel)) } })
}
