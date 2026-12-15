package com.pilllog.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.pilllog.app.R
import com.pilllog.app.data.*
import java.time.LocalDate

@Composable
internal fun PaperCatalogHeader(
    count: Int, actions: ForestActions, add: () -> Unit, order: (() -> Unit)? = null,
    alphabetical: Boolean = false, cabinet: Boolean = false,
) {
    val paper = LocalForest.current
    val colors = paper.colors
    Column {
        ForestTitle(stringResource(if (cabinet) R.string.cabinet else R.string.medications), actions,
            page = if (cabinet) "04" else "03")
        Column(Modifier.padding(horizontal = paper.gutter)) {
            HorizontalDivider(Modifier.padding(top = 13.dp), paper.stroke, colors.onBackground)
            if (count > 0 || !cabinet) {
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    val countStyle = paper.textStyle(if (largeText()) 38 else 56, 500, FontFamily.Serif)
                    val art = count > 0 && !largeText() && maxWidth - textWidth("$count", countStyle) >= 300.dp
                    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        Text("$count", style = countStyle, color = colors.primary)
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(stringResource(if (cabinet) R.string.in_cabinet else R.string.in_catalog),
                                style = paper.textStyle(19, 500, FontFamily.Serif))
                            if (cabinet || alphabetical && count > 1) Text(
                                stringResource(if (cabinet) R.string.by_expiry else R.string.history_sort_alpha),
                                style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                        }
                        if (art) Botanical(Modifier.size(110.dp, 90.dp), .7f)
                    }
                }
                HorizontalDivider(thickness = paper.stroke, color = colors.onBackground)
            }
            Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PaperButton(add, Modifier.weight(1f)) {
                    Text(stringResource(if (cabinet) R.string.cabinet_add else R.string.add_first))
                }
                if (order != null) IconButton(order, Modifier.size(paper.target)) {
                    Icon(painterResource(R.drawable.ic_medication_sort), stringResource(R.string.medication_order),
                        tint = colors.primary)
                }
            }
        }
    }
}

@Composable
internal fun PaperMedicationCard(
    med: Medication, schedule: Schedule?, status: String?, forecast: StockForecast?, modifier: Modifier,
    pausedUntil: LocalDate?, refill: (() -> Unit)?, expanded: Boolean,
    toggle: (() -> Unit)?, onOpen: () -> Unit,
) {
    val paper = LocalForest.current
    val colors = paper.colors
    val visibility = remember { BringIntoViewRequester() }
    var wasExpanded by remember { mutableStateOf(expanded) }
    LaunchedEffect(expanded) {
        if (expanded && !wasExpanded) visibility.bringIntoView()
        wasExpanded = expanded
    }
    val description = stringResource(if (expanded) R.string.section_expanded else R.string.section_collapsed)
    Surface(modifier.fillMaxWidth().bringIntoViewRequester(visibility), shape = MaterialTheme.shapes.large,
        color = if (expanded) colors.surface else paper.cardColor,
        border = if (expanded) BorderStroke(paper.stroke, colors.primary) else paper.border) {
        Column {
            BoxWithConstraints(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = toggle ?: onOpen)
                .semantics { if (toggle != null) stateDescription = description }.padding(horizontal = 14.dp, vertical = 12.dp)) {
                val times = if (toggle != null && schedule != null) scheduleTimeLabels(schedule) else emptyList()
                val compact = largeText() || maxWidth < 300.dp
                val timeStyle = paper.textStyle(15, 600, FontFamily.Monospace)
                val widest = times.maxOfOrNull { textWidth(it, timeStyle) } ?: 0.dp
                val below = compact && widest + 196.dp > maxWidth
                Row(Modifier.heightIn(min = 60.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (!compact) FormIcon(med.form, med.color, 46, iconShape = med.iconShape)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(med.name, style = paper.textStyle(if (compact) 21 else 23, 500, FontFamily.Serif))
                        val balance = if (med.stockEnabled) stringResource(
                            if (med.isLowStock) R.string.today_stock_low else R.string.stock_balance_value,
                            stockAmount(med.form, med.stock)) else stringResource(formLabel(med.form))
                        Text(balance, color = if (med.isLowStock) warningInk() else colors.onSurfaceVariant)
                        if (toggle == null && schedule != null) Text(scheduleDose(schedule))
                        if (pausedUntil != null) PauseStatus(pausedUntil)
                        else if (status != null) Text(status, color = colors.primary)
                        if (below) PaperTimeList(times)
                    }
                    // Every time keeps its column on the right, so a second time does not leave a hole.
                    if (!below && times.isNotEmpty()) Column(horizontalAlignment = Alignment.End) {
                        times.forEach { PaperTime(it) }
                    }
                    if (refill != null && toggle == null) IconButton(refill) {
                        Icon(Icons.Default.Add, stringResource(R.string.stock_refill_named, med.name))
                    }
                    Icon(when {
                        toggle == null -> Icons.AutoMirrored.Filled.KeyboardArrowRight
                        expanded -> Icons.Default.KeyboardArrowUp
                        else -> Icons.Default.KeyboardArrowDown
                    }, null, Modifier.size(20.dp), colors.onSurfaceVariant)
                }
            }
            if (expanded) Column(Modifier.padding(horizontal = 14.dp).padding(bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                HorizontalDivider(thickness = paper.stroke, color = colors.outlineVariant)
                if (schedule != null) {
                    if (schedule.dosage.isNotBlank()) Text(schedule.dosage)
                    Text(stringResource(R.string.catalog_scheduled) + " · " + scheduleDose(schedule))
                    Text(scheduleDays(schedule), style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                    courseSummary(schedule)?.let { Text(it, color = colors.onSurfaceVariant) }
                }
                if (forecast != null) Text(forecastLabel(forecast, med.form), color = colors.onSurfaceVariant)
                PaperButton(onOpen, primary = false) { Text(stringResource(R.string.medication_info)) }
                if (refill != null) PaperButton(refill, primary = false) { Text(stringResource(R.string.stock_add)) }
            }
        }
    }
}
