package com.pilllog.app.ui

import android.content.Intent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pilllog.app.R
import com.pilllog.app.data.BackupFrequency
import com.pilllog.app.data.LocalBackupSettings
import com.pilllog.app.data.localDateTime

@Composable
fun LocalBackupScreen(ui: UiActions) {
    val store = ui.app.localBackups
    val loaded by store.settings.collectAsStateWithLifecycle(null)
    val settings = loaded ?: LocalBackupSettings()
    var choice by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var password by remember { mutableStateOf("") }
    var confirmation by remember { mutableStateOf("") }
    val ready = loaded != null && settings.folder != null && settings.wrappedPassword != null
    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        result.data?.data?.let { uri -> ui.update { store.selectFolder(uri) } }
    }
    SettingsColumn {
        Text(stringResource(R.string.auto_backup_explanation), Modifier.padding(4.dp),
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        GroupCard {
            SettingRow(stringResource(R.string.backup_frequency), stringResource(backupFrequencyLabel(settings.frequency)),
                enabled = ready && !busy) { choice = "frequency" }
            RowDivider()
            SettingRow(stringResource(R.string.backup_folder), settings.folder?.let {
                android.provider.DocumentsContract.getTreeDocumentId(android.net.Uri.parse(it)).substringAfter(':')
            }, enabled = !busy) {
                folderPicker.launch(Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).putExtra(Intent.EXTRA_LOCAL_ONLY, true))
            }
            RowDivider()
            SettingRow(stringResource(R.string.backup_retention), settings.retention.toString(), enabled = !busy) { choice = "retention" }
            RowDivider()
            SettingRow(stringResource(R.string.backup_password), stringResource(
                if (settings.wrappedPassword == null) R.string.backup_password_missing else R.string.backup_password_set
            ), enabled = !busy) { choice = "password" }
        }
        val date = settings.lastSuccess?.let(::localDateTime)
        Text(stringResource(R.string.backup_last, if (date == null) stringResource(R.string.backup_never)
            else "${localDate(date.toLocalDate())} · ${localTime(date.toLocalTime())}"),
            Modifier.padding(4.dp), style = MaterialTheme.typography.bodyMedium)
        MainAction(enabled = ready && !busy, onClick = {
            busy = true
            ui.update(R.string.backup_exported) {
                try { store.create() } finally { busy = false }
            }
        }) { Text(stringResource(R.string.backup_now)) }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    }
    when (choice) {
        "frequency" -> ChoiceDialog(stringResource(R.string.backup_frequency), BackupFrequency.entries, settings.frequency,
            { stringResource(backupFrequencyLabel(it)) }, { choice = null }) { value ->
            ui.update { store.configure { it.copy(frequency = value) } }
        }
        "retention" -> ChoiceDialog(stringResource(R.string.backup_retention), listOf(3, 7, 14), settings.retention,
            { it.toString() }, { choice = null }) { value -> ui.update { store.configure { it.copy(retention = value) } } }
        "password" -> {
            val dismiss = { password = ""; confirmation = ""; choice = null }
            PillAlertDialog(onDismissRequest = dismiss, title = { Text(stringResource(R.string.backup_password)) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(R.string.backup_password_help))
                        PasswordField(password, { password = it }, R.string.backup_password)
                        PasswordField(confirmation, { confirmation = it }, R.string.backup_password_confirm)
                    }
                }, confirmButton = {
                    DialogAction(enabled = password.length >= 8 && password == confirmation, onClick = {
                        val entered = password
                        dismiss()
                        ui.update { store.setPassword(entered) }
                    }) { Text(stringResource(R.string.save)) }
                }, dismissButton = { DialogAction(primary = false, onClick = dismiss) { Text(stringResource(R.string.cancel)) } })
        }
    }
}

private fun backupFrequencyLabel(frequency: BackupFrequency) = when (frequency) {
    BackupFrequency.OFF -> R.string.backup_off
    BackupFrequency.DAILY -> R.string.backup_daily
    BackupFrequency.WEEKLY -> R.string.backup_weekly
}
