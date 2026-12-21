package com.pilllog.app.ui

import android.app.NotificationManager
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pilllog.app.R
import com.pilllog.app.data.Preferences
import com.pilllog.app.data.localDateTime
import com.pilllog.app.reminder.ReminderAccess

@Composable
fun ReminderDiagnostics(prefs: Preferences, ui: UiActions) {
    val reminders = ui.app.reminders
    var access by remember { mutableStateOf<ReminderAccess?>(null) }
    var importance by remember { mutableIntStateOf(NotificationManager.IMPORTANCE_UNSPECIFIED) }
    var channelEnabled by remember { mutableStateOf(false) }
    var appointmentChannelEnabled by remember { mutableStateOf(false) }
    var sound by remember { mutableStateOf("") }
    val next by reminders.nextScheduled.collectAsStateWithLifecycle()
    fun update() {
        access = reminders.access()
        val channel = reminders.globalChannel(prefs)
        importance = channel.importance
        channelEnabled = reminders.isChannelEnabled(channel)
        appointmentChannelEnabled = reminders.appointmentChannelAvailable(prefs)
        sound = reminders.soundTitle(channel)
    }
    LifecycleResumeEffect(prefs) {
        update()
        ui.refreshReminders()
        onPauseOrDispose {}
    }
    SettingsColumn {
        GroupCard {
            access?.let {
                DiagnosticValue(R.string.permission_notifications, permissionLabel(it.notifications))
                RowDivider()
                DiagnosticValue(R.string.permission_exact, permissionLabel(it.exact))
                RowDivider()
                DiagnosticValue(R.string.background_restriction, if (it.backgroundRestricted)
                    stringResource(R.string.background_limited) else stringResource(R.string.background_no_restriction))
                RowDivider()
                DiagnosticValue(R.string.channel_status, permissionLabel(channelEnabled))
                RowDivider()
                DiagnosticValue(R.string.channel_importance, stringResource(when (importance) {
                    NotificationManager.IMPORTANCE_NONE -> R.string.permission_blocked
                    NotificationManager.IMPORTANCE_MIN -> R.string.importance_min
                    NotificationManager.IMPORTANCE_LOW -> R.string.importance_low
                    NotificationManager.IMPORTANCE_DEFAULT -> R.string.importance_default
                    NotificationManager.IMPORTANCE_HIGH, NotificationManager.IMPORTANCE_MAX -> R.string.importance_high
                    else -> R.string.backup_never
                }))
                RowDivider()
                DiagnosticValue(R.string.appointment_channel_status, permissionLabel(appointmentChannelEnabled))
                RowDivider()
                DiagnosticValue(R.string.reminder_sound, sound)
                RowDivider()
            }
            val alarm = next?.let(::localDateTime)
            DiagnosticValue(R.string.next_alarm, if (alarm == null) stringResource(R.string.next_alarm_none)
                else "${localDate(alarm.toLocalDate())} · ${localTime(alarm.toLocalTime())}")
        }
        MainAction(onClick = {
            val sent = reminders.test(prefs)
            update()
            ui.message(if (sent) R.string.test_sent else R.string.test_blocked)
        }) { Text(stringResource(R.string.test_notification)) }
    }
}

@Composable
private fun permissionLabel(allowed: Boolean) =
    stringResource(if (allowed) R.string.permission_allowed else R.string.permission_blocked)

@Composable
private fun DiagnosticValue(label: Int, value: String) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 15.dp, vertical = 8.dp)) {
        Text(stringResource(label), style = MaterialTheme.typography.bodyLarge)
        Text(value, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
