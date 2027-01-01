package com.pilllog.app.ui

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.app.Activity
import android.widget.FrameLayout
import android.view.View
import android.media.RingtoneManager
import androidx.core.content.IntentCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.room.withTransaction
import com.pilllog.app.DisplayStyle
import com.pilllog.app.R
import com.pilllog.app.Readability
import com.pilllog.app.data.*
import com.pilllog.app.reminder.ReminderAccess
import com.pilllog.app.widget.MIN_OPACITY
import com.pilllog.app.widget.IntakeWidget
import com.pilllog.app.widget.WidgetSettings
import com.pilllog.app.widget.WidgetStyle
import com.pilllog.app.widget.WidgetTextSize
import com.pilllog.app.widget.setWidgetOpacity
import com.pilllog.app.widget.setWidgetStyle
import com.pilllog.app.widget.setWidgetTextSize
import com.pilllog.app.widget.widgetSettings
import java.time.DayOfWeek
import java.time.LocalDate
import java.util.UUID
import kotlin.math.roundToInt

private fun styleLabel(style: DisplayStyle) = when (style) {
    DisplayStyle.FOREST -> R.string.display_forest
    DisplayStyle.PAPER -> R.string.display_paper
}

private fun readabilityLabel(mode: Readability) = when (mode) {
    Readability.NORMAL -> R.string.readability_normal
    Readability.HIGH -> R.string.readability_high
    Readability.SOFT -> R.string.readability_soft
}

private fun weekStartLabel(day: DayOfWeek) =
    if (day == DayOfWeek.SUNDAY) R.string.sunday else R.string.monday

private fun themeLabel(mode: ThemeMode) = when (mode) {
    ThemeMode.SYSTEM -> R.string.theme_system
    ThemeMode.LIGHT -> R.string.theme_light
    ThemeMode.DARK -> R.string.theme_dark
}

