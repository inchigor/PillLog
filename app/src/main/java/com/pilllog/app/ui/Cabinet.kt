package com.pilllog.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.pilllog.app.R
import com.pilllog.app.data.CabinetItem
import com.pilllog.app.data.Form
import com.pilllog.app.data.MAX_DOSAGE_LENGTH
import com.pilllog.app.data.MAX_NAME_LENGTH
import com.pilllog.app.data.MAX_NOTES_LENGTH
import com.pilllog.app.data.MEDICATION_COLOR_COUNT
import com.pilllog.app.data.Medication
import com.pilllog.app.data.defaultIcon
import com.pilllog.app.data.localDateTime
import com.pilllog.app.data.parseQuantity
import com.pilllog.app.data.quantityString
import com.pilllog.app.data.validCabinetItem
import com.pilllog.app.data.validQuantityInput
import java.time.LocalDate
import java.util.UUID

@Composable
fun CabinetScreen(
    items: List<CabinetItem>,
    archived: List<Medication>,
    lastMarks: Map<String, Long>,
    today: LocalDate,
    header: ForestActions,
    onAdd: () -> Unit,
    onOpen: (String) -> Unit,
    onOpenMedication: (String) -> Unit,
    onRestore: (String) -> Unit,
) {
    val paper = LocalForest.current.paper
    ForestList {
        item("cabinet-header") {
            if (paper) PaperCatalogHeader(items.size, header, onAdd, cabinet = true)
            else CatalogHeader(stringResource(R.string.cabinet), items.size, header, onAdd)
        }
        if (!paper) item("cabinet-body") {
            Text(stringResource(R.string.cabinet_body), Modifier.padding(horizontal = 20.dp),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (items.isEmpty() && archived.isEmpty()) item("cabinet-empty") {
            if (paper) PaperEmpty(stringResource(R.string.cabinet_empty), stringResource(R.string.cabinet_empty_body))
            else GroupCard(Modifier.padding(horizontal = LocalForest.current.gutter)) {
                EmptyState(stringResource(R.string.cabinet_empty), stringResource(R.string.cabinet_empty_body),
                    stringResource(R.string.cabinet_add), onAdd)
            }
        }
        items(items, key = { it.id }) { item ->
            CabinetCard(item, today) { onOpen(item.id) }
        }
        if (archived.isNotEmpty()) item("cabinet-archived") {
            SectionLabel(stringResource(R.string.cabinet_archived),
                Modifier.padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 6.dp))
        }
        items(archived, key = { "archived-${it.id}" }) { med ->
            ArchivedMedicationCard(med, lastMarks[med.id], { onOpenMedication(med.id) }) { onRestore(med.id) }
        }
    }
}

/** A medicine kept for its history: finished, but still worth remembering. */
@Composable
private fun ArchivedMedicationCard(med: Medication, lastAt: Long?, onOpen: () -> Unit, onRestore: () -> Unit) {
    val forest = LocalForest.current
    val paper = forest.paper
    Surface(onClick = onOpen, color = forest.cardColor, shape = MaterialTheme.shapes.large,
        border = forest.border, modifier = Modifier.fillMaxWidth().padding(horizontal = forest.gutter)) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (!largeText()) FormIcon(med.form, med.color, if (paper) 46 else 56, 16.dp, iconShape = med.iconShape)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(med.name, style = if (paper) MaterialTheme.typography.headlineSmall
                        else MaterialTheme.typography.titleMedium)
                    Text(
                        if (med.stockEnabled) stringResource(R.string.stock_balance_value,
                            displayAmount(med.form, med.stock)) else stringResource(R.string.stock_off),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(lastAt?.let {
                        val at = localDateTime(it)
                        stringResource(R.string.cabinet_last_taken, localDate(at.toLocalDate()), localTime(at.toLocalTime()))
                    } ?: stringResource(R.string.cabinet_no_intakes),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            TextButton(onClick = onRestore, modifier = Modifier.align(Alignment.End)) {
                Text(stringResource(R.string.cabinet_restore))
            }
        }
    }
}

@Composable
private fun CabinetCard(item: CabinetItem, today: LocalDate, onOpen: () -> Unit) {
    val forest = LocalForest.current
    val soon = forest.paper && item.expiresOn != null && item.expiresOn <= today.toEpochDay() + 30
    Surface(
        onClick = onOpen,
        color = forest.cardColor,
        shape = MaterialTheme.shapes.large,
        border = if (soon) BorderStroke(forest.stroke, forest.colors.primary) else forest.border,
        modifier = Modifier.fillMaxWidth().padding(horizontal = LocalForest.current.gutter),
    ) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (!largeText()) FormIcon(item.form, item.color, if (forest.paper) 46 else 56, 16.dp)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(item.name, style = if (forest.paper) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleMedium)
                    if (item.dosage.isNotBlank()) {
                        Text(item.dosage, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text(
                        if (item.quantity > 0 && forest.paper) stringResource(R.string.stock_balance_value, displayAmount(item.form, item.quantity))
                        else if (item.quantity > 0) displayAmount(item.form, item.quantity)
                        else stringResource(R.string.cabinet_quantity_unknown),
                        style = if (forest.paper) MaterialTheme.typography.bodyLarge else MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            val (label, color) = expiryLabel(item.expiresOn, today)
            if (forest.paper) {
                val date = item.expiresOn?.takeIf { soon && it >= today.toEpochDay() }
                val suffix = if (date == null) "" else (if (largeText()) "\n" else " · ") + localDate(LocalDate.ofEpochDay(date))
                HorizontalDivider(Modifier.padding(vertical = 4.dp), forest.stroke, forest.colors.outlineVariant)
                Text(label + suffix, style = forest.textStyle(16, if (soon) 600 else 400),
                    color = if (soon) forest.colors.primary else color)
            } else Text(label, style = MaterialTheme.typography.labelMedium, color = color)
            if (item.notes.isNotBlank()) {
                Text(item.notes, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (!validCabinetItem(item)) {
                Text(stringResource(R.string.cabinet_needs_edit), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

@Composable
private fun expiryLabel(expiresOn: Long?, today: LocalDate): Pair<String, androidx.compose.ui.graphics.Color> {
    if (expiresOn == null) return stringResource(R.string.cabinet_no_expiry) to MaterialTheme.colorScheme.onSurfaceVariant
    val date = LocalDate.ofEpochDay(expiresOn)
    val days = expiresOn - today.toEpochDay()
    return when {
        days < 0 -> stringResource(R.string.cabinet_expired_on, localDate(date)) to MaterialTheme.colorScheme.error
        days == 0L -> stringResource(R.string.cabinet_expires_today) to warningInk()
        days <= 30L -> pluralStringResource(R.plurals.cabinet_expires_in, days.toInt(), days) to warningInk()
        else -> stringResource(R.string.cabinet_expires_on, localDate(date)) to MaterialTheme.colorScheme.onSurfaceVariant
    }
}

@Composable
fun CabinetEditorScreen(
    item: CabinetItem?,
    today: LocalDate,
    ui: UiActions,
    close: () -> Unit,
    onPromoted: () -> Unit,
) {
    var name by rememberSaveable(item?.id) { mutableStateOf(item?.name.orEmpty()) }
    var form by rememberSaveable(item?.id) { mutableStateOf(item?.form ?: Form.TABLET) }
    var color by rememberSaveable(item?.id) { mutableIntStateOf(item?.color ?: DEFAULT_MEDICATION_COLOR) }
    val paper = LocalForest.current.paper
    var choosingForm by rememberSaveable { mutableStateOf(false) }
    var appearance by rememberSaveable { mutableStateOf(false) }
    var quantity by rememberSaveable(item?.id) {
        mutableStateOf(item?.quantity?.takeIf { it > 0 }?.let(::quantityString).orEmpty())
    }
    var expiresOn by rememberSaveable(item?.id) { mutableStateOf(item?.expiresOn) }
    var notes by rememberSaveable(item?.id) { mutableStateOf(item?.notes.orEmpty()) }
    var dosage by rememberSaveable(item?.id) { mutableStateOf(item?.dosage.orEmpty()) }
    var pickingDate by rememberSaveable { mutableStateOf(false) }
    var deleteDialog by rememberSaveable { mutableStateOf(false) }
    var promoteDialog by rememberSaveable { mutableStateOf(false) }
    val parsedQuantity = if (quantity.isBlank()) 0L else parseQuantity(quantity)
    val trimmedName = name.trim()
    val trimmedDosage = dosage.trim()
    val trimmedNotes = notes.trim()
    val nameTooLong = trimmedName.length > MAX_NAME_LENGTH
    val dosageTooLong = trimmedDosage.length > MAX_DOSAGE_LENGTH
    val notesTooLong = trimmedNotes.length > MAX_NOTES_LENGTH
    val valid = trimmedName.isNotBlank() && !nameTooLong && !dosageTooLong && !notesTooLong &&
        color in 0 until MEDICATION_COLOR_COUNT && (quantity.isBlank() || parsedQuantity != null)
    val promoteNotes = listOf(trimmedDosage, trimmedNotes).filter { it.isNotEmpty() }.joinToString("\n")
    val promotable = valid && promoteNotes.length <= MAX_NOTES_LENGTH

    fun save() {
        val amount = parsedQuantity ?: return
        val now = System.currentTimeMillis()
        val value = item?.copy(
            name = trimmedName, form = form, color = color, quantity = amount, expiresOn = expiresOn,
            notes = trimmedNotes, dosage = trimmedDosage,
            expiryNotifiedOn = if (expiresOn != item.expiresOn) null else item.expiryNotifiedOn,
        ) ?: CabinetItem(
            id = UUID.randomUUID().toString(), name = trimmedName, form = form,
            color = color, quantity = amount, expiresOn = expiresOn,
            notes = trimmedNotes, dosage = trimmedDosage, createdAt = now,
        )
        ui.update(R.string.cabinet_saved) {
            ui.repo.saveCabinetItem(value)
            close()
        }
    }

    fun promote() {
        val current = item ?: return
        val amount = parsedQuantity ?: return
        if (!promotable) return
        val medication = Medication(
            id = UUID.randomUUID().toString(), name = trimmedName, form = form, color = color,
            notes = promoteNotes, stockEnabled = amount > 0, stock = 0,
        )
        ui.update(R.string.cabinet_promoted) {
            ui.repo.saveMedication(medication, schedule = null, openingStock = amount.takeIf { it > 0 })
            ui.repo.deleteCabinetItem(current.id)
            onPromoted()
        }
    }

    Column(
        Modifier.fillMaxSize().then(if (paper) Modifier.imePadding() else Modifier).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        SectionLabel(stringResource(R.string.cabinet_main), Modifier.padding(start = 4.dp))
        GroupCard {
            Column(Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                MedicationField(name, { name = it }, R.string.cabinet_name, required = true)
                if (trimmedName.isBlank()) Text(stringResource(R.string.name_required), color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall)
                else if (nameTooLong) Text(stringResource(R.string.field_too_long, MAX_NAME_LENGTH),
                    color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                MedicationField(dosage, { dosage = it }, R.string.cabinet_dosage,
                    helper = R.string.cabinet_dosage_help)
                if (dosageTooLong) Text(stringResource(R.string.field_too_long, MAX_DOSAGE_LENGTH),
                    color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                if (paper) {
                    PaperPickerField(stringResource(R.string.cabinet_form), stringResource(formLabel(form)), form, color) {
                        choosingForm = true
                    }
                    PaperPickerField(stringResource(R.string.med_appearance), stringResource(medicationColorLabel(color)),
                        form, color) { appearance = true }
                } else {
                    Text(stringResource(R.string.cabinet_form), style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    FlowRowCompat {
                        Form.entries.forEach { candidate ->
                            FilterChip(
                                selected = form == candidate,
                                onClick = { form = candidate },
                                label = { Text(stringResource(formLabel(candidate))) },
                            )
                        }
                    }
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { appearance = true },
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        FormIcon(form, color, 36, cornerRadius = 11.dp, iconShape = form.defaultIcon)
                        Text(stringResource(R.string.med_appearance), Modifier.weight(1f),
                            style = MaterialTheme.typography.bodyLarge)
                        Text(stringResource(medicationColorLabel(color)),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                MedicationField(
                    quantity,
                    { value -> if (validQuantityInput(value)) quantity = value },
                    R.string.cabinet_quantity,
                    helper = R.string.cabinet_quantity_help,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    suffix = formUnit(form, parsedQuantity?.takeIf { it > 0 } ?: 1_000_000L),
                )
                if (quantity.isNotBlank() && parsedQuantity == null) {
                    Text(stringResource(R.string.invalid_quantity), color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall)
                } else if (quantity == "0" || quantity == "0.0") {
                    Text(stringResource(R.string.cabinet_quantity_unknown), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }

        SectionLabel(stringResource(R.string.cabinet_expiry), Modifier.padding(start = 4.dp))
        GroupCard {
            SettingRow(
                stringResource(R.string.cabinet_expiry),
                expiresOn?.let { localDate(LocalDate.ofEpochDay(it)) } ?: stringResource(R.string.cabinet_no_expiry),
            ) { pickingDate = true }
            if (expiresOn != null) {
                RowDivider()
                TextButton(onClick = { expiresOn = null }, modifier = Modifier.padding(horizontal = 10.dp)) {
                    Text(stringResource(R.string.cabinet_clear_expiry))
                }
            }
        }

        SectionLabel(stringResource(R.string.notes), Modifier.padding(start = 4.dp))
        GroupCard {
            Column(Modifier.padding(15.dp)) {
                MedicationField(notes, { notes = it }, R.string.cabinet_notes, minLines = 3, maxLines = 5)
                if (notesTooLong) Text(stringResource(R.string.field_too_long, MAX_NOTES_LENGTH),
                    color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
        }

        MainAction(onClick = ::save, enabled = valid, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.save))
        }
        if (item != null) {
            if (valid && !promotable) Text(stringResource(R.string.cabinet_promote_notes_too_long, MAX_NOTES_LENGTH),
                Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error)
            SecondaryAction(onClick = { promoteDialog = true }, enabled = promotable,
                modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.cabinet_promote))
            }
            TextButton(onClick = { deleteDialog = true }, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.delete_medication_action), color = MaterialTheme.colorScheme.error)
            }
        }
    }

    if (choosingForm) ChoiceDialog(stringResource(R.string.cabinet_form), Form.entries, form,
        { stringResource(formLabel(it)) }, { choosingForm = false }) { form = it }
    if (pickingDate) {
        val initial = expiresOn?.let(LocalDate::ofEpochDay) ?: today
        ScheduleDatePicker(initial, onDismiss = { pickingDate = false }) {
            expiresOn = it.toEpochDay()
            pickingDate = false
        }
    }
    if (appearance) MedicationAppearanceSheet(name, form.defaultIcon, color, { appearance = false },
        onApply = { _, picked -> color = picked; appearance = false }, showShapes = false)
    if (deleteDialog && item != null) {
        PillAlertDialog(
            onDismissRequest = { deleteDialog = false },
            title = { Text(stringResource(R.string.cabinet_delete_title)) },
            text = { Text(stringResource(R.string.cabinet_delete_body, item.name)) },
            confirmButton = {
                DialogAction(destructive = true, onClick = {
                    deleteDialog = false
                    ui.update(R.string.cabinet_deleted) {
                        ui.repo.deleteCabinetItem(item.id)
                        close()
                    }
                }) { Text(stringResource(R.string.delete_medication_action), color = if (LocalForest.current.paper) MaterialTheme.colorScheme.onError else MaterialTheme.colorScheme.error) }
            },
            dismissButton = { DialogAction(primary = false, onClick = { deleteDialog = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    if (promoteDialog && item != null) {
        PillAlertDialog(
            onDismissRequest = { promoteDialog = false },
            title = { Text(stringResource(R.string.cabinet_promote_title)) },
            text = { Text(stringResource(R.string.cabinet_promote_body, item.name)) },
            confirmButton = {
                DialogAction(onClick = { promoteDialog = false; promote() }) {
                    Text(stringResource(R.string.cabinet_promote_confirm))
                }
            },
            dismissButton = { DialogAction(primary = false, onClick = { promoteDialog = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

