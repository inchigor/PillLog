package com.pilllog.app.ui

import android.text.format.DateFormat
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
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
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.UUID

@Composable
fun MedicationsScreen(meds: List<Medication>, schedules: List<Schedule>, today: LocalDate, clock: Long, ui: UiActions, header: ForestActions,
                      onAdd: () -> Unit, onOrder: () -> Unit, onOpen: (String) -> Unit) {
    val active = meds.filter { !it.archived && !it.schedulePaused }
    val paused = meds.filter { !it.archived && it.schedulePaused }
    val scheduleIndex = remember(schedules) { schedules.associateBy { it.medicationId } }
    val day = today.toEpochDay()
    val marked by remember(day) { ui.repo.dao.observeMarkIdsFrom(day) }.collectAsStateWithLifecycle(null)
    var showPaused by rememberSaveable { mutableStateOf(false) }
    var refillId by rememberSaveable { mutableStateOf<String?>(null) }

    val inset = Modifier.padding(horizontal = LocalForest.current.gutter)
    val motion = animationsEnabled()
    val paper = LocalForest.current.paper
    // Archived medicines live in the cabinet, so they are not counted here.
    val listed = active.size + paused.size
    var expandedId by rememberSaveable { mutableStateOf<String?>(null) }
    ForestList {
        item("list-header") {
            if (paper) PaperCatalogHeader(listed, header, onAdd, onOrder.takeIf { listed > 1 },
                alphabetical = active.size == listed && meds.all { it.sortOrder == null })
            else CatalogHeader(stringResource(R.string.medications), listed, header, onAdd, onOrder.takeIf { listed > 1 })
        }
        if (listed == 0) item("empty") {
            if (paper) PaperEmpty(stringResource(R.string.empty_medications), stringResource(R.string.empty_medications_body))
            else GroupCard(inset) {
                EmptyState(stringResource(R.string.empty_medications), stringResource(R.string.empty_medications_body),
                    stringResource(R.string.add_first), onAdd)
            }
        }
        items(active, key = { it.id }) { med ->
            val schedule = scheduleIndex[med.id]
            val pausedUntil = med.pauseUntilDay?.takeIf { it >= day }?.let(LocalDate::ofEpochDay)
            val status = when {
                pausedUntil != null -> null
                schedule == null && !med.archived -> stringResource(R.string.medication_no_schedule)
                schedule?.endDay?.let { it < day } == true -> stringResource(R.string.schedule_finished)
                med.paused -> stringResource(R.string.paused)
                else -> null
            }
            val forecast = remember(med, schedule, clock, marked) { marked?.let { stockForecast(med, schedule, clock, it) } }
            val modifier = if (motion) inset.animateItem() else inset
            val refill = if (med.stockEnabled) { { refillId = med.id } } else null
            MedicationCard(med, schedule, status, forecast, modifier, pausedUntil = pausedUntil, onRefill = refill,
                expanded = expandedId == med.id, toggle = { expandedId = if (expandedId == med.id) null else med.id },
                onOpen = { onOpen(med.id) })
        }
        if (paused.isNotEmpty()) item("paused") {
            GroupCard(if (motion) inset.animateItem() else inset) {
                SectionDisclosure(stringResource(R.string.schedule_paused_count, paused.size), showPaused) { showPaused = !showPaused }
            }
        }
        if (showPaused) items(paused, key = { it.id }) { med ->
            MedicationCard(med, scheduleIndex[med.id], null, null, if (motion) inset.animateItem() else inset, compact = true,
                onRefill = if (med.stockEnabled) { { refillId = med.id } } else null) { onOpen(med.id) }
        }
    }
    meds.firstOrNull { !it.archived && it.stockEnabled && it.id == refillId }?.let { med ->
        StockRefillSheet(med, ui) { refillId = null }
    }
}