@Composable
fun SettingsScreen(
    prefs: Preferences, empty: Boolean, ui: UiActions,
    onAlerts: () -> Unit, onBackup: () -> Unit, onExport: () -> Unit, onAbout: () -> Unit,
) {
    val context = LocalContext.current
    val activity = LocalActivity.current as? FragmentActivity
    val lockEnabled by ui.app.appLock.enabled.collectAsStateWithLifecycle(null)
    var chooseStyle by remember { mutableStateOf(false) }
    var theme by remember { mutableStateOf(false) }
    var readability by remember { mutableStateOf(false) }
    var chooseWeekStart by remember { mutableStateOf(false) }
    val firstDay by ui.app.weekStart.firstDay.collectAsStateWithLifecycle(DayOfWeek.MONDAY)
    val forest = LocalForest.current
    val mode = forest.mode
    val options = forest.options
    val snowEnabled = forest.winter
    var demo by remember { mutableStateOf(false) }
    var lockUnavailable by remember { mutableStateOf(false) }
    val lockTitle = stringResource(R.string.app_lock_auth_title)
    val lockSubtitle = stringResource(R.string.app_lock_auth_subtitle)
    val language = stringResource(if (locale().language == "ru") R.string.language_russian else R.string.language_english)
    SettingsColumn {
        SectionLabel(stringResource(R.string.appearance), Modifier.padding(start = 4.dp))
        GroupCard(shadowElevation = forest.elevation) {
            if (!forest.paper && !largeText()) Box(Modifier.fillMaxWidth().height(116.dp)) {
                ForestBackdrop(Modifier.matchParentSize(), tall = false)
                Text(stringResource(R.string.display_forest), Modifier.padding(16.dp),
                    style = MaterialTheme.typography.titleLarge, color = forest.colors.onBackground)
            }
            SettingRow(stringResource(R.string.display_style), stringResource(styleLabel(options.style))) { chooseStyle = true }
            RowDivider()
            SettingRow(stringResource(R.string.theme), stringResource(themeLabel(prefs.theme))) { theme = true }
            RowDivider()
            SettingRow(stringResource(R.string.week_start), stringResource(weekStartLabel(firstDay))) { chooseWeekStart = true }
            RowDivider()
            SettingRow(stringResource(R.string.readability), stringResource(readabilityLabel(mode))) { readability = true }
            RowDivider()
            ToggleRow(stringResource(R.string.display_bold), options.bold) {
                ui.update { ui.app.readability.setBold(it) }
            }
            ToggleRow(stringResource(R.string.display_borders), options.borders) {
                ui.update { ui.app.readability.setBorders(it) }
            }
            ToggleRow(stringResource(R.string.display_motion), options.motion,
                if (mode != Readability.NORMAL || options.bold || options.borders) stringResource(R.string.motion_hint) else null) {
                ui.update { ui.app.readability.setMotion(it) }
            }
            ToggleRow(stringResource(R.string.seasonal_snow), snowEnabled,
                if (snowEnabled && animationsEnabled()) stringResource(R.string.snow_hint)
                else stringResource(if (snowEnabled) R.string.snow_on else R.string.snow_off)) {
                ui.update { ui.app.seasonalSnow.save(it) }
            }
            RowDivider()
            if (Build.VERSION.SDK_INT >= 33) {
                SettingRow(stringResource(R.string.app_language), language) {
                    ui.update {
                        context.startActivity(Intent(Settings.ACTION_APP_LOCALE_SETTINGS,
                            Uri.fromParts("package", context.packageName, null)))
                    }
                }
            } else {
                Column(Modifier.fillMaxWidth().padding(horizontal = 15.dp, vertical = 9.dp)) {
                    Text(stringResource(R.string.app_language), style = MaterialTheme.typography.bodyLarge)
                    Text(language, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        GroupCard {
            SettingRow(stringResource(R.string.reminders), onClick = onAlerts)
            RowDivider()
            SettingRow(stringResource(R.string.backup), onClick = onBackup)
            RowDivider()
            SettingRow(stringResource(R.string.history_export), onClick = onExport)
        }
        if (empty) GroupCard { SettingRow(stringResource(R.string.demo)) { demo = true } }
        WidgetSettingsSection(ui)
        SectionLabel(stringResource(R.string.privacy), Modifier.padding(start = 4.dp))
        GroupCard {
            SettingRow(stringResource(R.string.app_lock),
                stringResource(when (lockEnabled) {
                    true -> R.string.app_lock_enabled
                    false -> R.string.app_lock_disabled
                    null -> R.string.not_set
                }), enabled = lockEnabled != null) {
                if (lockEnabled == true) {
                    val enable = false
                    if (activity != null) ui.app.appLock.authenticate(activity, lockTitle, lockSubtitle) { success ->
                        if (success) ui.update { ui.app.appLock.setEnabled(enable) }
                    }
                } else {
                    if (!ui.app.appLock.canAuthenticate(context)) lockUnavailable = true
                    else if (activity != null) ui.app.appLock.authenticate(activity, lockTitle, lockSubtitle) { success ->
                        if (success) ui.update { ui.app.appLock.setEnabled(true) }
                    }
                }
            }
        }
        HelperText(R.string.app_lock_help)
        GroupCard { SettingRow(stringResource(R.string.about_app), onClick = onAbout) }
    }
    if (lockUnavailable) PillAlertDialog(
        onDismissRequest = { lockUnavailable = false },
        title = { Text(stringResource(R.string.app_lock)) },
        text = { Text(stringResource(R.string.app_lock_unavailable)) },
        confirmButton = { DialogAction(onClick = { lockUnavailable = false }) { Text(stringResource(R.string.close)) } },
    )
    if (chooseStyle) ChoiceDialog(
        stringResource(R.string.display_style), DisplayStyle.entries, options.style, { stringResource(styleLabel(it)) },
        onDismiss = { chooseStyle = false }, onSelect = { ui.update { ui.app.readability.setStyle(it) } },
    )
    if (chooseWeekStart) ChoiceDialog(
        stringResource(R.string.week_start), listOf(DayOfWeek.MONDAY, DayOfWeek.SUNDAY), firstDay,
        { stringResource(weekStartLabel(it)) },
        onDismiss = { chooseWeekStart = false }, onSelect = { ui.update { ui.app.weekStart.save(it) } },
    )
    if (readability) ChoiceDialog(
        stringResource(R.string.readability), Readability.entries, mode, { stringResource(readabilityLabel(it)) },
        onDismiss = { readability = false }, onSelect = { ui.update { ui.app.readability.save(it) } },
    )
    if (theme) ChoiceDialog(
        stringResource(R.string.theme), ThemeMode.entries, prefs.theme, { stringResource(themeLabel(it)) },
        onDismiss = { theme = false }, onSelect = { mode -> ui.update { ui.repo.updatePreferences { it.copy(theme = mode) } } },
    )
    if (demo) PillAlertDialog(
        onDismissRequest = { demo = false },
        title = { Text(stringResource(R.string.demo_title)) },
        text = { Text(stringResource(R.string.demo_body)) },
        confirmButton = {
            DialogAction(onClick = {
                demo = false
                val names = listOf(R.string.demo_lumen, R.string.demo_orbit, R.string.demo_sable).map(context::getString)
                val instructions = context.getString(R.string.demo_instructions)
                ui.update(R.string.demo_saved) { seedDemo(ui.repo, names, instructions) }
            }) { Text(stringResource(R.string.demo)) }
        },
        dismissButton = { DialogAction(primary = false, onClick = { demo = false }) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun WidgetSettingsSection(ui: UiActions) {
    val settings by remember(ui.app) { ui.app.widgetSettings }.collectAsStateWithLifecycle(null)
    val current = settings ?: return
    var showStyles by remember { mutableStateOf(false) }
    var showTextSizes by remember { mutableStateOf(false) }
    var opacity by remember(current.opacityPercent) { mutableIntStateOf(current.opacityPercent) }
    val label = stringResource(R.string.widget_opacity, opacity)
    fun styleLabel(style: WidgetStyle) = when (style) {
        WidgetStyle.AUTO -> R.string.widget_auto
        WidgetStyle.LIGHT -> R.string.theme_light
        WidgetStyle.DARK -> R.string.theme_dark
    }
    fun textSizeLabel(size: WidgetTextSize) = when (size) {
        WidgetTextSize.EXTRA_SMALL -> R.string.widget_text_extra_small
        WidgetTextSize.SMALL -> R.string.widget_text_small
        WidgetTextSize.NORMAL -> R.string.widget_text_normal
        WidgetTextSize.LARGE -> R.string.widget_text_large
    }
    SectionLabel(stringResource(R.string.widget_settings), Modifier.padding(start = 4.dp))
    WidgetPreview(current.copy(opacityPercent = opacity, lastTaken = null))
    GroupCard {
        SettingRow(stringResource(R.string.widget_theme), stringResource(styleLabel(current.style))) { showStyles = true }
        RowDivider()
        SettingRow(stringResource(R.string.widget_text_size), stringResource(textSizeLabel(current.textSize))) { showTextSizes = true }
        RowDivider()
        Column(Modifier.fillMaxWidth().padding(horizontal = 15.dp, vertical = 9.dp)) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            Slider(
                value = opacity.toFloat(), onValueChange = { opacity = it.roundToInt() },
                valueRange = MIN_OPACITY.toFloat()..100f,
                onValueChangeFinished = {
                    val percent = opacity
                    ui.update { ui.app.setWidgetOpacity(percent) }
                },
                modifier = Modifier.semantics { contentDescription = label },
            )
        }
    }
    if (showStyles) ChoiceDialog(
        stringResource(R.string.widget_theme), WidgetStyle.entries, current.style, { stringResource(styleLabel(it)) },
        onDismiss = { showStyles = false }, onSelect = { style -> ui.update { ui.app.setWidgetStyle(style) } },
    )
    if (showTextSizes) ChoiceDialog(
        stringResource(R.string.widget_text_size), WidgetTextSize.entries, current.textSize,
        { stringResource(textSizeLabel(it)) },
        onDismiss = { showTextSizes = false }, onSelect = { size -> ui.update { ui.app.setWidgetTextSize(size) } },
    )
}

@Composable
private fun WidgetPreview(settings: WidgetSettings) {
    val configuration = LocalConfiguration.current
    val description = stringResource(R.string.widget_preview)
    BoxWithConstraints(Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
        val width = maxWidth.value.roundToInt()
        AndroidView(
            modifier = Modifier.fillMaxWidth().height(157.dp).semantics { contentDescription = description },
            factory = { context ->
                FrameLayout(context).apply {
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                }
            },
            update = { host ->
                val context = host.context.createConfigurationContext(configuration)
                val day = LocalDate.now().toEpochDay()
                val sample = Event("preview", context.getString(R.string.widget_preview_first),
                    Form.TABLET, 0, "", 1_000_000, day, 14 * 60 + 30)
                val next = sample.copy(name = context.getString(R.string.widget_preview_next), minute = 18 * 60 + 45)
                val views = IntakeWidget.views(context, listOf(sample, next), false, System.currentTimeMillis(),
                    settings, heightDp = 157, widthDp = width, preview = true)
                val child = host.getChildAt(0)
                if (child == null) host.addView(views.apply(context, host))
                else views.reapply(context, child)
                host.getChildAt(0).isClickable = false
                host.findViewById<View>(R.id.widget_action).isClickable = false
            },
        )
    }
}

@Composable
fun ReminderSettingsScreen(prefs: Preferences, access: ReminderAccess, ui: UiActions, onDiagnostics: () -> Unit, onAccessChanged: () -> Unit) {
    val context = LocalContext.current
    var choice by remember { mutableStateOf<String?>(null) }
    val runtimePermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        onAccessChanged()
        ui.refreshReminders()
    }
    fun update(transform: (Preferences) -> Preferences) {
        ui.update {
            ui.repo.updatePreferences(transform)
            ui.refreshReminders()
        }
    }
    fun open(intent: Intent) {
        ui.update { context.startActivity(intent) }
    }
    var soundTitle by remember { mutableStateOf("") }
    fun readSoundTitle() {
        soundTitle = ui.app.reminders.soundTitle(ui.app.reminders.globalChannel(prefs))
    }
    LaunchedEffect(prefs.sound, prefs.vibration, prefs.popupReminders, prefs.reminderSoundUri) { readSoundTitle() }
    LifecycleResumeEffect(prefs.sound, prefs.vibration, prefs.popupReminders, prefs.reminderSoundUri) {
        readSoundTitle()
        onPauseOrDispose {}
    }
    fun formatAppointmentSoundTitle(stored: String?): String = when {
        stored == null -> context.getString(R.string.appointment_sound_default)
        stored == SILENT_SOUND -> context.getString(R.string.appointment_sound_silent)
        else -> {
            val uri = Uri.parse(stored)
            if (RingtoneManager.isDefault(uri)) context.getString(R.string.appointment_sound_default)
            else runCatching { RingtoneManager.getRingtone(context, uri)?.getTitle(context) }.getOrNull()
                ?: context.getString(R.string.sound_unavailable)
        }
    }
    val appointmentSoundTitle = remember(context, prefs.appointmentSoundUri) { formatAppointmentSoundTitle(prefs.appointmentSoundUri) }
    var pickingAppointmentSound by rememberSaveable { mutableStateOf(false) }
    val ringtonePicker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val data = result.data
        if (result.resultCode == Activity.RESULT_OK && data?.hasExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI) == true) {
            val picked = IntentCompat.getParcelableExtra(data, RingtoneManager.EXTRA_RINGTONE_PICKED_URI, Uri::class.java)?.toString()
            if (pickingAppointmentSound) {
                val stored = when {
                    picked == null -> SILENT_SOUND
                    !validReminderSound(picked) -> null
                    picked == RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)?.toString() ||
                        RingtoneManager.isDefault(Uri.parse(picked)) -> null
                    else -> picked
                }
                if (picked == null || validReminderSound(picked)) update { it.copy(appointmentSoundUri = stored) }
            } else if (validReminderSound(picked)) {
                update { it.copy(sound = picked != null, reminderSoundUri = picked ?: it.reminderSoundUri) }
            }
        }
    }
    fun pickSound(appointment: Boolean) {
        ui.update {
            val current = if (appointment) when (val stored = prefs.appointmentSoundUri) {
                null -> RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                SILENT_SOUND -> null
                else -> Uri.parse(stored)
            } else ui.app.reminders.globalChannel(prefs).sound
            val title = if (appointment) R.string.appointment_sound_setting else R.string.reminder_sound
            pickingAppointmentSound = appointment
            ringtonePicker.launch(Intent(RingtoneManager.ACTION_RINGTONE_PICKER)
                .putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_NOTIFICATION)
                .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
                .putExtra(RingtoneManager.EXTRA_RINGTONE_DEFAULT_URI,
                    RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION))
                .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, true)
                .putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, context.getString(title))
                .putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, current))
        }
    }

    val packageUri = Uri.fromParts("package", context.packageName, null)
    val notificationSettings = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
        .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
    SettingsColumn {
        SectionLabel(stringResource(R.string.reminder_basics), Modifier.padding(start = 4.dp))
        GroupCard {
            ToggleRow(stringResource(R.string.enable_reminders), prefs.reminders) { value -> update { it.copy(reminders = value) } }
            RowDivider()
            ToggleRow(stringResource(R.string.ongoing_reminders), prefs.ongoingReminders,
                stringResource(R.string.ongoing_reminders_help)) { value -> update { it.copy(ongoingReminders = value) } }
            RowDivider()
            ToggleRow(stringResource(R.string.private_lock_screen), prefs.privateNotifications,
                stringResource(R.string.private_lock_help)) { value -> update { it.copy(privateNotifications = value) } }
            RowDivider()
            SettingRow(stringResource(R.string.reminder_display), stringResource(
                if (prefs.popupReminders) R.string.reminder_popup else R.string.reminder_standard
            )) { choice = "display" }
        }
        GroupCard {
            ToggleRow(stringResource(R.string.low_stock_channel), prefs.lowStockAlerts,
                stringResource(R.string.low_stock_alert_help)) { value -> update { it.copy(lowStockAlerts = value) } }
            RowDivider()
            ToggleRow(stringResource(R.string.course_end_setting), prefs.courseEndAlerts,
                stringResource(R.string.course_end_setting_help)) { value -> update { it.copy(courseEndAlerts = value) } }
            RowDivider()
            ToggleRow(stringResource(R.string.cabinet_expiry_setting), prefs.cabinetExpiryAlerts,
                stringResource(R.string.cabinet_expiry_setting_help)) { value -> update { it.copy(cabinetExpiryAlerts = value) } }
            RowDivider()
            ToggleRow(stringResource(R.string.appointment_reminder_setting), prefs.appointmentAlerts,
                stringResource(R.string.appointment_reminder_setting_help)) { value -> update { it.copy(appointmentAlerts = value) } }
        }
        SectionLabel(stringResource(R.string.reminder_audio), Modifier.padding(start = 4.dp))
        GroupCard {
            ToggleRow(stringResource(R.string.sound), prefs.sound) { value -> update { it.copy(sound = value) } }
            RowDivider()
            SettingRow(stringResource(R.string.reminder_sound), soundTitle) { pickSound(appointment = false) }
            RowDivider()
            SettingRow(stringResource(R.string.appointment_sound_setting), appointmentSoundTitle) {
                pickSound(appointment = true)
            }
            RowDivider()
            SettingRow(stringResource(R.string.sound_play_count), prefs.soundPlays.toString()) { choice = "plays" }
            RowDivider()
            ToggleRow(stringResource(R.string.vibration), prefs.vibration) { value -> update { it.copy(vibration = value) } }
        }
        SectionLabel(stringResource(R.string.reminder_auto_repeat), Modifier.padding(start = 4.dp))
        GroupCard {
            SettingRow(stringResource(R.string.repeat_count), repeatLabel(prefs.repeats)) { choice = "repeat" }
            RowDivider()
            SettingRow(stringResource(R.string.repeat_interval), stringResource(R.string.minutes_value, prefs.repeatMinutes)) { choice = "interval" }
        }
        HelperText(R.string.repeat_count_help)
        SectionLabel(stringResource(R.string.reminder_manual_snooze), Modifier.padding(start = 4.dp))
        GroupCard {
            SettingRow(stringResource(R.string.snooze_interval), stringResource(R.string.minutes_value, prefs.snoozeMinutes)) { choice = "snooze" }
        }
        HelperText(R.string.snooze_choice_help)
        SectionLabel(stringResource(R.string.reminder_confirmation_section), Modifier.padding(start = 4.dp))
        GroupCard {
            ToggleRow(stringResource(R.string.protect_intake), prefs.confirmIntake,
                stringResource(R.string.protect_intake_help)) { enabled ->
                ui.update { ui.repo.updatePreferences { it.copy(confirmIntake = enabled) } }
            }
        }
        GroupCard {
            SettingRow(stringResource(R.string.dismiss_action),
                stringResource(if (prefs.snoozeOnDismiss) R.string.dismiss_snooze else R.string.dismiss_keep)) { choice = "dismiss" }
        }
        HelperText(R.string.dismiss_help)
        SectionLabel(stringResource(R.string.android_delivery), Modifier.padding(start = 4.dp))
        GroupCard {
            SettingRow(stringResource(R.string.permission_notifications),
                stringResource(if (access.notifications) R.string.permission_allowed else R.string.permission_blocked)) {
                if (Build.VERSION.SDK_INT >= 33 &&
                    context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED
                ) runtimePermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                else open(notificationSettings)
            }
            RowDivider()
            SettingRow(stringResource(R.string.permission_exact),
                stringResource(if (access.exact) R.string.permission_allowed else R.string.permission_inexact),
                enabled = Build.VERSION.SDK_INT >= 31) {
                if (Build.VERSION.SDK_INT >= 31) open(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, packageUri))
            }
            RowDivider()
            SettingRow(stringResource(R.string.open_reminder_channel)) {
                val channel = ui.app.reminders.globalChannel(prefs)
                open(Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                    .putExtra(Settings.EXTRA_CHANNEL_ID, channel.id))
            }
            RowDivider()
            SettingRow(stringResource(R.string.app_settings)) { open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, packageUri)) }
            RowDivider()
            SettingRow(stringResource(R.string.reminder_diagnostics), onClick = onDiagnostics)
        }
        HelperText(R.string.permission_exact_help)
        if (access.backgroundRestricted) HelperText(R.string.permission_background)
        if (access.blockedChannels) HelperText(R.string.permission_channel)
        HelperText(R.string.android_limits)
    }
    when (choice) {
        "plays" -> ChoiceDialog(stringResource(R.string.sound_play_count), SOUND_PLAY_COUNTS, prefs.soundPlays,
            { it.toString() }, { choice = null }) { value -> update { it.copy(soundPlays = value) } }
        "dismiss" -> ChoiceDialog(stringResource(R.string.dismiss_action), listOf(false, true), prefs.snoozeOnDismiss,
            { stringResource(if (it) R.string.dismiss_snooze else R.string.dismiss_keep) },
            { choice = null }) { value -> update { it.copy(snoozeOnDismiss = value) } }
        "display" -> ChoiceDialog(stringResource(R.string.reminder_display), listOf(false, true), prefs.popupReminders,
            { stringResource(if (it) R.string.reminder_popup else R.string.reminder_standard) },
            onDismiss = { choice = null }, onSelect = { popup -> update { it.copy(popupReminders = popup) } })
        "repeat" -> ChoiceDialog(stringResource(R.string.repeat_count), REPEAT_COUNTS, prefs.repeats, { repeatLabel(it) },
            onDismiss = { choice = null }, onSelect = { number -> update { it.copy(repeats = number) } })
        "interval", "snooze" -> {
            val isSnooze = choice == "snooze"
            ChoiceDialog(stringResource(if (isSnooze) R.string.snooze_interval else R.string.repeat_interval),
                if (isSnooze) SNOOZE_INTERVALS else REPEAT_INTERVALS, if (isSnooze) prefs.snoozeMinutes else prefs.repeatMinutes,
                { stringResource(R.string.minutes_value, it) }, onDismiss = { choice = null },
                onSelect = { value -> update { if (isSnooze) it.copy(snoozeMinutes = value) else it.copy(repeatMinutes = value) } })
        }
    }
}

