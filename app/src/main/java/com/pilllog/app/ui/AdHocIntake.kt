package com.pilllog.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pilllog.app.R
import com.pilllog.app.data.*
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

@Composable
fun AdHocIntakeSheet(
    meds: List<Medication>,
    day: LocalDate,
    ui: UiActions,
    initialMedicationId: String? = null,
    onDismiss: () -> Unit,
) {
    val active = meds.filter { !it.archived }
    val schedules by ui.repo.schedules.collectAsStateWithLifecycle(emptyList())
    val index = remember(schedules) { schedules.associateBy { it.medicationId } }
    var selectedId by rememberSaveable {
        mutableStateOf(initialMedicationId?.takeIf { id -> active.any { it.id == id } } ?: active.singleOrNull()?.id)
    }
    var quantity by rememberSaveable { mutableStateOf("") }
    var minute by rememberSaveable { mutableIntStateOf(LocalTime.now().let { it.hour * 60 + it.minute }) }
    var choosing by rememberSaveable { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<Int?>(null) }
    val selected = active.firstOrNull { it.id == selectedId }
    val schedule = selected?.let { index[it.id] }
    val parsed = parseQuantity(quantity)
    val unit = selected?.let { formUnit(it.form, parsed ?: 1_000_000L) }
    val context = LocalContext.current
    val picker = pickerTheme()
    val paper = LocalForest.current.paper
    var choosingTime by rememberSaveable { mutableStateOf(false) }
    val time = LocalTime.ofSecondOfDay(minute * 60L)
    fun setTime(value: LocalTime) {
        minute = value.hour * 60 + value.minute
        error = null
        choosingTime = false
    }

    LaunchedEffect(selectedId, schedule?.id) {
        if (selectedId != null) {
            val med = active.firstOrNull { it.id == selectedId } ?: return@LaunchedEffect
            val value = schedule?.quantity ?: med.defaultQuantity ?: 1_000_000L
            quantity = quantityString(value)
        }
    }

    PillSheet(R.string.adhoc_title, { if (!saving) onDismiss() }, enabled = !saving, ime = true) {
        Text(stringResource(R.string.adhoc_body), style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        GroupCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (selected != null && !largeText()) {
                    Spacer(Modifier.width(14.dp))
                    FormIcon(selected.form, selected.color, 44, iconShape = selected.iconShape)
                }
                SettingRow(selected?.name ?: stringResource(R.string.medications),
                    stringResource(R.string.adhoc_choose)) { choosing = true }
            }
            RowDivider()
            Row(Modifier.fillMaxWidth().heightIn(min = 55.dp).padding(horizontal = 15.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.adhoc_day), style = MaterialTheme.typography.bodyLarge)
                    Text(localDate(day), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            RowDivider()
            SettingRow(stringResource(R.string.adhoc_time), localTime(time)) {
                if (paper) choosingTime = true else timePicker(context, picker, time, ::setTime)
            }
        }
        if (selected != null) {
            QuantityField(quantity, { quantity = it; error = null }, R.string.quantity, required = true,
                suffix = unit)
            if (selected.stockEnabled) {
                Text(stringResource(R.string.stock_balance_value, stockAmount(selected.form, selected.stock)),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        error?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodySmall) }
        FlowRowCompat {
            if (!LocalForest.current.paper) TextButton(enabled = !saving, onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
            MainAction(enabled = !saving && selected != null && parsed != null, onClick = {
                if (saving) return@MainAction
                val med = selected ?: return@MainAction
                val value = parsed ?: return@MainAction
                val at = day.atTime(LocalTime.ofSecondOfDay(minute * 60L))
                    .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
                when {
                    value < 1 -> error = R.string.invalid_quantity
                    at > System.currentTimeMillis() -> error = R.string.actual_future
                    else -> {
                        saving = true
                        error = null
                        ui.recordAdHoc(med.id, value, at) { success ->
                            saving = false
                            if (success) onDismiss()
                        }
                    }
                }
            }) { Text(stringResource(R.string.adhoc_save)) }
        }
    }
    if (choosingTime) ScheduleTimePicker(time, { choosingTime = false }, ::setTime)
    if (choosing && active.isNotEmpty()) ChoiceDialog(stringResource(R.string.medications), active,
        selected ?: active.first(), { it.name }, { choosing = false }) { med -> selectedId = med.id; error = null }
}
