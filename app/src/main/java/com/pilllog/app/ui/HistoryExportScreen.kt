package com.pilllog.app.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.pilllog.app.R
import com.pilllog.app.data.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@Composable
fun HistoryExportScreen(ui: UiActions, meds: List<Medication>, today: LocalDate) {
    var first by rememberSaveable { mutableLongStateOf(today.minusMonths(1).toEpochDay()) }
    var last by rememberSaveable { mutableLongStateOf(today.toEpochDay()) }
    var excluded by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
    var pdf by rememberSaveable { mutableStateOf(true) }
    var chooseMeds by rememberSaveable { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    val start = LocalDate.ofEpochDay(first)
    val end = LocalDate.ofEpochDay(last)
    val context = LocalContext.current
    val picker = pickerTheme()
    val columns = listOf(R.string.medication_info, R.string.planned_time, R.string.actual_time, R.string.history_status)
        .map { stringResource(it) }
    val types = mapOf(ExportStatus.TAKEN to R.string.taken, ExportStatus.SKIPPED to R.string.skipped,
        ExportStatus.UNCONFIRMED to R.string.unconfirmed, ExportStatus.SCHEDULED to R.string.planned)
    val title = stringResource(R.string.history)
    val reportTime = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT).withLocale(locale())
    val period = "${localDate(start)} – ${localDate(end)}"
    val selected = meds.map { it.id }.filterNot(excluded::contains).toSet()
    fun export(uri: Uri, asPdf: Boolean) {
        if (busy) return
        busy = true
        ui.update {
            try {
                withContext(Dispatchers.IO) {
                    val rows = historyExportRows(ui.repo.snapshot(), start, end, selected, System.currentTimeMillis())
                    val label: (ExportStatus) -> String = { context.getString(types.getValue(it)) }
                    requireNotNull(context.contentResolver.openOutputStream(uri, "wt")).use {
                        if (asPdf) writeHistoryPdf(it, title, period, columns, rows, reportTime::format, label)
                        else writeHistoryCsv(it, columns, rows, label)
                    }
                }
                ui.message(R.string.history_file_saved)
            } finally { busy = false }
        }
    }
    val launchPdf = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
        if (uri != null) export(uri, asPdf = true)
    }
    val launchCsv = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        if (uri != null) export(uri, asPdf = false)
    }
    SettingsColumn {
        Text(stringResource(R.string.history_export_privacy), Modifier.padding(4.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        GroupCard {
            SettingRow(stringResource(R.string.export_from), localDate(start)) {
                datePicker(context, picker, start) { first = it.toEpochDay().coerceAtMost(last) }
            }
            RowDivider()
            SettingRow(stringResource(R.string.export_to), localDate(end)) {
                datePicker(context, picker, end) { last = it.toEpochDay().coerceAtLeast(first) }
            }
            RowDivider()
            SettingRow(stringResource(R.string.medications),
                if (selected.size == meds.size) stringResource(R.string.all_medications)
                else stringResource(R.string.export_count, selected.size)) { chooseMeds = !chooseMeds }
            if (chooseMeds) meds.forEach { med ->
                ToggleRow(med.name, med.id !in excluded) { show ->
                    excluded = ArrayList(if (show) excluded - med.id else excluded + med.id)
                }
            }
        }
        GroupCard {
            if (LocalForest.current.paper) {
                Column(Modifier.selectableGroup()) {
                    ExportFormat("PDF", pdf) { pdf = true }
                    RowDivider()
                    ExportFormat("CSV", !pdf) { pdf = false }
                }
            } else {
                SettingRow("PDF", if (pdf) "✓" else null) { pdf = true }
                RowDivider()
                SettingRow("CSV", if (!pdf) "✓" else null) { pdf = false }
            }
        }
        MainAction(enabled = !busy && selected.isNotEmpty() && last - first <= 3660, onClick = {
            if (pdf) launchPdf.launch("PillLog-history-$end.pdf") else launchCsv.launch("PillLog-history-$end.csv")
        }) { Text(stringResource(R.string.history_export)) }
        if (last - first > 3660) Text(stringResource(R.string.export_range_limit))
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    }
}

@Composable
private fun ExportFormat(label: String, selected: Boolean, select: () -> Unit) {
    val paper = LocalForest.current
    Row(Modifier.fillMaxWidth().selectable(selected, role = Role.RadioButton, onClick = select)
        .heightIn(min = paper.target).padding(horizontal = 15.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), color = if (selected) paper.colors.primary else paper.colors.onSurface)
        RadioButton(selected, onClick = null)
    }
}
