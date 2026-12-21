package com.pilllog.app.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.pilllog.app.R
import com.pilllog.app.data.Backup
import com.pilllog.app.data.BackupData
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

private data class ExportRequest(val password: String?)

@Composable
fun BackupScreen(ui: UiActions, onAutomatic: () -> Unit, onRestored: () -> Unit) {
    val resolver = LocalContext.current.contentResolver
    var exportDialog by remember { mutableStateOf(false) }
    var exportRequest by remember { mutableStateOf<ExportRequest?>(null) }
    var encrypted by remember { mutableStateOf<ByteArray?>(null) }
    var verified by remember { mutableStateOf<BackupData?>(null) }
    var busy by remember { mutableStateOf(false) }

    fun work(error: Int, task: suspend () -> Unit) {
        if (busy) return
        busy = true
        ui.scope.launch {
            try {
                task()
            } catch (exception: CancellationException) {
                throw exception
            } catch (_: Exception) {
                ui.message(error)
            } finally {
                busy = false
            }
        }
    }

    suspend fun read(uri: Uri) = withContext(Dispatchers.IO) {
        requireNotNull(resolver.openInputStream(uri)).use { Backup.inspect(it) }
    }

    val exportFile = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        val request = exportRequest
        exportRequest = null
        if (uri != null && request == null) ui.message(R.string.backup_io)
        if (uri != null && request != null) work(R.string.backup_io) {
            val snapshot = ui.repo.snapshot()
            if (runCatching { Backup.validate(snapshot) }.isFailure) {
                ui.message(R.string.backup_invalid_data)
                return@work
            }
            withContext(Dispatchers.IO) {
                requireNotNull(resolver.openOutputStream(uri, "wt")).use { Backup.write(snapshot, it, request.password) }
            }
            ui.message(R.string.backup_exported)
        }
    }
    val importFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) work(R.string.backup_invalid) {
            val bytes = read(uri)
            if (Backup.requiresPassword(bytes)) encrypted = bytes else verified = Backup.decode(bytes, null)
        }
    }

    SettingsColumn {
        SectionLabel(stringResource(R.string.local_only), Modifier.padding(start = 4.dp))
        GroupCard {
            Text(stringResource(R.string.backup_privacy), Modifier.padding(15.dp),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            RowDivider()
            SettingRow(stringResource(R.string.backup_automatic), onClick = onAutomatic)
            RowDivider()
            SettingRow(stringResource(R.string.backup_export), enabled = !busy) { exportDialog = true }
            RowDivider()
            SettingRow(stringResource(R.string.backup_import), enabled = !busy) { importFile.launch(arrayOf("*/*")) }
        }
        if (busy) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            Text(stringResource(R.string.backup_busy), style = MaterialTheme.typography.bodySmall)
        }
    }

    if (exportDialog) {
        var protect by remember { mutableStateOf(true) }
        var first by remember { mutableStateOf("") }
        var second by remember { mutableStateOf("") }
        PillAlertDialog(onDismissRequest = { exportDialog = false },
            title = { Text(stringResource(R.string.backup_export)) },
            text = {
                Column(Modifier.dialogBodyScroll(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.backup_privacy))
                    ToggleRow(stringResource(R.string.backup_encrypt), protect, onChange = { protect = it })
                    if (protect) {
                        PasswordField(first, { first = it }, R.string.backup_password)
                        PasswordField(second, { second = it }, R.string.backup_password_confirm)
                        Text(stringResource(if (second.isNotEmpty() && second != first) R.string.backup_password_mismatch
                            else R.string.backup_password_help), style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                DialogAction(enabled = !protect || (first.length >= 8 && first == second), onClick = {
                    exportRequest = ExportRequest(first.takeIf { protect })
                    exportDialog = false
                    exportFile.launch("PillLog-${LocalDate.now()}.json")
                }) { Text(stringResource(R.string.backup_export)) }
            }, dismissButton = { DialogAction(primary = false, onClick = { exportDialog = false }) { Text(stringResource(R.string.cancel)) } })
    }
    encrypted?.let { bytes ->
        var password by remember { mutableStateOf("") }
        var failed by remember { mutableStateOf(false) }
        PillAlertDialog(onDismissRequest = { if (!busy) encrypted = null },
            title = { Text(stringResource(R.string.backup_unlock)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    PasswordField(password, { password = it; failed = false }, R.string.backup_password)
                    if (failed) Text(stringResource(R.string.backup_wrong_password), color = MaterialTheme.colorScheme.error)
                    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                }
            },
            confirmButton = {
                DialogAction(enabled = password.isNotEmpty() && !busy, onClick = {
                    work(R.string.backup_wrong_password) {
                        try {
                            verified = Backup.decode(bytes, password)
                            encrypted = null
                        } catch (exception: CancellationException) {
                            throw exception
                        } catch (_: Exception) {
                            failed = true
                        }
                    }
                }) { Text(stringResource(R.string.backup_check)) }
            }, dismissButton = { DialogAction(primary = false, enabled = !busy, onClick = { encrypted = null }) { Text(stringResource(R.string.cancel)) } })
    }
    verified?.let { snapshot ->
        PillAlertDialog(onDismissRequest = { verified = null },
            title = { Text(stringResource(R.string.backup_validated)) },
            text = { Text(stringResource(R.string.backup_replace, snapshot.medications.size, snapshot.marks.size,
                snapshot.doctors.size, snapshot.appointments.size)) },
            confirmButton = {
                DialogAction(onClick = {
                    verified = null
                    work(R.string.backup_invalid) {
                        ui.repo.restore(snapshot)
                        onRestored()
                        ui.message(R.string.backup_restored)
                        ui.update { ui.app.reminders.resetAfterRestore() }
                    }
                }) { Text(stringResource(R.string.backup_import)) }
            },
            dismissButton = { DialogAction(primary = false, onClick = { verified = null }) { Text(stringResource(R.string.cancel)) } })
    }
}

@Composable
internal fun PasswordField(value: String, onChange: (String) -> Unit, label: Int) {
    OutlinedTextField(value, { onChange(it.take(256)) }, label = { Text(stringResource(label)) },
        modifier = Modifier.fillMaxWidth(), singleLine = true, visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
}
