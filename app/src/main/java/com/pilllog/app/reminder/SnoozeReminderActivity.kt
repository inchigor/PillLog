package com.pilllog.app.reminder

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pilllog.app.PillLogApplication
import com.pilllog.app.R
import com.pilllog.app.data.Preferences
import com.pilllog.app.data.SNOOZE_INTERVALS
import com.pilllog.app.data.ThemeMode
import com.pilllog.app.ui.FlowRowCompat
import com.pilllog.app.ui.PillTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

class SnoozeReminderActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val id = intent.data?.lastPathSegment?.takeIf { intent.action == CHOOSE_SNOOZE }
        if (id == null) {
            finish()
            return
        }
        enableEdgeToEdge()
        setContent {
            SnoozeSheet(application as PillLogApplication, id, ::finish)
        }
    }

    companion object {
        private const val CHOOSE_SNOOZE = "com.pilllog.app.CHOOSE_SNOOZE"

        fun pendingIntent(context: Context, eventId: String): PendingIntent = PendingIntent.getActivity(
            context, 0, Intent(context, SnoozeReminderActivity::class.java).setAction(CHOOSE_SNOOZE)
                .setData(Uri.Builder().scheme("pilllog").authority("snooze").appendPath(eventId).build()),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SnoozeSheet(app: PillLogApplication, id: String, close: () -> Unit) {
    val prefs by app.repository.preferences.collectAsStateWithLifecycle(initialValue = Preferences())
    var selection by rememberSaveable { mutableStateOf<Int?>(null) }
    val minutes = selection ?: prefs.snoozeMinutes.takeIf { it in SNOOZE_INTERVALS } ?: 10
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var unavailable by remember { mutableStateOf(false) }
    LaunchedEffect(id) {
        unavailable = app.reminders.pendingIntake(id) == null
    }
    PillTheme(when (prefs.theme) {
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
    }) {
        ModalBottomSheet(onDismissRequest = { if (!busy) close() },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surface) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(start = 20.dp, end = 20.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                Text(stringResource(R.string.snooze_choose), style = MaterialTheme.typography.titleLarge)
                if (unavailable) {
                    Text(stringResource(R.string.reminder_intake_unavailable))
                    TextButton(onClick = close) { Text(stringResource(R.string.cancel)) }
                } else {
                    FlowRowCompat {
                        SNOOZE_INTERVALS.forEach { value ->
                            FilterChip(selected = minutes == value, onClick = { selection = value }, enabled = !busy,
                                label = { Text(stringResource(R.string.minutes_value, value)) })
                        }
                    }
                    FlowRowCompat {
                        Button(enabled = !busy, onClick = {
                            if (!busy) {
                                busy = true
                                scope.launch {
                                    try {
                                        if (app.reminders.snooze(id, minutes)) close() else unavailable = true
                                    } catch (error: CancellationException) {
                                        throw error
                                    } catch (_: Exception) {
                                        unavailable = true
                                    } finally {
                                        busy = false
                                    }
                                }
                            }
                        }) { Text(stringResource(R.string.snooze_action, minutes)) }
                        TextButton(onClick = close, enabled = !busy) { Text(stringResource(R.string.cancel)) }
                    }
                }
            }
        }
    }
}
