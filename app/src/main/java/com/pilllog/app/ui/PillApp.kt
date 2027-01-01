package com.pilllog.app.ui

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pilllog.app.PillLogApplication
import com.pilllog.app.R
import com.pilllog.app.TodayRequest
import com.pilllog.app.data.*
import com.pilllog.app.reminder.ReminderAccess
import com.pilllog.app.reminder.ReminderGroupRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDate

class UiActions(
    val app: PillLogApplication,
    val scope: CoroutineScope,
    private val context: Context,
    private val snackbar: SnackbarHostState,
    private val snackbarScope: CoroutineScope,
    internal val calendarCache: LinkedHashMap<Pair<LocalDate, LocalDate>, Map<Long, List<DayEntry>>>,
    private val reviewIntake: (List<Event>, Boolean, () -> Unit) -> Unit,
) {
    val repo get() = app.repository

    fun message(id: Int) {
        snackbarScope.launch { snackbar.showSnackbar(context.getString(id)) }
    }

    fun update(message: Int? = null, action: suspend () -> Unit) = scope.launch {
        try {
            action()
            if (message != null) message(message)
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            message(R.string.error_generic)
        }
    }

    fun refreshReminders(restored: List<String> = emptyList()) {
        app.background.launch {
            try {
                app.reminders.refresh(restored)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                // Database changes are already committed. Retry reconciliation on the next resume.
            }
        }
    }

    fun requestIntake(
        events: List<Event>, allowEarlyToday: Boolean = false, onApproved: (List<Event>, Boolean) -> Unit,
    ) {
        val at = System.currentTimeMillis()
        val available = events.filter { it.canConfirmAt(at, allowEarlyToday) }
        if (available.isEmpty()) return
        val early = available.any { it.timestamp() > at }
        reviewIntake(available, early) { onApproved(available, early) }
    }

    fun mark(
        events: List<Event>, kind: MarkKind, allowEarlyToday: Boolean = false, onUndo: (List<String>) -> Unit = {},
        onSuccess: suspend (List<String>) -> Unit = {},
    ) = update {
        val ids = repo.markEvents(events, kind, allowEarlyToday = allowEarlyToday)
        if (ids.isEmpty()) return@update
        refreshReminders()
        snackbarScope.launch {
            val status = when {
                kind == MarkKind.SKIPPED -> R.string.status_skipped
                ids.size > 1 -> R.string.group_saved
                else -> R.string.status_saved
            }
            val result = snackbar.showSnackbar(
                message = context.getString(status),
                actionLabel = context.getString(R.string.undo),
                withDismissAction = true,
                duration = SnackbarDuration.Long,
            )
            if (result == SnackbarResult.ActionPerformed) undo(ids) { onUndo(ids) }
        }
        onSuccess(ids)
    }

    fun undo(ids: List<String>, onSuccess: () -> Unit = {}) = update(R.string.status_reopened) {
        refreshReminders(repo.undo(ids))
        onSuccess()
    }

    fun recordAdHoc(medicationId: String, quantity: Long, at: Long, onFinished: (Boolean) -> Unit = {}) =
        scope.launch {
            try {
                val id = repo.recordAdHocIntake(medicationId, quantity, at)
                if (id == null) {
                    message(R.string.error_generic)
                    onFinished(false)
                    return@launch
                }
                snackbarScope.launch {
                    val result = snackbar.showSnackbar(
                        message = context.getString(R.string.adhoc_saved),
                        actionLabel = context.getString(R.string.undo),
                        withDismissAction = true,
                        duration = SnackbarDuration.Long,
                    )
                    if (result == SnackbarResult.ActionPerformed) undo(listOf(id))
                }
                onFinished(true)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                message(R.string.error_generic)
                onFinished(false)
            }
        }
}