@Composable
private fun repeatLabel(count: Int): String = when (count) {
    UNLIMITED_REPEATS -> stringResource(R.string.repeat_unlimited)
    0 -> stringResource(R.string.repeat_none)
    else -> count.toString()
}

@Composable
fun MedicationRemindersScreen(med: Medication, ui: UiActions) {
    var chooser by remember { mutableStateOf<String?>(null) }
    fun update(transform: (Medication) -> Medication) {
        ui.update {
            ui.repo.saveOptions(med.id, transform)
            ui.refreshReminders()
        }
    }
    SettingsColumn {
        SectionLabel(med.name, Modifier.padding(start = 4.dp))
        GroupCard {
            ToggleRow(stringResource(R.string.pause), med.paused, stringResource(R.string.pause_help)) { value ->
                update { it.copy(paused = value, pauseUntilDay = if (value) null else it.pauseUntilDay) }
            }
        }
        GroupCard {
            SettingRow(stringResource(R.string.alarm_sound_mode), stringResource(alertLabel(med.alertMode))) { chooser = "alert" }
            RowDivider()
            SettingRow(stringResource(R.string.repeat_count), med.repeats?.let { repeatLabel(it) } ?: stringResource(R.string.repeat_inherited)) {
                chooser = "repeat"
            }
            RowDivider()
            SettingRow(stringResource(R.string.repeat_interval), med.repeatMinutes?.let { stringResource(R.string.minutes_value, it) }
                ?: stringResource(R.string.repeat_inherited)) { chooser = "interval" }
        }
    }
    when (chooser) {
        "alert" -> ChoiceDialog(stringResource(R.string.alarm_sound_mode), AlertMode.entries, med.alertMode,
            { stringResource(alertLabel(it)) }, { chooser = null }) { mode -> update { it.copy(alertMode = mode) } }
        "repeat" -> ChoiceDialog(stringResource(R.string.repeat_count), listOf<Int?>(null) + REPEAT_COUNTS, med.repeats,
            { it?.let { value -> repeatLabel(value) } ?: stringResource(R.string.repeat_inherited) }, { chooser = null }) { value -> update { it.copy(repeats = value) } }
        "interval" -> ChoiceDialog(stringResource(R.string.repeat_interval), listOf<Int?>(null) + REPEAT_INTERVALS, med.repeatMinutes,
            { if (it == null) stringResource(R.string.repeat_inherited) else stringResource(R.string.minutes_value, it) },
            { chooser = null }) { value -> update { it.copy(repeatMinutes = value) } }
    }
}

