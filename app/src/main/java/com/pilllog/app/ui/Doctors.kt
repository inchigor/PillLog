package com.pilllog.app.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pilllog.app.R
import com.pilllog.app.data.APPOINTMENT_LEAD_MINUTES
import com.pilllog.app.data.Appointment
import com.pilllog.app.data.Doctor
import com.pilllog.app.data.MAX_ADDRESS_LENGTH
import com.pilllog.app.data.MAX_CLINIC_LENGTH
import com.pilllog.app.data.MAX_NAME_LENGTH
import com.pilllog.app.data.MAX_NOTES_LENGTH
import com.pilllog.app.data.MAX_PHONE_LENGTH
import com.pilllog.app.data.MAX_SPECIALTY_LENGTH
import com.pilllog.app.data.MAX_TITLE_LENGTH
import com.pilllog.app.data.Preferences
import com.pilllog.app.data.appointmentTimestamp
import com.pilllog.app.data.localDateTime
import java.time.LocalDate
import java.time.LocalTime
import java.util.UUID

@Composable
fun DoctorsScreen(
    doctors: List<Doctor>,
    appointments: List<Appointment>,
    clock: Long,
    header: ForestActions,
    tab: Int,
    onTab: (Int) -> Unit,
    onAddDoctor: () -> Unit,
    onOpenDoctor: (String) -> Unit,
    onAddAppointment: () -> Unit,
    onOpenAppointment: (String) -> Unit,
) {
    val paper = LocalForest.current.paper
    val byId = remember(doctors) { doctors.associateBy { it.id } }
    val upcoming = remember(appointments, clock) {
        appointments.filter { it.attended == null && it.timestamp() > clock }.sortedBy { it.timestamp() }
    }
    val past = remember(appointments, clock) {
        appointments.filter { it.attended != null || it.timestamp() <= clock }.sortedByDescending { it.timestamp() }
    }
    val add = if (tab == 1) onAddDoctor else onAddAppointment
    ForestList {
        item("doctors-header") {
            if (paper) Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                ForestTitle(stringResource(R.string.doctors), header)
                Row(Modifier.padding(horizontal = LocalForest.current.gutter)) {
                    PaperButton(add, Modifier.weight(1f)) {
                        Text(stringResource(if (tab == 1) R.string.doctor_add else R.string.appointment_add))
                    }
                }
            } else CatalogHeader(stringResource(R.string.doctors),
                if (tab == 0) appointments.size else doctors.size, header, add,
                countPlural = if (tab == 0) R.plurals.appointment_count else R.plurals.doctor_count)
        }
        item("doctors-tabs") {
            val titles = listOf(R.string.appointments, R.string.doctors)
            if (paper) PaperTabs(titles, tab, onTab)
            else PrimaryTabRow(selectedTabIndex = tab, containerColor = MaterialTheme.colorScheme.background) {
                titles.forEachIndexed { index, label ->
                    Tab(selected = tab == index, onClick = { onTab(index) }, text = { Text(stringResource(label)) })
                }
            }
        }
        if (tab == 0) {
            when {
                appointments.isEmpty() -> item("appointments-empty") {
                    if (paper) PaperEmpty(stringResource(R.string.appointments_empty), stringResource(R.string.appointments_empty_body))
                    else EmptyState(stringResource(R.string.appointments_empty),
                        stringResource(R.string.appointments_empty_body), stringResource(R.string.appointment_add), onAddAppointment)
                }
                else -> {
                    if (upcoming.isNotEmpty()) {
                        item("appointments-upcoming") {
                            SectionLabel(stringResource(R.string.appointments_upcoming), Modifier.listLabel())
                        }
                        items(upcoming, key = { "upcoming-${it.id}" }) { appointment ->
                            AppointmentCard(appointment, appointment.doctorId?.let(byId::get), clock) { onOpenAppointment(appointment.id) }
                        }
                    }
                    if (past.isNotEmpty()) {
                        item("appointments-past") {
                            SectionLabel(stringResource(R.string.appointments_past), Modifier.listLabel())
                        }
                        items(past, key = { "past-${it.id}" }) { appointment ->
                            AppointmentCard(appointment, appointment.doctorId?.let(byId::get), clock) { onOpenAppointment(appointment.id) }
                        }
                    }
                }
            }
        } else {
            if (doctors.isEmpty()) item("doctors-empty") {
                if (paper) PaperEmpty(stringResource(R.string.doctors_empty), stringResource(R.string.doctors_empty_body))
                else EmptyState(stringResource(R.string.doctors_empty),
                    stringResource(R.string.doctors_empty_body), stringResource(R.string.doctor_add), onAddDoctor)
            } else items(doctors, key = { it.id }) { doctor ->
                DoctorCard(doctor, upcoming.count { it.doctorId == doctor.id }) { onOpenDoctor(doctor.id) }
            }
        }
    }
}

