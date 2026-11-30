package com.pilllog.app.ui

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Home
import androidx.compose.ui.res.painterResource
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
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
import com.pilllog.app.data.*
import com.pilllog.app.reminder.ReminderAccess
import com.pilllog.app.reminder.ReminderIntakeRequest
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

    fun refreshReminders() {
        app.background.launch {
            try {
                app.reminders.refresh()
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
        repo.undo(ids)
        refreshReminders()
        onSuccess()
    }
}

@Composable
fun PillApp(
    app: PillLogApplication,
    reminderRequest: ReminderIntakeRequest? = null,
    stockRequest: String? = null,
    onStockRequestHandled: () -> Unit = {},
    onReminderRequestHandled: (ReminderIntakeRequest) -> Unit = {},
) {
    val activity = LocalActivity.current
    val context = LocalContext.current
    val repo = app.repository
    val prefs by repo.preferences.collectAsStateWithLifecycle(Preferences())
    val meds by repo.medications.collectAsStateWithLifecycle(emptyList())
    val schedules by repo.schedules.collectAsStateWithLifecycle(emptyList())
    val historyPrefs by app.historyPreferences.collectAsStateWithLifecycle(null)
    val schedulesById = remember(schedules) { schedules.associateBy { it.medicationId } }
    val scope = rememberCoroutineScope()
    var routes by rememberSaveable(
        stateSaver = listSaver<List<String>, String>(save = { it }, restore = { it.toList() }),
    ) { mutableStateOf(listOf("today")) }
    val route = routes.last()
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
    var historyMed by rememberSaveable { mutableStateOf<String?>(null) }
    var reminderEvent by remember { mutableStateOf<Event?>(null) }
    LaunchedEffect(reminderRequest) {
        val request = reminderRequest ?: return@LaunchedEffect
        val event = try {
            app.reminders.pendingIntake(request.eventId)
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            ui.message(R.string.error_generic)
            onReminderRequestHandled(request)
            return@LaunchedEffect
        }
        onReminderRequestHandled(request)
        if (event == null) {
            ui.message(R.string.reminder_intake_unavailable)
        } else {
            day = event.day
            routes = listOf("today")
            reminderEvent = event
        }
    }
    LaunchedEffect(stockRequest) {
        val request = stockRequest ?: return@LaunchedEffect
        if (repo.dao.medication(request) != null) {
            val destination = "stock/$request"
            if (routes.last() != destination) routes = routes + destination
        }
        onStockRequestHandled()
    }
    val selectedDay = day?.let(LocalDate::ofEpochDay) ?: today
    val section = route.substringBefore('/')
    val id = route.substringAfter('/', "")
    val medication = meds.firstOrNull { it.id == id.substringBefore('/') }
    val schedule = schedulesById[medication?.id]
    val root = section in setOf("today", "history", "medications")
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
            AlertDialog(onDismissRequest = { confirmDiscard = false },
                title = { Text(stringResource(R.string.unsaved_draft_title)) },
                text = { Text(stringResource(R.string.unsaved_draft_body)) },
                confirmButton = { TextButton(onClick = { confirmDiscard = false; back() }) {
                    Text(stringResource(R.string.discard_draft))
                } },
                dismissButton = { TextButton(onClick = { confirmDiscard = false }) {
                    Text(stringResource(R.string.continue_editing))
                } })
        }
        val title = when (section) {
            "today" -> R.string.today
            "history", "historyMed" -> R.string.history
            "historySettings" -> R.string.history_configure
            "medications" -> R.string.medications
            "med" -> R.string.medication_info
            "edit" -> if (id.isEmpty()) R.string.new_medication else R.string.edit_medication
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
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom),
            topBar = {
                PillTopBar(stringResource(title), onBack = if (root) null else navigateBack,
                    onSettings = if (root) { { go("settings") } } else null,
                    subtitle = if (section == "today") compactDateLabel(selectedDay, today) else null,
                    onToday = when {
                        section == "today" && selectedDay != today -> { { day = null } }
                        section == "history" && historyJournal && historyDay != null -> { { historyDay = null } }
                        else -> null
                    },
                )
            },
            bottomBar = {
                Column {
                    SnackbarHost(snackbar)
                if (root) NavigationBar(
                    containerColor = MaterialTheme.colorScheme.surface,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    tonalElevation = 0.dp,
                ) {
                    listOf(
                        Triple("today", R.string.today, Icons.Default.Home),
                        Triple("history", R.string.history, Icons.Default.DateRange),
                        Triple("medications", R.string.medications, null),
                    ).forEach { (target, label, icon) ->
                        NavigationBarItem(
                            selected = section == target,
                            onClick = {
                                if (target == "history" && section != target) {
                                    historyMed = null
                                    historyDay = null
                                    historyJournal = false
                                }
                                if (target == "today" && section == target) day = null
                                routes = listOf(target)
                            },
                            icon = {
                                if (icon != null) Icon(icon, null, Modifier.size(22.dp))
                                else Icon(painterResource(R.drawable.ic_capsule), null, Modifier.size(22.dp))
                            },
                            label = { Text(stringResource(label)) },
                            colors = NavigationBarItemDefaults.colors(indicatorColor = MaterialTheme.colorScheme.primaryContainer),
                        )
                    }
                }
                }
            },
        ) { padding ->
            Box(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding)) {
                Box(Modifier.widthIn(max = 660.dp).fillMaxSize().align(androidx.compose.ui.Alignment.TopCenter)) {
                    key(route) {
                        when (section) {
                            "today" -> TodayScreen(
                                ui, selectedDay, today, clock, meds,
                                onDay = { day = it.toEpochDay().takeUnless { d -> d == today.toEpochDay() } },
                                onAdd = { go("edit") }, reminderEvent = reminderEvent,
                                onReminderEventConsumed = { reminderEvent = null },
                            )
                            "history" -> HistoryScreen(
                                ui, historyDay?.let(LocalDate::ofEpochDay) ?: today, today, clock, meds, schedulesById, historyPrefs, historyMed,
                                historyJournal, onJournal = { historyJournal = it },
                                onFilter = { historyMed = it },
                                onSettings = { go("historySettings") },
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
                            "medications" -> MedicationsScreen(meds, schedules, today, clock, ui,
                                onAdd = { go("edit") }, onOrder = { go("order") }, onOpen = { go("med/$it") })
                            "med" -> medication?.let { med ->
                                MedicationScreen(med, schedule, clock, ui,
                                    onEdit = { go("edit/$id") },
                                    onStock = { go("stock/$id") },
                                    onAlerts = { go("medAlerts/$id") },
                                    onHistory = {
                                        historyJournal = true
                                        historyMed = id
                                        historyDay = null
                                        routes = listOf("history")
                                    })
                            }
                            "edit" -> if (id.isEmpty() || (medication != null && schedule != null)) {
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