@Composable
fun PillApp(
    app: PillLogApplication,
    reminderRequest: ReminderGroupRequest? = null,
    stockRequest: String? = null,
    medicationRequest: String? = null,
    cabinetRequest: Boolean = false,
    doctorsRequest: Boolean = false,
    onStockRequestHandled: () -> Unit = {},
    todayRequest: TodayRequest? = null,
    onTodayRequestHandled: (TodayRequest) -> Unit = {},
    onReminderRequestHandled: (ReminderGroupRequest) -> Unit = {},
    onMedicationRequestHandled: () -> Unit = {},
    onCabinetRequestHandled: () -> Unit = {},
    onDoctorsRequestHandled: () -> Unit = {},
) {
    val activity = LocalActivity.current
    val context = LocalContext.current
    val repo = app.repository
    val prefs by repo.preferences.collectAsStateWithLifecycle(Preferences())
    val medications by repo.medications.collectAsStateWithLifecycle(initialValue = null)
    val meds = medications.orEmpty()
    val schedules by repo.schedules.collectAsStateWithLifecycle(initialValue = null)
    val cabinet by repo.cabinet.collectAsStateWithLifecycle(emptyList())
    val doctors by repo.doctors.collectAsStateWithLifecycle(emptyList())
    // SQLite NOCASE does not fold Cyrillic, so every doctor list is ordered here.
    val orderedDoctors = remember(doctors) { doctors.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name }) }
    val appointments by repo.appointments.collectAsStateWithLifecycle(emptyList())
    val lastMarks by remember { repo.dao.observeLastMarks() }.collectAsStateWithLifecycle(emptyList())
    val historyPrefs by app.historyPreferences.collectAsStateWithLifecycle(null)
    val schedulesById = remember(schedules) { schedules.orEmpty().associateBy { it.medicationId } }
    val scope = rememberCoroutineScope()
    var routes by rememberSaveable(
        stateSaver = listSaver<List<String>, String>(save = { it }, restore = { it.toList() }),
    ) { mutableStateOf(listOf("today")) }
    val route = routes.last()
    val routeStates = rememberSaveableStateHolder()
    val trackedRoutes = remember { mutableSetOf<String>() }
    LaunchedEffect(routes) {
        val active = routes.toSet()
        trackedRoutes.addAll(active)
        val stale = trackedRoutes - active
        stale.forEach(routeStates::removeState)
        trackedRoutes.removeAll(stale)
    }
    val calendarCache = remember(repo) { linkedMapOf<Pair<LocalDate, LocalDate>, Map<Long, List<DayEntry>>>() }
    val snackbar = remember(route) { SnackbarHostState() }
    val snackbarScope = key(route) { rememberCoroutineScope() }
    val protectIntake by rememberUpdatedState(prefs.confirmIntake)
    var confirmation by remember { mutableStateOf<IntakeConfirmation?>(null) }
    val ui = remember(app, context, scope, snackbar) {
        UiActions(app, scope, context, snackbar, snackbarScope, calendarCache) { events, early, commit ->
            if (!early && !protectIntake) commit()
            else if (confirmation == null) confirmation = IntakeConfirmation(events, commit)
        }
    }
    val dark = when (prefs.theme) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    SideEffect {
        activity?.window?.let { window ->
            WindowCompat.getInsetsController(window, window.decorView).apply {
                isAppearanceLightStatusBars = !dark
                isAppearanceLightNavigationBars = !dark
            }
        }
    }

    var clock by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var access by remember { mutableStateOf(app.reminders.access()) }
    LifecycleResumeEffect(app) {
        clock = System.currentTimeMillis()
        access = app.reminders.access()
        ui.refreshReminders()
        app.background.launch {
            try {
                app.lowStockAlerts.refresh()
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                // Stock changes trigger another reconciliation.
            }
        }
        onPauseOrDispose {}
    }
    LaunchedEffect(Unit) {
        while (true) {
            delay(60_000L - System.currentTimeMillis().mod(60_000L))
            clock = System.currentTimeMillis()
        }
    }
    val today = localDateTime(clock).toLocalDate()
    var day by rememberSaveable { mutableStateOf<Long?>(null) }
    var historyDay by rememberSaveable { mutableStateOf<Long?>(null) }
    var historyJournal by rememberSaveable { mutableStateOf(false) }
    var doctorsTab by rememberSaveable { mutableIntStateOf(0) }
    var historyMed by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(todayRequest) {
        if (todayRequest == null) return@LaunchedEffect
        confirmation = null
        clock = System.currentTimeMillis()
        day = null
        routes = listOf("today")
    }
    LaunchedEffect(reminderRequest) {
        val request = reminderRequest ?: return@LaunchedEffect
        confirmation = null
        day = request.group.day
        routes = listOf("today")
    }
    LaunchedEffect(stockRequest) {
        val request = stockRequest ?: return@LaunchedEffect
        if (repo.dao.medication(request) != null) {
            val destination = "stock/$request"
            if (routes.last() != destination) routes = routes + destination
        }
        onStockRequestHandled()
    }
    LaunchedEffect(medicationRequest) {
        val request = medicationRequest ?: return@LaunchedEffect
        if (repo.dao.medication(request) != null) {
            historyMed = null
            historyDay = null
            historyJournal = false
            routes = listOf("medications", "med/$request")
        }
        onMedicationRequestHandled()
    }
    LaunchedEffect(cabinetRequest) {
        if (!cabinetRequest) return@LaunchedEffect
        routes = listOf("cabinet")
        onCabinetRequestHandled()
    }
    LaunchedEffect(doctorsRequest) {
        if (!doctorsRequest) return@LaunchedEffect
        doctorsTab = 0
        routes = listOf("doctors")
        onDoctorsRequestHandled()
    }
    val selectedDay = day?.let(LocalDate::ofEpochDay) ?: today
    val section = route.substringBefore('/')
    val id = route.substringAfter('/', "")
    val medication = meds.firstOrNull { it.id == id.substringBefore('/') }
    val schedule = schedulesById[medication?.id]
    val cabinetItem = cabinet.firstOrNull { it.id == id.substringBefore('/') }
    val doctor = doctors.firstOrNull { it.id == id }
    val appointment = appointments.firstOrNull { it.id == id }
    val root = section in setOf("today", "history", "medications", "cabinet", "doctors")
    val back = { if (routes.size > 1) routes = routes.dropLast(1) }
    val go: (String) -> Unit = { dest -> if (dest != route) routes = routes + dest }
    var draftDirty by remember(route) { mutableStateOf(false) }
    var editorSaving by remember(route) { mutableStateOf(false) }
    var confirmDiscard by rememberSaveable(route) { mutableStateOf(false) }
    val navigateBack: () -> Unit = {
        when {
            section != "edit" -> back()
            editorSaving -> Unit
            draftDirty -> confirmDiscard = true
            else -> back()
        }
    }
    BackHandler(enabled = !root, onBack = navigateBack)

    PillTheme(dark) {
        confirmation?.let { review ->
            IntakeConfirmationSheet(
                review.events,
                onDismiss = { confirmation = null },
                onConfirm = {
                    if (confirmation === review) {
                        confirmation = null
                        review.commit()
                    }
                },
            )
        }
        if (confirmDiscard && section == "edit") {
            PillAlertDialog(onDismissRequest = { confirmDiscard = false },
                title = { Text(stringResource(R.string.unsaved_draft_title)) },
                text = { Text(stringResource(R.string.unsaved_draft_body)) },
                confirmButton = { DialogAction(onClick = { confirmDiscard = false; back() }) {
                    Text(stringResource(R.string.discard_draft))
                } },
                dismissButton = { DialogAction(primary = false, onClick = { confirmDiscard = false }) {
                    Text(stringResource(R.string.continue_editing))
                } })
        }
        val header = ForestActions(
            settings = { go("settings") },
            toggleTheme = {
                val next = if (dark) ThemeMode.LIGHT else ThemeMode.DARK
                ui.update { ui.repo.updatePreferences { it.copy(theme = next) } }
            },
        )
        val snow = if (section == "today") rememberSnowfall() else null
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom),
            topBar = {
                if (!root) {
                    val title = when (section) {
                        "historyMed" -> R.string.history
                        "historySettings" -> R.string.history_configure
                        "cabinetEdit" -> if (id.isEmpty()) R.string.cabinet_add else R.string.cabinet_edit
                        "med" -> R.string.medication_info
                        "edit" -> if (id.isEmpty()) R.string.new_medication else R.string.edit_medication
                        "doctorEdit" -> if (id.isEmpty()) R.string.doctor_new else R.string.appointment_doctor
                        "appointmentEdit" -> if (id.isEmpty()) R.string.appointment_new else R.string.appointment_title
                        "stock" -> R.string.stock
                        "order" -> R.string.medication_order
                        "medAlerts", "alerts" -> R.string.reminders
                        "settings" -> R.string.settings
                        "about" -> R.string.about_app
                        "backup" -> R.string.backup
                        "autoBackup" -> R.string.backup_automatic
                        "historyExport" -> R.string.history_export
                        "reminderDiagnostics" -> R.string.reminder_diagnostics
                        else -> R.string.app_name
                    }
                    PillTopBar(stringResource(title), onBack = navigateBack)
                }
            },
            bottomBar = {
                Column {
                    SnackbarHost(snackbar)
                    if (root) ForestNavigation(section, snow) { target ->
                        if (target == "history" && section != target) {
                            historyMed = null
                            historyDay = null
                            historyJournal = false
                        }
                        if (target == "today" && section == target) day = null
                        routes = listOf(target)
                    }
                }
            },
        ) { padding ->
            Box(Modifier.fillMaxSize().snowfall(snow).padding(padding).consumeWindowInsets(padding)) {
                Box(Modifier.widthIn(max = 660.dp).fillMaxSize().align(androidx.compose.ui.Alignment.TopCenter)) {
                    key(route) {
                        routeStates.SaveableStateProvider(route) {
                            when (section) {
                                "today" -> TodayScreen(
                                    ui, selectedDay, today, clock, meds,
                                    onDay = { day = it.toEpochDay().takeUnless { d -> d == today.toEpochDay() } },
                                    onAdd = { go("edit") }, reminderRequest = reminderRequest,
                                    todayRequest = todayRequest.takeIf { medications != null },
                                    onTodayRequestHandled = onTodayRequestHandled,
                                    onReminderRequestHandled = onReminderRequestHandled,
                                    header = header, snow = snow,
                                )
                                "history" -> HistoryScreen(
                                    ui, historyDay?.let(LocalDate::ofEpochDay) ?: today, today, clock, meds, schedulesById, historyPrefs, historyMed,
                                    historyJournal, onJournal = { historyJournal = it },
                                    onFilter = { historyMed = it },
                                    onSettings = { go("historySettings") }, header = header,
                                    onToday = if (historyJournal && historyDay != null) { { historyDay = null } } else null,
                                    onOpen = { med, date -> go("historyMed/${med.id}/${date.toEpochDay()}") },
                                    onDay = { historyDay = it.toEpochDay().takeUnless { d -> d == today.toEpochDay() } },
                                )
                                "historySettings" -> historyPrefs?.let {
                                    HistorySettingsScreen(ui, meds, schedulesById, it, today, back)
                                }
                                "historyMed" -> medication?.let { med ->
                                    val date = id.substringAfter('/', "").toLongOrNull()?.let(LocalDate::ofEpochDay) ?: today
                                    MedicationHistoryScreen(ui, med, schedule, historyPrefs ?: HistoryPreferences(), date, today, clock)
                                }
                                "medications" -> MedicationsScreen(meds, schedules.orEmpty(), today, clock, ui, header,
                                    onAdd = { go("edit") }, onOrder = { go("order") }, onOpen = { go("med/$it") })
                                "cabinet" -> CabinetScreen(cabinet, meds.filter { it.archived },
                                    lastMarks.associate { it.medicationId to it.lastAt }, today, header,
                                    onAdd = { go("cabinetEdit") },
                                    onOpen = { go("cabinetEdit/$it") },
                                    onOpenMedication = { go("med/$it") },
                                    onRestore = { ui.update { ui.repo.setArchived(it, false) } })
                                "cabinetEdit" -> if (id.isEmpty() || cabinetItem != null) {
                                    CabinetEditorScreen(cabinetItem, today, ui, close = back,
                                        onPromoted = { routes = listOf("medications") })
                                }
                                "doctors" -> DoctorsScreen(orderedDoctors, appointments, clock, header,
                                    tab = doctorsTab, onTab = { doctorsTab = it },
                                    onAddDoctor = { go("doctorEdit") },
                                    onOpenDoctor = { go("doctorEdit/$it") },
                                    onAddAppointment = { go("appointmentEdit") },
                                    onOpenAppointment = { go("appointmentEdit/$it") })
                                "doctorEdit" -> if (id.isEmpty() || doctor != null) {
                                    DoctorEditorScreen(doctor, ui, close = back)
                                }
                                "appointmentEdit" -> if (id.isEmpty() || appointment != null) {
                                    AppointmentEditorScreen(appointment, orderedDoctors, clock, ui, close = back,
                                        onAddDoctor = { go("doctorEdit") })
                                }
                                "med" -> medication?.let { med ->
                                    MedicationScreen(med, schedule, clock, ui,
                                        onEdit = { go("edit/$id") },
                                        onStock = { go("stock/$id") },
                                        onAlerts = { go("medAlerts/$id") },
                                        onDeleted = { if (routes.lastOrNull() == "med/$id") back() },
                                        onHistory = {
                                            historyJournal = true
                                            historyMed = id
                                            historyDay = null
                                            routes = listOf("history")
                                        })
                                }
                                "edit" -> if (id.isEmpty() || (medication != null && schedules != null)) {
                                    MedicationEditor(medication, schedule, today, ui, onClose = back) { dirty, saving ->
                                        draftDirty = dirty
                                        editorSaving = saving
                                    }
                                }
                                "order" -> MedicationOrderScreen(meds, ui, close = back)
                                "stock" -> medication?.let { StockScreen(it, ui) }
                                "medAlerts" -> medication?.let { MedicationRemindersScreen(it, ui) }
                                "settings" -> SettingsScreen(prefs, meds.isEmpty(), ui,
                                    onAlerts = { go("alerts") }, onBackup = { go("backup") },
                                    onExport = { go("historyExport") }, onAbout = { go("about") })
                                "about" -> AboutScreen(ui)
                                "alerts" -> ReminderSettingsScreen(prefs, access, ui, onDiagnostics = { go("reminderDiagnostics") }) { access = app.reminders.access() }
                                "reminderDiagnostics" -> ReminderDiagnostics(prefs, ui)
                                "autoBackup" -> LocalBackupScreen(ui)
                                "historyExport" -> HistoryExportScreen(ui, meds, today)
                                "backup" -> BackupScreen(ui, onAutomatic = { go("autoBackup") }) {
                                    historyMed = null
                                    historyDay = null
                                    day = null
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun calendarRows(ui: UiActions, first: LocalDate, last: LocalDate): Map<Long, List<DayEntry>> =
    key(first, last) {
        val range = first to last
        val source = remember(ui.repo) { ui.repo.days(first, last) }
        val initial = remember { ui.calendarCache[range].orEmpty() }
        val rows by source.collectAsStateWithLifecycle(initial)
        SideEffect {
            if (rows.isNotEmpty()) {
                ui.calendarCache.remove(range)
                ui.calendarCache[range] = rows
                if (ui.calendarCache.size > 8) ui.calendarCache.remove(ui.calendarCache.keys.first())
            }
        }
        rows
    }
