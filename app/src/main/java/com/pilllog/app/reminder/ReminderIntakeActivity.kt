package com.pilllog.app.reminder

import android.app.KeyguardManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.fragment.app.FragmentActivity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pilllog.app.PillLogApplication
import com.pilllog.app.R
import com.pilllog.app.data.Event
import com.pilllog.app.data.ThemeMode
import com.pilllog.app.ui.AppLockGate
import com.pilllog.app.ui.FlowRowCompat
import com.pilllog.app.ui.FormIcon
import com.pilllog.app.ui.GroupCard
import com.pilllog.app.ui.PillTheme
import com.pilllog.app.ui.RowDivider
import com.pilllog.app.ui.localTime
import com.pilllog.app.ui.stockAmount
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

// These activities are private destinations. Neither one exposes intake controls on the keyguard.
abstract class ReminderPanelActivity : FragmentActivity() {
    protected fun deviceLocked(): Boolean = getSystemService(KeyguardManager::class.java).isDeviceLocked

    override fun onResume() {
        super.onResume()
        if (deviceLocked()) finish()
    }
}

class ReminderIntakeActivity : ReminderPanelActivity() {
    private var group by mutableStateOf<ReminderGroup?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!readGroup(intent)) return
        enableEdgeToEdge()
        setContent {
            AppLockGate(application as PillLogApplication) {
                group?.let { current ->
                    key(current) {
                        ReminderIntakeSheet(application as PillLogApplication, current, ::finish) {
                            startActivity(SnoozeReminderActivity.openIntent(this, current))
                            finish()
                        }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        readGroup(intent)
    }

    private fun readGroup(intent: Intent): Boolean {
        group = intent.data?.takeIf {
            intent.action == INTAKE && it.scheme == "pilllog" && it.authority == "intake" && !deviceLocked()
        }?.pathSegments?.singleOrNull()?.let(ReminderGroup::fromTag)
        if (group == null) finish()
        return group != null
    }

    companion object {
        private const val INTAKE = "com.pilllog.app.REMINDER_INTAKE"

        fun pendingIntent(context: Context, tag: String): PendingIntent = PendingIntent.getActivity(
            context, 0, Intent(context, ReminderIntakeActivity::class.java).setAction(INTAKE)
                .setData(requireNotNull(ReminderGroup.fromTag(tag)).uri("intake"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReminderIntakeSheet(app: PillLogApplication, group: ReminderGroup, close: () -> Unit, snooze: () -> Unit) {
    val theme by app.repository.preferences.collectAsStateWithLifecycle(initialValue = null)
    val source = remember(group) {
        app.repository.database.invalidationTracker.createFlow("Medication", "Schedule", "EventMark", "Preferences", "Delivery")
            .map { app.reminders.pendingIntakes(group) }
    }
    val events by source.collectAsStateWithLifecycle(initialValue = null)
    val scope = rememberCoroutineScope()
    var manuallySelected by rememberSaveable { mutableStateOf<ArrayList<String>?>(null) }
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val current = events.orEmpty()
    val selected = manuallySelected?.toSet() ?: current.singleOrNull()?.let { setOf(it.id) }.orEmpty()
    val accepted = current.map { it.id }.filter { it in selected }.toSet()
    PillTheme(when (theme?.theme) {
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
        else -> isSystemInDarkTheme()
    }) {
        ModalBottomSheet(
            onDismissRequest = { if (!busy) close() },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surface,
        ) {
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                    .padding(start = 20.dp, end = 20.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(stringResource(R.string.reminder_group_title, localTime(group.time.toLocalTime())),
                    style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                Text(stringResource(R.string.intake_review_title), style = MaterialTheme.typography.titleLarge)
                when {
                    events == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                    current.isEmpty() -> Text(stringResource(R.string.reminder_intake_unavailable))
                    else -> {
                        Text(stringResource(R.string.reminder_group_select), style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        GroupCard {
                            current.forEachIndexed { index, event ->
                                if (index > 0) RowDivider()
                                ReminderIntakeRow(event, event.id in accepted, !busy) { checked ->
                                    manuallySelected = ArrayList(if (checked) accepted + event.id else accepted - event.id)
                                }
                            }
                        }
                        if (failed) Text(stringResource(R.string.error_generic), color = MaterialTheme.colorScheme.error)
                        Button(enabled = !busy && accepted.isNotEmpty(), modifier = Modifier.fillMaxWidth(), onClick = {
                            busy = true
                            failed = false
                            scope.launch {
                                try {
                                    app.reminders.confirm(group, accepted)
                                    close()
                                } catch (error: CancellationException) {
                                    throw error
                                } catch (_: Exception) {
                                    failed = true
                                } finally {
                                    busy = false
                                }
                            }
                        }) { Text(stringResource(R.string.reminder_group_confirm, accepted.size)) }
                    }
                }
                FlowRowCompat {
                    TextButton(enabled = !busy, onClick = close) { Text(stringResource(R.string.intake_review_no)) }
                    if (current.isNotEmpty()) TextButton(enabled = !busy, onClick = snooze) {
                        Text(stringResource(R.string.reminder_group_snooze))
                    }
                }
            }
        }
    }
}

@Composable
private fun ReminderIntakeRow(event: Event, selected: Boolean, enabled: Boolean, toggle: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 52.dp)
            .toggleable(selected, enabled = enabled, role = Role.Checkbox, onValueChange = toggle)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        FormIcon(event.form, event.color, size = 32, cornerRadius = 9.dp, iconShape = event.iconShape)
        Column(Modifier.weight(1f)) {
            Text(event.name, style = MaterialTheme.typography.titleSmall)
            Text(stockAmount(event.form, event.quantity), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Checkbox(selected, onCheckedChange = null, enabled = enabled)
    }
}