private fun Modifier.listLabel() = padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 6.dp)

@Composable
private fun AppointmentCard(appointment: Appointment, doctor: Doctor?, clock: Long, onOpen: () -> Unit) {
    val forest = LocalForest.current
    val date = LocalDate.ofEpochDay(appointment.day)
    val time = LocalTime.ofSecondOfDay(appointment.minute * 60L)
    val past = appointment.attended != null || appointment.timestamp() <= clock
    Surface(onClick = onOpen, color = forest.cardColor, shape = MaterialTheme.shapes.large,
        border = forest.border, modifier = Modifier.fillMaxWidth().padding(horizontal = forest.gutter)) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("${localDate(date)} · ${localTime(time)}", Modifier.weight(1f),
                    style = MaterialTheme.typography.titleMedium,
                    color = if (past) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface)
                AppointmentStatus(appointment.attended, past)
            }
            Text(doctor?.name ?: appointment.title.ifBlank { stringResource(R.string.appointment_no_doctor) },
                style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val detail = listOf(doctor?.specialty.orEmpty(), doctor?.clinic.orEmpty()).filter { it.isNotBlank() }
            if (detail.isNotEmpty()) Text(detail.joinToString(" · "), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (appointment.notes.isNotBlank()) Text(appointment.notes, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun AppointmentStatus(attended: Boolean?, past: Boolean) {
    val text = when (attended) {
        true -> R.string.appointment_attended
        false -> R.string.appointment_missed
        null -> if (past) R.string.appointment_unmarked else null
    } ?: return
    Text(stringResource(text), style = MaterialTheme.typography.labelMedium,
        color = if (attended == true) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun DoctorCard(doctor: Doctor, upcoming: Int, onOpen: () -> Unit) {
    val forest = LocalForest.current
    Surface(onClick = onOpen, color = forest.cardColor, shape = MaterialTheme.shapes.large,
        border = forest.border, modifier = Modifier.fillMaxWidth().padding(horizontal = forest.gutter)) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (!largeText()) DoctorAvatar(doctor.name)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(doctor.name, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (doctor.specialty.isNotBlank()) Text(doctor.specialty,
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (doctor.clinic.isNotBlank()) Text(doctor.clinic, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (doctor.phone.isNotBlank()) Text(doctor.phone, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (upcoming > 0) Text(pluralStringResource(R.plurals.doctor_appointments, upcoming, upcoming),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun DoctorAvatar(name: String) {
    val initials = name.trim().split(Regex("\\s+")).take(2).mapNotNull { it.firstOrNull()?.uppercaseChar() }
        .joinToString("")
    Box(Modifier.size(44.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer),
        contentAlignment = Alignment.Center) {
        Text(initials, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onPrimaryContainer)
    }
}

@Composable
fun DoctorEditorScreen(doctor: Doctor?, ui: UiActions, close: () -> Unit) {
    val newId = rememberSaveable(doctor?.id) { UUID.randomUUID().toString() }
    var name by rememberSaveable(doctor?.id) { mutableStateOf(doctor?.name.orEmpty()) }
    var specialty by rememberSaveable(doctor?.id) { mutableStateOf(doctor?.specialty.orEmpty()) }
    var clinic by rememberSaveable(doctor?.id) { mutableStateOf(doctor?.clinic.orEmpty()) }
    var phone by rememberSaveable(doctor?.id) { mutableStateOf(doctor?.phone.orEmpty()) }
    var address by rememberSaveable(doctor?.id) { mutableStateOf(doctor?.address.orEmpty()) }
    var notes by rememberSaveable(doctor?.id) { mutableStateOf(doctor?.notes.orEmpty()) }
    var deleteDialog by rememberSaveable { mutableStateOf(false) }
    var deleteCount by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(deleteDialog, doctor?.id) {
        if (deleteDialog && doctor != null) deleteCount = ui.repo.dao.appointmentsForDoctor(doctor.id).size
    }
    val paper = LocalForest.current.paper
    val trimmedName = name.trim()
    val nameTooLong = trimmedName.length > MAX_NAME_LENGTH
    val valid = trimmedName.isNotBlank() && !nameTooLong &&
        specialty.trim().length <= MAX_SPECIALTY_LENGTH &&
        clinic.trim().length <= MAX_CLINIC_LENGTH &&
        phone.trim().length <= MAX_PHONE_LENGTH &&
        address.trim().length <= MAX_ADDRESS_LENGTH &&
        notes.trim().length <= MAX_NOTES_LENGTH

    fun save() {
        val value = doctor?.copy(
            name = trimmedName, specialty = specialty.trim(), clinic = clinic.trim(),
            phone = phone.trim(), address = address.trim(), notes = notes.trim(),
        ) ?: Doctor(
            id = newId, name = trimmedName, specialty = specialty.trim(),
            clinic = clinic.trim(), phone = phone.trim(), address = address.trim(), notes = notes.trim(),
        )
        ui.update(R.string.doctor_saved) {
            ui.repo.saveDoctor(value)
            // A renamed doctor appears in already posted visit cards.
            ui.refreshReminders()
            close()
        }
    }

    Column(Modifier.fillMaxSize().then(if (paper) Modifier.imePadding() else Modifier)
        .verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionLabel(stringResource(R.string.doctor_main), Modifier.padding(start = 4.dp))
        GroupCard {
            Column(Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                MedicationField(name, { name = it }, R.string.doctor_name, required = true)
                if (trimmedName.isBlank()) Text(stringResource(R.string.name_required), color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall)
                else if (nameTooLong) Text(stringResource(R.string.field_too_long, MAX_NAME_LENGTH),
                    color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                MedicationField(specialty, { specialty = it }, R.string.doctor_specialty)
                if (specialty.trim().length > MAX_SPECIALTY_LENGTH) Text(
                    stringResource(R.string.field_too_long, MAX_SPECIALTY_LENGTH),
                    color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                MedicationField(clinic, { clinic = it }, R.string.doctor_clinic)
                if (clinic.trim().length > MAX_CLINIC_LENGTH) Text(
                    stringResource(R.string.field_too_long, MAX_CLINIC_LENGTH),
                    color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                MedicationField(phone, { phone = it }, R.string.doctor_phone,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone))
                if (phone.trim().length > MAX_PHONE_LENGTH) Text(
                    stringResource(R.string.field_too_long, MAX_PHONE_LENGTH),
                    color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                MedicationField(address, { address = it }, R.string.doctor_address, minLines = 2)
                if (address.trim().length > MAX_ADDRESS_LENGTH) Text(
                    stringResource(R.string.field_too_long, MAX_ADDRESS_LENGTH),
                    color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
        }
        SectionLabel(stringResource(R.string.notes), Modifier.padding(start = 4.dp))
        GroupCard {
            Column(Modifier.padding(15.dp)) {
                MedicationField(notes, { notes = it }, R.string.doctor_notes, minLines = 3, maxLines = 5)
                if (notes.trim().length > MAX_NOTES_LENGTH) Text(
                    stringResource(R.string.field_too_long, MAX_NOTES_LENGTH),
                    color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
        }
        MainAction(onClick = ::save, enabled = valid, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.save))
        }
        if (doctor != null) {
            TextButton(onClick = { deleteDialog = true }, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.doctor_delete_action), color = MaterialTheme.colorScheme.error)
            }
        }
    }

    if (deleteDialog && doctor != null) {
        PillAlertDialog(
            onDismissRequest = { deleteDialog = false },
            title = { Text(stringResource(R.string.doctor_delete_title)) },
            text = {
                // The count comes from the database, so the warning is never based on a half-loaded list.
                val count = deleteCount
                if (count != null) Text(if (count == 0) stringResource(R.string.doctor_delete_body_empty, doctor.name)
                else stringResource(R.string.doctor_delete_body, doctor.name, count))
            },
            confirmButton = {
                DialogAction(destructive = true, enabled = deleteCount != null, onClick = {
                    deleteDialog = false
                    ui.update(R.string.doctor_deleted) {
                        ui.repo.deleteDoctor(doctor.id)
                        ui.refreshReminders()
                        close()
                    }
                }) {
                    Text(stringResource(R.string.delete_medication_action),
                        color = if (LocalForest.current.paper) MaterialTheme.colorScheme.onError
                        else MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                DialogAction(primary = false, onClick = { deleteDialog = false }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
}

private data class DoctorChoice(val id: String?)

@Composable
fun AppointmentEditorScreen(
    appointment: Appointment?,
    doctors: List<Doctor>,
    clock: Long,
    ui: UiActions,
    close: () -> Unit,
    onAddDoctor: () -> Unit,
) {
    val context = LocalContext.current
    val prefs by ui.repo.preferences.collectAsStateWithLifecycle(Preferences())
    val newId = rememberSaveable(appointment?.id) { UUID.randomUUID().toString() }
    val today = localDateTime(clock).toLocalDate()
    var doctorId by rememberSaveable(appointment?.id) { mutableStateOf(appointment?.doctorId) }
    var free by rememberSaveable(appointment?.id) {
        mutableStateOf(appointment != null && appointment.doctorId == null)
    }
    var day by rememberSaveable(appointment?.id) {
        mutableLongStateOf(appointment?.day ?: today.toEpochDay())
    }
    var minute by rememberSaveable(appointment?.id) { mutableIntStateOf(appointment?.minute ?: 540) }
    var notes by rememberSaveable(appointment?.id) { mutableStateOf(appointment?.notes.orEmpty()) }
    var title by rememberSaveable(appointment?.id) { mutableStateOf(appointment?.title.orEmpty()) }
    var mark by rememberSaveable(appointment?.id) {
        mutableIntStateOf(when (appointment?.attended) { true -> 1; false -> 2; null -> 0 })
    }
    var dayNoticeMinute by rememberSaveable(appointment?.id) {
        mutableIntStateOf(appointment?.dayNoticeMinute ?: if (appointment == null) 540 else -1)
    }
    var leadMinutes by rememberSaveable(appointment?.id) {
        mutableIntStateOf(appointment?.leadMinutes ?: 120)
    }
    var visitNotice by rememberSaveable(appointment?.id) { mutableStateOf(appointment?.visitNotice ?: true) }
    var choosingDoctor by rememberSaveable { mutableStateOf(false) }
    var choosingMark by rememberSaveable { mutableStateOf(false) }
    var choosingLead by rememberSaveable { mutableStateOf(false) }
    var pickingDate by rememberSaveable { mutableStateOf(false) }
    var pickingTime by rememberSaveable { mutableStateOf(false) }
    var pickingDayNotice by rememberSaveable { mutableStateOf(false) }
    var deleteDialog by rememberSaveable { mutableStateOf(false) }
    var notificationsWarning by rememberSaveable { mutableStateOf(false) }
    val permissionRequest = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        ui.refreshReminders()
        if (granted) close() else notificationsWarning = true
    }
    val paper = LocalForest.current.paper
    val doctor = doctors.firstOrNull { it.id == doctorId }
    val date = LocalDate.ofEpochDay(day)
    val time = LocalTime.ofSecondOfDay(minute * 60L)
    val timestamp = appointmentTimestamp(day, minute)
    val future = timestamp > clock
    val trimmedTitle = title.trim()
    val trimmedNotes = notes.trim()
    val valid = when {
        doctorId != null -> doctor != null
        free || doctors.isEmpty() -> trimmedTitle.isNotBlank()
        else -> false
    } && trimmedTitle.length <= MAX_TITLE_LENGTH && trimmedNotes.length <= MAX_NOTES_LENGTH
    val dayNotice = dayNoticeMinute.takeIf { it >= 0 }
    val markLabel: @Composable (Int) -> String = { value ->
        stringResource(when (value) {
            1 -> R.string.appointment_attended
            2 -> R.string.appointment_missed
            else -> R.string.appointment_no_mark
        })
    }

    fun finishSave() {
        val hasNotices = dayNotice != null || leadMinutes > 0 || visitNotice
        val blocked = hasNotices && prefs.appointmentAlerts && !ui.app.reminders.access().notifications
        if (!blocked) {
            close()
            return
        }
        val runtimePermission = Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        if (runtimePermission) permissionRequest.launch(Manifest.permission.POST_NOTIFICATIONS)
        else notificationsWarning = true
    }

    fun save() {
        val movedTime = appointment != null && (appointment.day != day || appointment.minute != minute)
        // A clock change can make a marked visit look future; an unrelated edit must not erase it,
        // but an explicit move to the future drops a mark that would hide its reminders.
        val attended = when {
            future -> appointment?.attended.takeIf { !movedTime }
            else -> when (mark) { 1 -> true; 2 -> false; else -> null }
        }
        val value = appointment?.copy(
            doctorId = doctorId, day = day, minute = minute, notes = trimmedNotes, attended = attended,
            title = trimmedTitle, dayNoticeMinute = dayNotice, leadMinutes = leadMinutes,
            visitNotice = visitNotice,
        ) ?: Appointment(newId, doctorId, day, minute, trimmedNotes, attended, dayNoticeMinute = dayNotice,
            leadMinutes = leadMinutes, title = trimmedTitle, visitNotice = visitNotice)
        ui.update(R.string.appointment_saved) {
            ui.repo.saveAppointment(value)
            ui.refreshReminders()
            finishSave()
        }
    }

    fun openNotificationSettings() {
        runCatching {
            context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
        }
    }

    Column(Modifier.fillMaxSize().then(if (paper) Modifier.imePadding() else Modifier)
        .verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionLabel(stringResource(R.string.appointment_when), Modifier.padding(start = 4.dp))
        GroupCard {
            SettingRow(stringResource(R.string.appointment_doctor),
                doctor?.name ?: stringResource(if (doctorId == null && (free || doctors.isEmpty()))
                    R.string.appointment_no_doctor else R.string.appointment_choose_doctor)) {
                if (doctors.isEmpty()) onAddDoctor() else choosingDoctor = true
            }
            RowDivider()
            SettingRow(stringResource(R.string.appointment_date), localDate(date)) { pickingDate = true }
            RowDivider()
            SettingRow(stringResource(R.string.appointment_time), localTime(time)) { pickingTime = true }
            RowDivider()
            SettingRow(stringResource(R.string.appointment_notice_day),
                dayNotice?.let { localTime(LocalTime.ofSecondOfDay(it * 60L)) }
                    ?: stringResource(R.string.appointment_notice_off)) { pickingDayNotice = true }
            if (dayNotice != null) {
                RowDivider()
                TextButton(onClick = { dayNoticeMinute = -1 }, modifier = Modifier.padding(horizontal = 10.dp)) {
                    Text(stringResource(R.string.appointment_notice_clear))
                }
            }
            RowDivider()
            SettingRow(stringResource(R.string.appointment_notice_lead), leadLabel(leadMinutes)) { choosingLead = true }
            RowDivider()
            ToggleRow(stringResource(R.string.appointment_notice_visit), visitNotice) { visitNotice = it }
        }
        if (doctors.isEmpty()) Text(stringResource(R.string.appointments_need_doctor),
            Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        else if (doctorId == null && !free) Text(stringResource(R.string.appointment_choose_doctor_help),
            Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (doctorId == null) GroupCard {
            Column(Modifier.padding(15.dp)) {
                MedicationField(title, { title = it.take(MAX_TITLE_LENGTH) }, R.string.appointment_title_field,
                    required = true)
                if (trimmedTitle.length > MAX_TITLE_LENGTH) Text(
                    stringResource(R.string.field_too_long, MAX_TITLE_LENGTH),
                    color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
        }
        if (future) Text(stringResource(R.string.appointment_mark_future), Modifier.padding(horizontal = 4.dp),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        else {
            SectionLabel(stringResource(R.string.appointment_mark), Modifier.padding(start = 4.dp))
            GroupCard {
                SettingRow(stringResource(R.string.appointment_mark), markLabel(mark)) { choosingMark = true }
            }
        }
        SectionLabel(stringResource(R.string.notes), Modifier.padding(start = 4.dp))
        GroupCard {
            Column(Modifier.padding(15.dp)) {
                MedicationField(notes, { notes = it.take(MAX_NOTES_LENGTH) }, R.string.appointment_note,
                    minLines = 2, maxLines = 4)
                if (trimmedNotes.length > MAX_NOTES_LENGTH) Text(
                    stringResource(R.string.field_too_long, MAX_NOTES_LENGTH),
                    color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
        }
        MainAction(onClick = ::save, enabled = valid, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.save))
        }
        if (appointment != null) {
            TextButton(onClick = { deleteDialog = true }, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.appointment_delete_action), color = MaterialTheme.colorScheme.error)
            }
        }
    }

    if (choosingDoctor) {
        val choices: List<DoctorChoice?> = listOf<DoctorChoice?>(DoctorChoice(null)) + doctors.map { DoctorChoice(it.id) }
        val selected: DoctorChoice? = when {
            doctorId != null -> DoctorChoice(doctorId)
            free -> DoctorChoice(null)
            else -> null
        }
        ChoiceDialog(
            stringResource(R.string.appointment_doctor), choices, selected,
            { choice ->
                choice?.id?.let { id -> doctors.firstOrNull { it.id == id }?.name }
                    ?: stringResource(R.string.appointment_no_doctor)
            },
            { choosingDoctor = false },
        ) { picked ->
            if (picked != null) {
                doctorId = picked.id
                free = picked.id == null
            }
        }
    }
    if (choosingMark) ChoiceDialog(stringResource(R.string.appointment_mark), listOf(0, 1, 2), mark,
        markLabel, { choosingMark = false }) { mark = it }
    if (choosingLead) ChoiceDialog(stringResource(R.string.appointment_notice_lead), APPOINTMENT_LEAD_MINUTES,
        leadMinutes, { leadLabel(it) }, { choosingLead = false }) { leadMinutes = it }
    if (pickingDayNotice) ScheduleTimePicker(LocalTime.ofSecondOfDay((dayNotice ?: 540) * 60L),
        onDismiss = { pickingDayNotice = false }) {
        dayNoticeMinute = it.hour * 60 + it.minute
        pickingDayNotice = false
    }
    if (pickingDate) ScheduleDatePicker(date, onDismiss = { pickingDate = false }) {
        day = it.toEpochDay()
        pickingDate = false
    }
    if (pickingTime) ScheduleTimePicker(time, onDismiss = { pickingTime = false }) {
        minute = it.hour * 60 + it.minute
        pickingTime = false
    }
    if (deleteDialog && appointment != null) {
        PillAlertDialog(
            onDismissRequest = { deleteDialog = false },
            title = { Text(stringResource(R.string.appointment_delete_title)) },
            text = { Text(stringResource(R.string.appointment_delete_body)) },
            confirmButton = {
                DialogAction(destructive = true, onClick = {
                    deleteDialog = false
                    ui.update(R.string.appointment_deleted) {
                        ui.repo.deleteAppointment(appointment.id)
                        ui.refreshReminders()
                        close()
                    }
                }) {
                    Text(stringResource(R.string.delete_medication_action),
                        color = if (LocalForest.current.paper) MaterialTheme.colorScheme.onError
                        else MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                DialogAction(primary = false, onClick = { deleteDialog = false }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
    if (notificationsWarning) {
        PillAlertDialog(
            onDismissRequest = { notificationsWarning = false; close() },
            title = { Text(stringResource(R.string.reminder_permission_title)) },
            text = { Text(stringResource(R.string.reminder_permission_body_visit)) },
            confirmButton = {
                DialogAction(onClick = {
                    notificationsWarning = false
                    openNotificationSettings()
                    close()
                }) { Text(stringResource(R.string.open_notification_settings)) }
            },
            dismissButton = {
                DialogAction(primary = false, onClick = { notificationsWarning = false; close() }) {
                    Text(stringResource(R.string.close))
                }
            },
        )
    }
}

@Composable
private fun leadLabel(minutes: Int): String = when {
    minutes <= 0 -> stringResource(R.string.appointment_notice_off)
    minutes < 60 -> stringResource(R.string.appointment_lead_minutes, minutes)
    else -> pluralStringResource(R.plurals.appointment_lead_hours, minutes / 60, minutes / 60)
}
