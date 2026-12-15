package com.pilllog.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.pilllog.app.R
import com.pilllog.app.data.Event

internal class IntakeConfirmation(val events: List<Event>, val commit: () -> Unit)

@Composable
fun IntakeConfirmationSheet(events: List<Event>, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    PillSheet(R.string.intake_review_title, onDismiss, cancel = R.string.intake_review_no) {
        Text(stringResource(R.string.intake_review_body), style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        events.forEach { event ->
            GroupCard {
                Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (!largeText()) FormIcon(event.form, event.color, size = 44, iconShape = event.iconShape)
                    Column(Modifier.weight(1f)) {
                        Text(event.name, style = MaterialTheme.typography.titleMedium)
                        Text(displayAmount(event.form, event.quantity), style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(localTime(event.dateTime.toLocalTime()), style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        }
        FlowRowCompat {
            MainAction(onClick = onConfirm) { Text(stringResource(R.string.intake_review_yes)) }
            if (!LocalForest.current.paper) TextButton(onClick = onDismiss) { Text(stringResource(R.string.intake_review_no)) }
        }
    }
}
