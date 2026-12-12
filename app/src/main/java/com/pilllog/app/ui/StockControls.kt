package com.pilllog.app.ui

import android.content.res.Resources
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.pilllog.app.R
import com.pilllog.app.data.PACKAGE_SIZES
import com.pilllog.app.data.Form
import com.pilllog.app.data.Medication
import com.pilllog.app.data.isLowStock
import com.pilllog.app.data.StockKind
import com.pilllog.app.data.parseQuantity

@Composable
fun stockAmount(form: Form, quantity: Long): String = LocalResources.current.stockAmount(form, quantity)

internal fun Resources.stockAmount(form: Form, quantity: Long): String {
    val russian = configuration.locales[0].language == "ru"
    val value = formattedQuantity(quantity, configuration.locales[0])
    val whole = kotlin.math.abs(quantity / 1_000_000L)
    val fractional = quantity % 1_000_000L != 0L
    val count = when {
        fractional -> 2
        russian -> (whole % 100).toInt()
        whole == 1L -> 1
        else -> 2
    }
    return when (form) {
        Form.TABLET -> getString(R.string.stock_unit_tablets, value)
        Form.CAPSULE -> getString(R.string.stock_unit_capsules, value)
        Form.DROPS -> if (fractional) getString(R.string.stock_fractional_drops, value)
            else getQuantityString(R.plurals.stock_unit_drops, count, value)
        Form.SPRAY, Form.INJECTION -> if (fractional) getString(R.string.stock_fractional_doses, value)
            else getQuantityString(R.plurals.stock_unit_doses, count, value)
        Form.MILLILITER -> getString(R.string.stock_unit_ml, value)
        Form.SACHET -> getString(R.string.stock_unit_sachet, value)
        Form.GRAM -> getString(R.string.stock_unit_gram, value)
        Form.OTHER -> value
    }
}

@Composable
fun formUnit(form: Form, quantity: Long): String? {
    val value = formattedQuantity(quantity)
    val amount = stockAmount(form, quantity)
    return amount.removePrefix(value).trim().takeIf { it.isNotEmpty() && it != amount }
}

@Composable
fun StockBadge(med: Medication) {
    val low = med.isLowStock
    val label = stringResource(if (low) R.string.today_stock_low else R.string.today_stock, stockAmount(med.form, med.stock))
    Surface(
        shape = RoundedCornerShape(7.dp),
        color = if (low) warningInk().copy(alpha = .10f) else MaterialTheme.colorScheme.surfaceContainer,
        contentColor = if (low) warningInk() else MaterialTheme.colorScheme.onSurfaceVariant,
    ) {
        Text(label, Modifier.padding(horizontal = 6.dp, vertical = 2.dp), style = MaterialTheme.typography.labelMedium)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StockRefillSheet(med: Medication, ui: UiActions, onDismiss: () -> Unit) {
    var amount by rememberSaveable(med.id) { mutableStateOf(med.lastPackageSize?.toString().orEmpty()) }
    var selectedPackage by rememberSaveable(med.id) { mutableStateOf(med.lastPackageSize) }
    var saving by remember { mutableStateOf(false) }
    val increment = parseQuantity(amount)?.takeIf { it > 0 }
    val preview = increment?.let { runCatching { Math.addExact(med.stock, it) }.getOrNull() }
    ModalBottomSheet(
        onDismissRequest = { if (!saving) onDismiss() },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState())
            .padding(start = 20.dp, end = 20.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(stringResource(R.string.stock_add), style = MaterialTheme.typography.titleLarge)
            SectionLabel(med.name)
            StockBadge(med)
            SectionLabel(stringResource(R.string.package_size))
            FlowRowCompat {
                PACKAGE_SIZES.forEach { size ->
                    FilterChip(selected = selectedPackage == size, onClick = { selectedPackage = size; amount = size.toString() },
                        label = { Text(stockAmount(med.form, requireNotNull(parseQuantity(size.toString())))) })
                }
            }
            QuantityField(amount, { amount = it; selectedPackage = null }, R.string.refill_amount)
            Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, shape = RoundedCornerShape(13.dp)) {
                Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    SectionLabel(stringResource(R.string.stock_after_refill))
                    Text(preview?.let { stockAmount(med.form, it) } ?: "—", style = MaterialTheme.typography.titleMedium)
                }
            }
            Button(
                enabled = preview != null && !saving, modifier = Modifier.fillMaxWidth(),
                onClick = {
                    if (!saving && increment != null) {
                        val packageSize = selectedPackage
                        saving = true
                        ui.update(R.string.saved) {
                            try {
                                ui.repo.changeStock(med.id, StockKind.ADD, increment, packageSize)
                                onDismiss()
                            } finally {
                                saving = false
                            }
                        }
                    }
                },
            ) { Text(stringResource(R.string.stock_add)) }
        }
    }
}
