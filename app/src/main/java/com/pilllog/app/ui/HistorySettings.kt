package com.pilllog.app.ui

import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.scrollBy
import kotlinx.coroutines.delay
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.pilllog.app.R
import com.pilllog.app.data.*
import kotlinx.serialization.json.Json
import java.time.LocalDate
import kotlin.math.abs

@Composable
fun HistorySettingsScreen(
    ui: UiActions, meds: List<Medication>, schedules: Map<String, Schedule>,
    initial: HistoryPreferences, today: LocalDate, close: () -> Unit,
) {
    var storedDraft by rememberSaveable { mutableStateOf(Json.encodeToString(initial)) }
    val draft = remember(storedDraft) { Json.decodeFromString<HistoryPreferences>(storedDraft) }
    fun change(value: HistoryPreferences) { storedDraft = Json.encodeToString(value) }
    val rows = calendarRows(ui, today.minusDays(6), today)
    val activity = remember(rows) { rows.values.flatten().filter { it.mark != null }.groupingBy { it.event.medicationId }.eachCount() }
    val ordered = draft.ordered(meds, activity, locale())
    val (visible, hidden) = ordered.partition { draft.shows(it, schedules[it.id], today.toEpochDay()) }
    val list = rememberLazyListState()
    var sorting by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var dragged by remember { mutableStateOf<String?>(null) }
    var origin by remember { mutableFloatStateOf(0f) }
    var displacement by remember { mutableFloatStateOf(0f) }

    fun move(id: String, other: String): Boolean {
        val ids = visible.map { it.id }.toMutableList()
        val from = ids.indexOf(id)
        val to = ids.indexOf(other)
        if (from < 0 || to < 0 || from == to || saving) return false
        ids.add(to, ids.removeAt(from))
        change(draft.copy(order = ids + ordered.map { it.id }.filterNot(ids::contains)))
        return true
    }

    val drag by rememberUpdatedState<(String, Float) -> Unit> { id, distance ->
        displacement += distance
        val positions = list.layoutInfo.visibleItemsInfo
        val source = positions.firstOrNull { it.key == id }
        if (source != null) {
            val center = origin + displacement + source.size / 2f
            positions.filter { row -> visible.any { it.id == row.key } }
                .minByOrNull { abs(it.offset + it.size / 2f - center) }
                ?.let { move(id, it.key.toString()) }
        }
    }
    LaunchedEffect(dragged) {
        val id = dragged ?: return@LaunchedEffect
        while (true) {
            delay(16)
            val viewport = list.layoutInfo
            val height = viewport.visibleItemsInfo.firstOrNull { it.key == id }?.size ?: continue
            val top = origin + displacement
            val overshoot = when {
                top < viewport.viewportStartOffset -> top - viewport.viewportStartOffset
                top + height > viewport.viewportEndOffset -> top + height - viewport.viewportEndOffset
                else -> 0f
            }
            if (abs(overshoot) > 1f && list.scrollBy((overshoot / 5).coerceIn(-22f, 22f)) != 0f) drag(id, 0f)
        }
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        LazyColumn(Modifier.weight(1f), state = list, verticalArrangement = Arrangement.spacedBy(6.dp),
            contentPadding = PaddingValues(vertical = 8.dp)) {
            item("sort") {
                GroupCard { SettingRow(stringResource(R.string.history_sort), stringResource(draft.sort.label)) { sorting = true } }
            }
            item("visible") { SectionLabel(stringResource(R.string.history_visible), Modifier.padding(4.dp)) }
            if (visible.isEmpty()) item("no-visible") { GroupCard { EmptyState(stringResource(R.string.history_no_cards)) } }
            items(visible, key = { it.id }) { med ->
                val modifier = if (dragged == med.id) Modifier.zIndex(1f).graphicsLayer {
                    val current = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == med.id }?.offset?.toFloat() ?: origin
                    translationY = origin + displacement - current
                    shadowElevation = 3.dp.toPx()
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp)
                } else Modifier.animateItem()
                GroupCard(modifier) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = {
                            change(draft.copy(hidden = draft.hidden + med.id, restored = draft.restored - med.id))
                        }, enabled = !saving && dragged == null) {
                            Icon(Icons.Default.Close, stringResource(R.string.history_hide, med.name))
                        }
                        HistorySettingsName(med, Modifier.weight(1f))
                        if (draft.sort == HistorySort.MANUAL) {
                            val up = stringResource(R.string.move_medication_up, med.name)
                            val down = stringResource(R.string.move_medication_down, med.name)
                            val index = visible.indexOf(med)
                            Box(Modifier.size(48.dp).semantics {
                                customActions = buildList {
                                    visible.getOrNull(index - 1)?.let { previous -> add(CustomAccessibilityAction(up) { move(med.id, previous.id) }) }
                                    visible.getOrNull(index + 1)?.let { next -> add(CustomAccessibilityAction(down) { move(med.id, next.id) }) }
                                }
                            }.pointerInput(med.id, saving) {
                                if (!saving) detectVerticalDragGestures(
                                    onDragStart = {
                                        origin = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == med.id }?.offset?.toFloat() ?: 0f
                                        displacement = 0f
                                        dragged = med.id
                                    },
                                    onDragEnd = { dragged = null }, onDragCancel = { dragged = null },
                                ) { event, distance -> event.consume(); drag(med.id, distance) }
                            }, contentAlignment = Alignment.Center) {
                                Icon(painterResource(R.drawable.ic_reorder), null, Modifier.size(20.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
            item("hidden") { SectionLabel(stringResource(R.string.history_hidden), Modifier.padding(4.dp)) }
            if (hidden.isEmpty()) item("no-hidden") {
                Text(stringResource(R.string.history_no_hidden), Modifier.padding(horizontal = 4.dp),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            items(hidden, key = { it.id }) { med ->
                GroupCard(Modifier.animateItem()) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = {
                            change(draft.copy(hidden = draft.hidden - med.id, restored = draft.restored + med.id))
                        }, enabled = !saving && dragged == null) {
                            Icon(Icons.Default.Add, stringResource(R.string.history_restore, med.name))
                        }
                        HistorySettingsName(med, Modifier.weight(1f).padding(end = 10.dp))
                    }
                }
            }
            item("options") {
                SectionLabel(stringResource(R.string.history_card_options), Modifier.padding(4.dp))
                GroupCard {
                    ToggleRow(stringResource(R.string.history_show_archived), draft.archived) { change(draft.copy(archived = it)) }
                    RowDivider()
                    ToggleRow(stringResource(R.string.history_show_paused), draft.paused) { change(draft.copy(paused = it)) }
                    RowDivider()
                    ToggleRow(stringResource(R.string.history_show_finished), draft.finished) { change(draft.copy(finished = it)) }
                    RowDivider()
                    ToggleRow(stringResource(R.string.history_show_dose), draft.dose) { change(draft.copy(dose = it)) }
                    RowDivider()
                    ToggleRow(stringResource(R.string.history_show_notes), draft.notes) { change(draft.copy(notes = it)) }
                }
                Text(stringResource(R.string.history_visibility_help), Modifier.padding(4.dp),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Button(enabled = !saving && dragged == null, modifier = Modifier.align(Alignment.End).padding(vertical = 6.dp), onClick = {
            saving = true
            ui.update {
                try {
                    ui.app.saveHistoryPreferences(draft)
                    close()
                } finally {
                    saving = false
                }
            }
        }) { Text(stringResource(R.string.save)) }
    }
    if (sorting) ChoiceDialog(stringResource(R.string.history_sort), HistorySort.entries, draft.sort,
        { stringResource(it.label) }, { sorting = false }) { change(draft.copy(sort = it)) }
}

@Composable
private fun HistorySettingsName(med: Medication, modifier: Modifier) {
    Row(modifier.padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FormIcon(med.form, med.color, 28, iconShape = med.iconShape)
        Text(med.name, style = MaterialTheme.typography.titleSmall)
    }
}

private val HistorySort.label get() = when (this) {
    HistorySort.MANUAL -> R.string.history_sort_manual
    HistorySort.ALPHABETICAL -> R.string.history_sort_alpha
    HistorySort.ACTIVITY -> R.string.history_sort_activity
}
