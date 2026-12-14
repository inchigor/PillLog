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
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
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
    suffix: String? = null,
) {
    val title = stringResource(label)
    OutlinedTextField(
        value = value, onValueChange = onValueChange, modifier = Modifier.fillMaxWidth(),
        label = { Text(if (required) stringResource(R.string.required_field, title) else title) },
        suffix = suffix?.let { { Text(it) } },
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

private val selectableShapes = listOf(
    IconShape.CAPSULE, IconShape.SCORED, IconShape.OVAL, IconShape.DRAGEE,
    IconShape.DROPS, IconShape.SPRAY, IconShape.INJECTION, IconShape.POWDER,
    IconShape.SOLUTION, IconShape.BOTTLE, IconShape.OTHER,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MedicationAppearanceSheet(
    name: String, shape: IconShape, color: Int, onDismiss: () -> Unit, onApply: (IconShape, Int) -> Unit,
    showShapes: Boolean = true,
) {
    var selectedShape by rememberSaveable { mutableStateOf(shape) }
    var selectedColor by rememberSaveable { mutableIntStateOf(color) }
    val tileHeight = with(LocalDensity.current) { maxOf(60.dp, 40.dp + MaterialTheme.typography.labelSmall.lineHeight.toDp()) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 12.dp, end = 12.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.med_appearance), style = MaterialTheme.typography.titleLarge)
            Row(
                Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerLow, RoundedCornerShape(13.dp)).padding(8.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically,
            ) {
                FormIcon(Form.OTHER, selectedColor, size = 36, cornerRadius = 10.dp, iconShape = selectedShape)
                Text(name.ifBlank { stringResource(R.string.new_medication) }, style = MaterialTheme.typography.titleMedium,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            if (showShapes) {
                SectionLabel(stringResource(R.string.icon_shape))
                ShapePicker(selectedShape, selectedColor) { selectedShape = it }
            }
            SectionLabel(stringResource(R.string.color))
            MedicationColorPicker(selectedColor) { selectedColor = it }
            Button(onClick = { onApply(selectedShape, selectedColor) }, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.appearance_done))
            }
        }
    }
}

@Composable
private fun ShapePicker(shape: IconShape, color: Int, onShape: (IconShape) -> Unit) {
    val tileHeight = with(LocalDensity.current) { maxOf(60.dp, 40.dp + MaterialTheme.typography.labelSmall.lineHeight.toDp()) }
    val shapeColumns = if (largeText()) 2 else 4
    selectableShapes.chunked(shapeColumns).forEach { shapes ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            shapes.forEach { item ->
                val selected = item == shape
                val tile = RoundedCornerShape(12.dp)
                val label = when (item) {
                    IconShape.SCORED -> R.string.picker_round
                    IconShape.OVAL -> R.string.picker_oval
                    IconShape.DRAGEE -> R.string.picker_dragee
                    IconShape.OTHER -> R.string.picker_other
                    else -> iconLabel(item)
                }
                Column(Modifier.weight(1f).heightIn(min = tileHeight).clip(tile)
                    .background(if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow)
                    .then(if (selected) Modifier.border(1.dp, MaterialTheme.colorScheme.primary, tile) else Modifier)
                    .selectable(selected, role = Role.RadioButton) { onShape(item) }
                    .padding(horizontal = 3.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically)) {
                    FormIcon(Form.OTHER, color, size = 26, cornerRadius = 8.dp, iconShape = item)
                    Text(stringResource(label), style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.Center,
                        softWrap = true)
                }
            }
            repeat(shapeColumns - shapes.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}

@Composable
fun MedicationColorPicker(color: Int, onColor: (Int) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns = if (maxWidth >= LocalForest.current.target * 8) 8 else 4
        Column {
            medicationColorGroups.forEach { (group, colors) ->
                Text(stringResource(group), style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                colors.toList().chunked(columns).forEach { row ->
                    Row(Modifier.fillMaxWidth()) {
                        row.forEach { index ->
                            val selected = color == index
                            val description = stringResource(medicationColorLabel(index))
                            val swatch = medicationColor(index)
                            Box(Modifier.weight(1f).height(LocalForest.current.target).clip(CircleShape)
                                .selectable(selected, role = Role.RadioButton) { onColor(index) }
                                .semantics { contentDescription = description },
                                contentAlignment = Alignment.Center) {
                                if (selected) Box(Modifier.size(43.dp).border(2.dp, MaterialTheme.colorScheme.primary, CircleShape))
                                Box(Modifier.size(34.dp).background(swatch, CircleShape)
                                    .then(if (group == R.string.palette_light && swatch.luminance() >= .65f) {
                                        Modifier.border(1.dp, MaterialTheme.colorScheme.outline, CircleShape)
                                    } else Modifier),
                                    contentAlignment = Alignment.Center) {
                                    if (selected) Icon(Icons.Default.Check, null, Modifier.size(17.dp), tint = medicationColorInk(swatch))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun WeekdaySelector(weekdays: Int, onChange: (Int) -> Unit) {
    val locale = locale()
    val fontScale = androidx.compose.ui.platform.LocalDensity.current.fontScale
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns = if (fontScale <= 1.15f && maxWidth >= LocalForest.current.target * 7 + 24.dp) 7 else if (maxWidth >= 230.dp) 4 else 3
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            DayOfWeek.entries.chunked(columns).forEach { weekRow ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    weekRow.forEach { day ->
                        val mask = 1 shl (day.value - 1)
                        val selected = weekdays and mask != 0
                        val shape = RoundedCornerShape(11.dp)
                        val fullName = day.getDisplayName(TextStyle.FULL_STANDALONE, locale)
                        Box(Modifier.weight(1f).heightIn(min = LocalForest.current.target).clip(shape)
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