@Composable
private fun MedicationCard(
    med: Medication, schedule: Schedule?, status: String?, forecast: StockForecast?, modifier: Modifier,
    compact: Boolean = false, onRefill: (() -> Unit)? = null, pausedUntil: LocalDate? = null,
    expanded: Boolean = false, toggle: (() -> Unit)? = null, onOpen: () -> Unit,
) {
    val forest = LocalForest.current
    if (forest.paper) {
        PaperMedicationCard(med, schedule, status, forecast, modifier, pausedUntil, onRefill, expanded, toggle, onOpen)
        return
    }
    val big = largeText()
    val singleTime = !compact && schedule?.minutes?.size == 1
    Surface(onClick = onOpen, color = forest.colors.surface, shape = MaterialTheme.shapes.large,
        border = forest.border, modifier = modifier.fillMaxWidth()) {
        Column(Modifier.heightIn(min = 98.dp).padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterVertically)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (!big) Box(Modifier.alpha(if (compact) .55f else 1f)) {
                    FormIcon(med.form, med.color, if (compact) 44 else 56, 16.dp, med.iconShape)
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(med.name, style = MaterialTheme.typography.titleMedium)
                    if (med.stockEnabled) {
                        val amount = stockAmount(med.form, med.stock)
                        Text(stringResource(if (med.isLowStock) R.string.today_stock_low else R.string.stock_balance_value, amount),
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (med.isLowStock) warningInk() else forest.colors.onSurfaceVariant)
                    }
                    if (schedule != null) {
                        val dose = scheduleDose(schedule)
                        MedicationSummary(if (compact) dose else "$dose · ${scheduleDays(schedule)}")
                        if (big && singleTime) Text(scheduleTimes(schedule),
                            style = MaterialTheme.typography.labelLarge, color = forest.colors.primary)
                    }
                }
                if ((!big && singleTime) || onRefill != null) {
                    Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (!big && singleTime) Text(scheduleTimes(schedule),
                            style = MaterialTheme.typography.titleSmall, color = forest.colors.primary)
                        if (onRefill != null) IconButton(onClick = onRefill, modifier = Modifier.size(forest.target)) {
                            Icon(Icons.Default.Add, stringResource(R.string.stock_refill_named, med.name),
                                tint = forest.colors.primary)
                        }
                    }
                }
            }
            if (pausedUntil != null) PauseStatus(pausedUntil)
            else if (status != null) Text(status, style = MaterialTheme.typography.labelMedium, color = forest.colors.primary)
            if (schedule != null && !compact) {
                if (!singleTime) Text(scheduleTimes(schedule), style = MaterialTheme.typography.labelLarge,
                    color = forest.colors.primary)
                courseSummary(schedule)?.let { MedicationSummary(it) }
            }
            forecast?.let { MedicationSummary(forecastLabel(it, med.form)) }
        }
    }
}

