package com.pilllog.app.ui

import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.pilllog.app.R
import com.pilllog.app.data.Medication
import kotlinx.coroutines.delay
import kotlin.math.abs

@Composable
fun MedicationOrderScreen(meds: List<Medication>, ui: UiActions, close: () -> Unit) {
    var order by rememberSaveable(stateSaver = listSaver<List<String>, String>({ it }, { it.toList() })) {
        mutableStateOf(meds.map { it.id })
    }
    val byId = meds.associateBy { it.id }
    val list = rememberLazyListState()
    var dragging by remember { mutableStateOf<String?>(null) }
    var startingOffset by remember { mutableFloatStateOf(0f) }
    var distance by remember { mutableFloatStateOf(0f) }
    var saving by remember { mutableStateOf(false) }

    fun move(from: Int, to: Int) {
        if (from != to && from in order.indices && to in order.indices) {
            order = order.toMutableList().apply { add(to, removeAt(from)) }
        }
    }

    fun moveDragged(id: String) {
        val visible = list.layoutInfo.visibleItemsInfo
        val current = visible.firstOrNull { it.key == id } ?: return
        val center = startingOffset + distance + current.size / 2f
        val closest = visible.minByOrNull { abs(it.offset + it.size / 2f - center) } ?: return
        if (closest.key != id) move(order.indexOf(id), order.indexOf(closest.key))
    }

    val onDrag by rememberUpdatedState<(String, Float) -> Unit> { id, delta ->
        distance += delta
        moveDragged(id)
    }
    LaunchedEffect(dragging) {
        val id = dragging ?: return@LaunchedEffect
        while (true) {
            delay(16)
            val viewport = list.layoutInfo
            val top = startingOffset + distance
            val size = viewport.visibleItemsInfo.firstOrNull { it.key == id }?.size ?: continue
            val overshoot = when {
                top < viewport.viewportStartOffset -> top - viewport.viewportStartOffset
                top + size > viewport.viewportEndOffset -> top + size - viewport.viewportEndOffset
                else -> 0f
            }
            if (abs(overshoot) > 1f) {
                list.scrollBy((overshoot / 5).coerceIn(-22f, 22f))
                moveDragged(id)
            }
        }
    }

    val motion = animationsEnabled()
    val shape = MaterialTheme.shapes.large
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(stringResource(R.string.medication_order_help), style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        LazyColumn(Modifier.weight(1f), state = list, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            itemsIndexed(order, key = { _, id -> id }) { index, id ->
                val med = byId[id] ?: return@itemsIndexed
                val dragged = dragging == id
                val modifier = if (dragged) Modifier.zIndex(1f).graphicsLayer {
                    val after = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == id }?.offset?.toFloat() ?: startingOffset
                    translationY = startingOffset + distance - after
                    shadowElevation = 3.dp.toPx()
                    this.shape = shape
                } else if (motion) Modifier.animateItem() else Modifier
                GroupCard(modifier) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(LocalForest.current.target).pointerInput(id, saving) {
                            if (!saving) detectVerticalDragGestures(
                                onDragStart = {
                                    startingOffset = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == id }?.offset?.toFloat() ?: 0f
                                    distance = 0f
                                    dragging = id
                                },
                                onDragCancel = { dragging = null },
                                onDragEnd = { dragging = null },
                            ) { change, amount -> change.consume(); onDrag(id, amount) }
                        }, contentAlignment = Alignment.Center) {
                            Icon(painterResource(R.drawable.ic_reorder), null, Modifier.size(20.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text(med.name, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                        IconButton(onClick = { move(index, index - 1) }, enabled = index > 0 && !saving) {
                            Icon(Icons.Default.KeyboardArrowUp, stringResource(R.string.move_medication_up, med.name))
                        }
                        IconButton(onClick = { move(index, index + 1) }, enabled = index < order.lastIndex && !saving) {
                            Icon(Icons.Default.KeyboardArrowDown, stringResource(R.string.move_medication_down, med.name))
                        }
                    }
                }
            }
        }
        MainAction(enabled = dragging == null && !saving, modifier = Modifier.align(Alignment.End), onClick = {
            saving = true
            ui.update {
                try {
                    ui.repo.saveMedicationOrder(order)
                    close()
                } finally {
                    saving = false
                }
            }
        }) { Text(stringResource(R.string.save)) }
    }
}