@Composable
fun SettingsColumn(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
}

@Composable
private fun HelperText(id: Int) {
    Text(stringResource(id), Modifier.padding(horizontal = 4.dp),
        color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
}

private suspend fun seedDemo(repo: PillRepository, names: List<String>, dosage: String) = repo.database.withTransaction {
    if (repo.dao.medications().isNotEmpty()) return@withTransaction
    val today = LocalDate.now().toEpochDay()
    val day = today - 14
    val forms = listOf(Form.CAPSULE, Form.SPRAY, Form.DROPS)
    val slots = listOf(listOf(510, 900, 1200), listOf(510, 1200), listOf(510, 1140))
    val events = names.mapIndexed { index, name ->
        val id = UUID.randomUUID().toString()
        repo.dao.saveMedication(Medication(id, name, forms[index], index, paused = true,
            stockEnabled = true, threshold = if (index == 2) 3_000_000 else 5_000_000,
            dosage = dosage, scheduleEnabled = true))
        repo.changeStock(id, StockKind.COUNT, listOf(24_000_000L, 13_000_000L, 2_500_000L)[index])
        Schedule(UUID.randomUUID().toString(), id, name, forms[index], index, dosage,
            if (index == 2) 500_000L else 1_000_000L, day, null, 127, slots[index], wallMinute(day, 0))
            .also { repo.dao.insertSchedules(listOf(it)) }
    }
    events.forEachIndexed { index, schedule ->
        val old = schedule.occurrences(today - 1).first()
        repo.markEvents(listOf(old), if (index == 1) MarkKind.SKIPPED else MarkKind.TAKEN, old.timestamp() + 2 * 60_000)
        if (index < 2) {
            val first = schedule.occurrences(today).first()
            if (first.timestamp() < System.currentTimeMillis()) {
                repo.markEvents(listOf(first), MarkKind.TAKEN, first.timestamp())
            }
        }
    }
}