@Composable
internal fun PauseStatus(pausedUntil: LocalDate) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Surface(Modifier.size(18.dp), shape = CircleShape, color = warningInk()) {
            Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width(2.dp).height(7.dp).background(MaterialTheme.colorScheme.surface,
                    RoundedCornerShape(1.dp)))
                Spacer(Modifier.width(2.dp))
                Box(Modifier.width(2.dp).height(7.dp).background(MaterialTheme.colorScheme.surface,
                    RoundedCornerShape(1.dp)))
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(stringResource(R.string.paused), style = MaterialTheme.typography.titleSmall,
                color = warningInk())
            Text(stringResource(R.string.schedule_resume_on, localDate(pausedUntil.plusDays(1))),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun MedicationSummary(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
internal fun scheduleDays(schedule: Schedule): String {
    if (schedule.intervalDays > 1) return stringResource(R.string.schedule_interval, schedule.intervalDays)
    if (schedule.weekdays == 127) return stringResource(R.string.schedule_daily)
    val locale = locale()
    return DayOfWeek.entries.filter { schedule.weekdays and (1 shl (it.value - 1)) != 0 }
        .joinToString(", ") { it.getDisplayName(TextStyle.SHORT_STANDALONE, locale).trimEnd('.') }
}

@Composable
internal fun scheduleDose(schedule: Schedule): String =
    if (schedule.quantities.values.all { it == schedule.quantity }) displayAmount(schedule.form, schedule.quantity)
    else stringResource(R.string.mixed_doses)

@Composable
internal fun scheduleTimes(schedule: Schedule): String = scheduleTimeLabels(schedule).joinToString(" · ")

@Composable
internal fun scheduleTimeLabels(schedule: Schedule): List<String> {
    val times = mutableListOf<String>()
    for (minute in schedule.minutes) times.add(localTime(LocalTime.ofSecondOfDay(minute * 60L)))
    return times
}

@Composable
internal fun courseSummary(schedule: Schedule): String? {
    val end = schedule.endDay?.let(LocalDate::ofEpochDay) ?: return null
    return if (schedule.courseDays != null) stringResource(R.string.course_days_end, schedule.courseDays, localDate(end))
    else stringResource(R.string.course_calculated_end, localDate(end))
}

@Composable
internal fun forecastLabel(forecast: StockForecast, form: Form? = null): String {
    if (forecast.coversCourse) return stringResource(R.string.stock_forecast_course)
    val date = forecast.date ?: return stringResource(R.string.stock_forecast_insufficient)
    val locale = locale()
    val skeleton = if (date.year == LocalDate.now().year) "MMMMd" else "yMMMMd"
    val pattern = DateFormat.getBestDateTimePattern(locale, skeleton)
    val lastDay = date.format(DateTimeFormatter.ofPattern(pattern, locale))
    // Drops, sprays and millilitres are counted by eye, so their coverage is only a guess.
    val approximate = form == Form.DROPS || form == Form.SPRAY || form == Form.MILLILITER
    return pluralStringResource(
        if (approximate) R.plurals.stock_forecast_approx else R.plurals.stock_forecast,
        forecast.days.toInt(), forecast.days, lastDay,
    )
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
    var adHoc by remember { mutableStateOf(false) }
    var deleteDialog by rememberSaveable { mutableStateOf(false) }
    val today = localDateTime(clock).toLocalDate().toEpochDay()
    val pausedUntilDay = med.pauseUntilDay?.takeIf { it >= today }
    val marked by remember(today) { ui.repo.dao.observeMarkIdsFrom(today) }.collectAsStateWithLifecycle(null)
    val forecast = remember(med, schedule, clock, marked) { marked?.let { stockForecast(med, schedule, clock, it) } }
    val editSchedule = if (med.archived) null else onEdit
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        GroupCard(shadowElevation = LocalForest.current.elevation) {
            Row(Modifier.padding(18.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                if (!largeText()) Box(Modifier.alpha(if (med.archived || med.schedulePaused) .48f else 1f)) {
                    FormIcon(med.form, med.color, 56, iconShape = med.iconShape)
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(med.name, style = MaterialTheme.typography.headlineSmall)
                    Text(if (pausedUntilDay != null && !med.archived && !med.schedulePaused) {
                        stringResource(R.string.notification_paused_until, localDate(LocalDate.ofEpochDay(pausedUntilDay)))
                    } else stringResource(when {
                        med.archived -> R.string.archived
                        med.schedulePaused -> R.string.schedule_paused
                        schedule == null -> R.string.medication_no_schedule
                        else -> formLabel(med.form)
                    }), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        if (schedule != null) {
            SectionLabel(stringResource(R.string.general), Modifier.padding(start = 4.dp))
            GroupCard {
                MedicationDetail(R.string.med_intake_amount_field, scheduleDose(schedule), editSchedule)
                if (med.dosage.isNotBlank()) {
                    RowDivider()
                    MedicationDetail(R.string.cabinet_dosage, med.dosage, editSchedule)
                }
                med.expiresOn?.let { expires ->
                    RowDivider()
                    MedicationDetail(R.string.cabinet_expiry, localDate(LocalDate.ofEpochDay(expires)), editSchedule)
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
        } else {
            SectionLabel(stringResource(R.string.general), Modifier.padding(start = 4.dp))
            GroupCard {
                MedicationDetail(R.string.med_intake_amount_field,
                    med.defaultQuantity?.let { displayAmount(med.form, it) } ?: stringResource(R.string.not_set),
                    editSchedule)
                if (med.dosage.isNotBlank()) {
                    RowDivider()
                    MedicationDetail(R.string.cabinet_dosage, med.dosage, editSchedule)
                }
                med.expiresOn?.let { expires ->
                    RowDivider()
                    MedicationDetail(R.string.cabinet_expiry, localDate(LocalDate.ofEpochDay(expires)), editSchedule)
                }
                if (med.notes.isNotBlank()) {
                    RowDivider()
                    MedicationDetail(R.string.notes, med.notes, editSchedule)
                }
            }
        }
        SectionLabel(stringResource(R.string.stock), Modifier.padding(start = 4.dp))
        GroupCard {
            SettingRow(stringResource(R.string.stock_balance),
                if (med.stockEnabled) displayAmount(med.form, med.stock) else stringResource(R.string.stock_off),
                onClick = onStock)
            if (forecast != null) {
                RowDivider()
                MedicationDetail(R.string.stock_forecast_title, forecastLabel(forecast), null)
            }
        }
        GroupCard {
            if (!med.archived && schedule != null) {
                SettingRow(stringResource(R.string.reminders),
                    if (med.paused) stringResource(R.string.paused) else stringResource(alertLabel(med.alertMode)), onClick = onAlerts)
                RowDivider()
            }
            SettingRow(stringResource(R.string.review_history), onClick = onHistory)
        }
        if (!med.archived && med.stockEnabled && med.stock <= 0) Text(
            stringResource(R.string.stock_finished_hint),
            Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        FlowRowCompat {
            if (!med.archived) SecondaryAction(onEdit) { Text(stringResource(R.string.edit_medication)) }
            if (!med.archived) TextButton(onClick = { adHoc = true }) { Text(stringResource(R.string.adhoc_record)) }
            if (!med.archived && schedule != null) TextButton(onClick = {
                when {
                    med.schedulePaused -> ui.update(R.string.schedule_resumed) {
                        ui.repo.setSchedulePaused(med.id, false)
                        ui.refreshReminders()
                    }
                    pausedUntilDay != null -> ui.update(R.string.reminders_resumed) {
                        ui.repo.clearNotificationPause(med.id)
                        ui.refreshReminders()
                    }
                    else -> pauseDialog = true
                }
            }) {
                Text(stringResource(when {
                    med.schedulePaused -> R.string.schedule_resume
                    pausedUntilDay != null -> R.string.resume_reminders
                    else -> R.string.schedule_pause
                }))
            }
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
    if (deleteDialog) PillAlertDialog(
        onDismissRequest = { deleteDialog = false },
        title = { Text(stringResource(R.string.delete_medication_title)) },
        text = { Text(stringResource(R.string.delete_medication_body, med.name)) },
        confirmButton = {
            MainAction(destructive = true,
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
        dismissButton = { DialogAction(primary = false, onClick = { deleteDialog = false }) { Text(stringResource(R.string.cancel)) } },
    )
    if (pauseDialog) PauseScheduleDialog(med, schedule, ui) { pauseDialog = false }
    if (adHoc) AdHocIntakeSheet(listOf(med), LocalDate.ofEpochDay(today), ui, med.id) { adHoc = false }
    if (archiveDialog) PillAlertDialog(
        onDismissRequest = { archiveDialog = false },
        title = { Text(stringResource(R.string.archive)) },
        text = { Text(stringResource(R.string.archive_body)) },
        confirmButton = {
            DialogAction(onClick = {
                archiveDialog = false
                ui.update(R.string.archived_saved) {
                    ui.repo.setArchived(med.id, true)
                    ui.refreshReminders()
                }
            }) { Text(stringResource(R.string.archive)) }
        },
        dismissButton = { DialogAction(primary = false, onClick = { archiveDialog = false }) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun PauseScheduleDialog(
    med: Medication, schedule: Schedule?, ui: UiActions, onDismiss: () -> Unit,
) {
    var indefinite by remember { mutableStateOf(med.schedulePaused) }
    var until by remember {
        mutableStateOf(med.pauseUntilDay?.takeIf { it >= LocalDate.now().toEpochDay() }
            ?.let(LocalDate::ofEpochDay) ?: LocalDate.now().plusDays(1))
    }
    var picking by remember { mutableStateOf(false) }
    val today = LocalDate.now()
    PillAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.pause_reminders_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Text(stringResource(R.string.pause_reminders_body))
                Row(Modifier.fillMaxWidth()
                    .clickable(interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                        indication = null) { indefinite = true }
                    .padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(indefinite, onClick = { indefinite = true })
                    Text(stringResource(R.string.pause_indefinite))
                }
                Row(Modifier.fillMaxWidth()
                    .clickable(interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                        indication = null) { indefinite = false }
                    .padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(!indefinite, onClick = { indefinite = false })
                    Text(stringResource(R.string.pause_until_date))
                }
                if (!indefinite) {
                    GroupCard {
                        SettingRow(stringResource(R.string.pause_date), localDate(until)) { picking = true }
                    }
                    Text(stringResource(R.string.pause_resume_on, localDate(until.plusDays(1))),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (schedule?.endDay?.let { it < until.toEpochDay() } == true && !indefinite) {
                    Text(stringResource(R.string.pause_after_course), style = MaterialTheme.typography.bodySmall,
                        color = warningInk())
                }
            }
        },
        confirmButton = {
            DialogAction(onClick = {
                onDismiss()
                if (indefinite) {
                    ui.update(R.string.schedule_paused) {
                        ui.repo.setSchedulePaused(med.id, true)
                        ui.refreshReminders()
                    }
                } else {
                    ui.update(R.string.reminders_paused) {
                        ui.repo.pauseUntil(med.id, until.toEpochDay())
                        ui.refreshReminders()
                    }
                }
            }) { Text(stringResource(R.string.pause_action)) }
        },
        dismissButton = { DialogAction(primary = false, onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
    if (picking) ScheduleDatePicker(until, onDismiss = { picking = false }) { date ->
        until = date.coerceAtLeast(today)
        picking = false
    }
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
    var dosage by rememberSaveable { mutableStateOf(med?.dosage.orEmpty()) }
    var expiresOn by rememberSaveable { mutableStateOf(med?.expiresOn) }
    var pickingExpiry by rememberSaveable { mutableStateOf(false) }
    var amount by rememberSaveable {
        mutableStateOf(schedule?.let { quantityString(it.quantity) }
            ?: med?.defaultQuantity?.let(::quantityString).orEmpty())
    }
    var noSchedule by rememberSaveable { mutableStateOf(med != null && schedule == null) }
    var notes by rememberSaveable { mutableStateOf(med?.notes.orEmpty()) }
    var start by rememberSaveable { mutableLongStateOf(originalStart) }
    var dateEnd by rememberSaveable { mutableStateOf(schedule?.endDay) }
    var courseMode by rememberSaveable { mutableStateOf(
        when { schedule?.courseDays != null -> CourseMode.DAYS; schedule?.endDay != null -> CourseMode.DATE; else -> CourseMode.OPEN }
    ) }
    var chooseCourse by rememberSaveable { mutableStateOf(false) }
    var chooseRepeat by rememberSaveable { mutableStateOf(false) }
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
    var intervalMode by rememberSaveable { mutableStateOf((schedule?.intervalDays ?: 1) > 1) }
    var intervalText by rememberSaveable {
        mutableStateOf((schedule?.intervalDays ?: 1).takeIf { it > 1 }?.toString() ?: "2")
    }
    var quantities by rememberSaveable(
        stateSaver = listSaver<Map<Int, Long>, Long>(
            save = { values -> values.flatMap { listOf(it.key.toLong(), it.value) } },
            restore = { values -> values.chunked(2).associate { it[0].toInt() to it[1] } },
        ),
    ) { mutableStateOf(schedule?.quantities.orEmpty()) }
    var quantityMinute by rememberSaveable { mutableStateOf<Int?>(null) }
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
    val intervalDays = if (intervalMode) intervalText.toIntOrNull() ?: 0 else 1
    val effectiveQuantities = quantities.filterKeys { it in times }
    val normalizedQuantities = effectiveQuantities.filterValues { parsed != null && it != parsed }
    val originalNoSchedule = med != null && schedule == null
    val originalAmount = if (med != null && schedule == null) med.defaultQuantity?.let(::quantityString).orEmpty()
    else schedule?.let { quantityString(it.quantity) }.orEmpty()
    val originalDosage = med?.dosage.orEmpty()
    val dirty = name != med?.name.orEmpty() || form != (med?.form ?: Form.CAPSULE) || color != (med?.color ?: DEFAULT_MEDICATION_COLOR) || iconShape != med?.iconShape ||
        dosage != originalDosage || expiresOn != med?.expiresOn || amount != originalAmount || noSchedule != originalNoSchedule ||
        notes != med?.notes.orEmpty() || start != originalStart || end != schedule?.endDay || duration != schedule?.courseDays ||
        (courseMode == CourseMode.DAYS && end == null) ||
        weekdays != (schedule?.weekdays ?: 127) || times != schedule?.minutes.orEmpty() ||
        intervalDays != (schedule?.intervalDays ?: 1) || normalizedQuantities != schedule?.quantities.orEmpty() ||
        stockEnabled
    SideEffect { onEditingState(dirty, saving) }
    val paper = LocalForest.current.paper
    val editorScroll = rememberScrollState()
    LaunchedEffect(tab, error) { if (paper) editorScroll.scrollTo(0) }
    val tabs = listOf(R.string.general, R.string.schedule, if (med == null) R.string.stock else R.string.notes)
    Column(Modifier.fillMaxSize().imePadding()) {
        if (!paper) PrimaryTabRow(selectedTabIndex = tab, containerColor = MaterialTheme.colorScheme.background) {
            tabs.forEachIndexed { index, label ->
                Tab(selected = tab == index, onClick = { focus.clearFocus(); tab = index; error = null }, text = { Text(stringResource(label)) })
            }
        }
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(editorScroll)
            .padding(horizontal = 16.dp, vertical = 13.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (paper) error?.let {
                Text(stringResource(it), color = MaterialTheme.colorScheme.error)
            }
            if (paper) PaperTabs(tabs, tab) {
                focus.clearFocus()
                tab = it
                error = null
            }
            when (tab) {
                0 -> {
                    Text(stringResource(R.string.required_fields), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    MedicationField(name, { name = it.take(80) }, R.string.med_name, required = true)
                    if (paper) {
                        PaperPickerField(stringResource(R.string.accounting_form), stringResource(formLabel(form)), form, color) {
                            focus.clearFocus()
                            chooseForm = true
                        }
                        PaperPickerField(stringResource(R.string.med_appearance),
                            stringResource(R.string.appearance_summary, stringResource(iconLabel(iconShape ?: form.defaultIcon)),
                                stringResource(medicationColorLabel(color))), form, color, iconShape) {
                            focus.clearFocus()
                            appearance = true
                        }
                    } else {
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
                    }
                    QuantityField(amount, { amount = it }, R.string.med_intake_amount_field, R.string.dose_amount_help,
                        required = !noSchedule)
                    MedicationField(dosage, { dosage = it.take(MAX_DOSAGE_LENGTH) }, R.string.cabinet_dosage,
                        helper = R.string.cabinet_dosage_help, maxLines = 2)
                    GroupCard {
                        SettingRow(stringResource(R.string.cabinet_expiry),
                            expiresOn?.let { localDate(LocalDate.ofEpochDay(it)) }
                                ?: stringResource(R.string.cabinet_no_expiry)) { pickingExpiry = true }
                        if (expiresOn != null) {
                            RowDivider()
                            TextButton(onClick = { expiresOn = null }, modifier = Modifier.padding(horizontal = 10.dp)) {
                                Text(stringResource(R.string.cabinet_clear_expiry))
                            }
                        }
                    }
                }
                1 -> {
                    GroupCard {
                        ToggleRow(stringResource(R.string.schedule_enabled), !noSchedule,
                            stringResource(R.string.schedule_enabled_help)) { enabled -> noSchedule = !enabled }
                    }
                    if (noSchedule) {
                        Text(stringResource(R.string.no_schedule_help), Modifier.padding(horizontal = 4.dp),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(stringResource(R.string.no_schedule_amount_help), Modifier.padding(horizontal = 4.dp),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } else {
                        GroupCard {
                            SettingRow(stringResource(R.string.date_start), localDate(LocalDate.ofEpochDay(start))) {
                                editingDate = false
                            }
                            RowDivider()
                            SettingRow(stringResource(R.string.repeat_mode),
                                stringResource(if (intervalMode) R.string.repeat_interval_days else R.string.repeat_weekdays)) {
                                chooseRepeat = true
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
                        if (intervalMode) {
                            MedicationField(intervalText, { value -> intervalText = value.filter { it in '0'..'9' }.take(3) },
                                R.string.interval_days, required = true, helper = R.string.interval_help,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                        } else {
                            SectionLabel(stringResource(R.string.days_of_week))
                            WeekdaySelector(weekdays) { weekdays = it }
                        }
                        if (courseMode == CourseMode.DAYS) {
                            MedicationField(daysText, { daysText = it.filter { ch -> ch in '0'..'9' }.take(7) },
                                R.string.course_days_count, required = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                            if (end != null) SectionLabel(stringResource(R.string.course_calculated_end, localDate(LocalDate.ofEpochDay(end))))
                        }
                        SectionLabel(stringResource(R.string.times))
                        GroupCard {
                            times.forEach { minute ->
                                val time = LocalTime.ofSecondOfDay(minute * 60L)
                                val effective = quantities[minute] ?: parsed ?: 1
                                val remove: @Composable () -> Unit = {
                                    IconButton(onClick = {
                                        times = times - minute
                                        quantities = quantities - minute
                                    }) {
                                        Icon(Icons.Default.Close, stringResource(R.string.remove_time, localTime(time)))
                                    }
                                }
                                if (paper) {
                                    Column {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Box(Modifier.weight(1f).clickable(role = Role.Button) { editingMinute = minute }
                                                .heightIn(min = LocalForest.current.target).padding(horizontal = 14.dp),
                                                contentAlignment = Alignment.CenterStart) { PaperTime(localTime(time)) }
                                            remove()
                                        }
                                        SettingRow(stringResource(R.string.quantity), stockAmount(form, effective)) {
                                            quantityMinute = minute
                                        }
                                    }
                                } else Row(Modifier.fillMaxWidth().padding(start = 1.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Box(Modifier.weight(1f)) {
                                        SettingRow(localTime(time)) {
                                            editingMinute = minute
                                        }
                                    }
                                    TextButton(onClick = { quantityMinute = minute }) {
                                        Text(stockAmount(form, effective))
                                    }
                                    remove()
                                }
                                RowDivider()
                            }
                            SettingRow(stringResource(R.string.add_time)) {
                                editingMinute = -1
                            }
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
            if (!paper) error?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        }
        MainAction(onClick = {
            val invalidAmount = if (noSchedule) amount.isNotBlank() && (parsed == null || parsed < 1)
                else parsed == null || parsed < 1
            val issue = when {
                name.isBlank() -> 0 to R.string.name_required
                invalidAmount -> 0 to R.string.invalid_quantity
                !noSchedule && times.isEmpty() -> 1 to R.string.invalid_schedule
                !noSchedule && intervalMode && intervalDays !in 2..365 -> 1 to R.string.invalid_interval
                !noSchedule && !intervalMode && weekdays == 0 -> 1 to R.string.invalid_schedule
                !noSchedule && courseMode == CourseMode.DAYS && end == null -> 1 to R.string.course_invalid_days
                !noSchedule && end?.let { it < start } == true -> 1 to R.string.invalid_range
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
                        val trimmedDosage = dosage.trim()
                        val draft = (med ?: Medication(id, name, form, color, stockEnabled = stockEnabled))
                            .copy(name = name.trim(), notes = notes.trim(), form = form, color = color, iconShape = iconShape,
                                dosage = trimmedDosage, expiresOn = expiresOn,
                                defaultQuantity = if (noSchedule) parsed else null)
                        val plan = if (noSchedule) null else Schedule(
                            "", id, draft.name, form, color, trimmedDosage, requireNotNull(parsed),
                            start, end, if (intervalMode) 127 else weekdays, times.toList(), 0,
                            iconShape = iconShape, courseDays = duration,
                            intervalDays = intervalDays,
                            quantities = normalizedQuantities,
                        )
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
    if (appearance) MedicationAppearanceSheet(name, iconShape ?: form.defaultIcon, color,
        onDismiss = { appearance = false },
        onApply = { pickedShape, pickedColor ->
            iconShape = pickedShape.takeUnless { it == form.defaultIcon }
            color = pickedColor
            appearance = false
        })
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
    if (chooseRepeat) ChoiceDialog(stringResource(R.string.repeat_mode), listOf(false, true), intervalMode,
        { stringResource(if (it) R.string.repeat_interval_days else R.string.repeat_weekdays) },
        { chooseRepeat = false }) { interval ->
        intervalMode = interval
        if (interval && intervalText.toIntOrNull() !in 2..365) intervalText = "2"
    }
    quantityMinute?.let { minute ->
        QuantityDialog(R.string.quantity, quantityString(quantities[minute] ?: parsed ?: 1), allowEmpty = false,
            onDismiss = { quantityMinute = null }) { value ->
            quantities = quantities + (minute to requireNotNull(value))
        }
    }
    editingDate?.let { isEnd ->
        ScheduleDatePicker(LocalDate.ofEpochDay(if (isEnd) dateEnd ?: start else start), onDismiss = { editingDate = null }) { date ->
            if (isEnd) dateEnd = date.toEpochDay() else start = date.toEpochDay()
            editingDate = null
        }
    }
    editingMinute?.let { minute ->
        val initialTime = if (minute >= 0) LocalTime.ofSecondOfDay(minute * 60L) else LocalTime.now()
        ScheduleTimePicker(initialTime, onDismiss = { editingMinute = null }) { time ->
            val next = time.hour * 60 + time.minute
            if (next != minute && next in times) {
                ui.message(R.string.time_already_added)
            } else {
                times = (times - minute + next).sorted()
                if (minute >= 0 && minute != next && minute in quantities) {
                    quantities = quantities - minute + (next to requireNotNull(quantities[minute]))
                }
            }
            editingMinute = null
        }
    }
    if (pickingExpiry) {
        ScheduleDatePicker(expiresOn?.let(LocalDate::ofEpochDay) ?: today,
            onDismiss = { pickingExpiry = false }) {
            expiresOn = it.toEpochDay()
            pickingExpiry = false
        }
    }
}

@Composable
fun QuantityField(value: String, onChange: (String) -> Unit, label: Int, helper: Int? = null,
                  required: Boolean = false, suffix: String? = null) {
    MedicationField(value, { onChange(it.take(24)) }, label, required, helper,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), suffix = suffix)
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
            GroupCard(shadowElevation = LocalForest.current.elevation) {
                Column(Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(13.dp)) {
                        if (!largeText()) FormIcon(med.form, med.color, 56, 16.dp, med.iconShape)
                        Column(Modifier.weight(1f)) {
                            SectionLabel(med.name)
                            Text(if (med.stockEnabled) displayAmount(med.form, med.stock) else stringResource(R.string.stock_off),
                                style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.primary)
                        }
                    }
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
                if (LocalForest.current.paper) {
                    PaperButton({ refill = true }) { Text(stringResource(R.string.stock_add)) }
                    PaperButton({ editCount = true }, Modifier.padding(top = 8.dp), primary = false) { Text(stringResource(R.string.stock_count)) }
                } else {
                    FilledTonalButton(onClick = { refill = true }) { Text(stringResource(R.string.stock_add)) }
                    OutlinedButton(onClick = { editCount = true }) { Text(stringResource(R.string.stock_count)) }
                }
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
                if (LocalForest.current.paper) Column(Modifier.fillMaxWidth().padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(stringResource(label), style = MaterialTheme.typography.titleMedium)
                    Text("${localDate(date.toLocalDate())} · ${localTime(date.toLocalTime())}",
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text((if (change.delta > 0) "+" else "") + stockAmount(med.form, change.delta),
                        style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
                    Text(stringResource(R.string.stock_after, stockAmount(med.form, change.balance)))
                } else Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically,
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
    PillAlertDialog(onDismissRequest = onDismiss, title = { Text(stringResource(title)) },
        text = {
            QuantityField(value, { value = it }, R.string.quantity,
                if (allowEmpty) R.string.stock_threshold_hint else null)
        }, confirmButton = {
            DialogAction(enabled = valid, onClick = { onSave(parsed); onDismiss() }) { Text(stringResource(R.string.save)) }
        }, dismissButton = { DialogAction(onDismiss, primary = false) { Text(stringResource(R.string.cancel)) } })
}
