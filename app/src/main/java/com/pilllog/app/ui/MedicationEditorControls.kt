package com.pilllog.app.ui

import android.text.format.DateFormat
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.pilllog.app.R
import com.pilllog.app.data.Form
import com.pilllog.app.data.IconShape
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.TextStyle

@Composable
fun MedicationField(
    value: String,
    onValueChange: (String) -> Unit,
    label: Int,
    required: Boolean = false,
    helper: Int? = null,
    minLines: Int = 1,
    maxLines: Int = 1,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
) {
    val title = stringResource(label)
    OutlinedTextField(
        value = value, onValueChange = onValueChange, modifier = Modifier.fillMaxWidth(),
        label = { Text(if (required) stringResource(R.string.required_field, title) else title) },
        supportingText = helper?.let { id -> { Text(stringResource(id)) } },
        shape = RoundedCornerShape(13.dp), singleLine = maxLines == 1, minLines = minLines, maxLines = maxLines,
        keyboardOptions = keyboardOptions,
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = MaterialTheme.colorScheme.surface,
            unfocusedContainerColor = MaterialTheme.colorScheme.surface,
            unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
        ),
    )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun MedicationAppearanceSheet(shape: IconShape, color: Int, onDismiss: () -> Unit, onApply: (IconShape, Int) -> Unit) {
    var selectedShape by rememberSaveable { mutableStateOf(shape) }
    var selectedColor by rememberSaveable { mutableIntStateOf(color) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(stringResource(R.string.med_appearance), style = MaterialTheme.typography.titleLarge)
            Box(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerLow, RoundedCornerShape(16.dp))
                .padding(10.dp), contentAlignment = Alignment.Center) {
                FormIcon(Form.OTHER, selectedColor, size = 74, cornerRadius = 18.dp, iconShape = selectedShape)
            }
            SectionLabel(stringResource(R.string.icon_shape))
            IconShape.entries.chunked(4).forEach { shapes ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    shapes.forEach { item ->
                        val selected = item == selectedShape
                        val shape = RoundedCornerShape(12.dp)
                        Column(Modifier.weight(1f).clip(shape)
                            .background(if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow)
                            .then(if (selected) Modifier.border(1.dp, MaterialTheme.colorScheme.primary, shape) else Modifier)
                            .selectable(selected, role = Role.RadioButton) { selectedShape = item }
                            .heightIn(min = 56.dp).padding(horizontal = 2.dp, vertical = 6.dp),
                            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            FormIcon(Form.OTHER, selectedColor, size = 28, cornerRadius = 8.dp, iconShape = item)
                            Text(stringResource(iconLabel(item)), style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center)
                        }
                    }
                    repeat(4 - shapes.size) { Spacer(Modifier.weight(1f)) }
                }
            }
            SectionLabel(stringResource(R.string.color))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                colorLabels.forEachIndexed { index, label ->
                    val selected = selectedColor == index
                    val description = stringResource(label)
                    Box(Modifier.size(48.dp).clip(CircleShape).selectable(selected, role = Role.RadioButton) { selectedColor = index }
                        .semantics { contentDescription = description },
                        contentAlignment = Alignment.Center) {
                        if (selected) Box(Modifier.size(43.dp).border(2.dp, MaterialTheme.colorScheme.primary, CircleShape))
                        Box(Modifier.size(33.dp).background(medicationColor(index), CircleShape), contentAlignment = Alignment.Center) {
                            if (selected) Icon(Icons.Default.Check, null, Modifier.size(17.dp), tint = if (medicationColor(index).luminance() > .179f) Color.Black else Color.White)
                        }
                    }
                }
            }
            Button(onClick = { onApply(selectedShape, selectedColor) }, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.apply_choice))
            }
        }
    }
}

@Composable
fun WeekdaySelector(weekdays: Int, onChange: (Int) -> Unit) {
    val locale = locale()
    val fontScale = androidx.compose.ui.platform.LocalDensity.current.fontScale
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns = if (fontScale <= 1.15f && maxWidth >= 300.dp) 7 else if (maxWidth >= 230.dp) 4 else 3
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            DayOfWeek.entries.chunked(columns).forEach { weekRow ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    weekRow.forEach { day ->
                        val mask = 1 shl (day.value - 1)
                        val selected = weekdays and mask != 0
                        val shape = RoundedCornerShape(11.dp)
                        val fullName = day.getDisplayName(TextStyle.FULL_STANDALONE, locale)
                        Box(Modifier.weight(1f).heightIn(min = 48.dp).clip(shape)
                            .background(if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface)
                            .selectable(selected, role = Role.Checkbox) { onChange(weekdays xor mask) }
                            .semantics { contentDescription = fullName }.padding(vertical = 5.dp),
                            contentAlignment = Alignment.Center) {
                            Text(day.getDisplayName(TextStyle.SHORT_STANDALONE, locale).trimEnd('.'),
                                style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center)
                        }
                    }
                    repeat(columns - weekRow.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScheduleDatePicker(date: LocalDate, onDismiss: () -> Unit, onSelect: (LocalDate) -> Unit) {
    val state = rememberDatePickerState(initialSelectedDateMillis = date.toEpochDay() * MILLIS_PER_DAY, yearRange = 1900..9999)
    DatePickerDialog(onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(enabled = state.selectedDateMillis != null, onClick = {
                state.selectedDateMillis?.let { onSelect(LocalDate.ofEpochDay(Math.floorDiv(it, MILLIS_PER_DAY))) }
            }) { Text(stringResource(R.string.apply_choice)) }
        },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel)) } }) {
        DatePicker(state, modifier = Modifier.verticalScroll(rememberScrollState()))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScheduleTimePicker(time: LocalTime, onDismiss: () -> Unit, onSelect: (LocalTime) -> Unit) {
    val context = LocalContext.current
    val state = rememberTimePickerState(time.hour, time.minute, is24Hour = DateFormat.is24HourFormat(context))
    val configuration = androidx.compose.ui.platform.LocalConfiguration.current
    var input by rememberSaveable { mutableStateOf(configuration.screenHeightDp < 620 || configuration.fontScale > 1.25f) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text(stringResource(R.string.schedule_pick_time)) },
        text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
                if (input) TimeInput(state) else TimePicker(state)
                TextButton(onClick = { input = !input }) {
                    Text(stringResource(if (input) R.string.schedule_clock_mode else R.string.schedule_keyboard_mode))
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSelect(LocalTime.of(state.hour, state.minute)) }) { Text(stringResource(R.string.apply_choice)) }
        },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel)) } })
}

private const val MILLIS_PER_DAY = 86_400_000L
