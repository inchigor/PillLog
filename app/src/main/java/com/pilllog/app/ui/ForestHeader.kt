package com.pilllog.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.pilllog.app.R

class ForestActions(val settings: () -> Unit, val toggleTheme: () -> Unit)

@Composable
internal fun largeText() = LocalDensity.current.fontScale > 1.25f

/** The first item draws behind the system bar. Protect its icons as the landscape scrolls away. */
@Composable
internal fun ForestList(
    state: LazyListState = rememberLazyListState(), spacing: Dp = 12.dp, snowBurstMs: Long = -1L,
    content: LazyListScope.() -> Unit,
) {
    val inset = WindowInsets.statusBars.getTop(LocalDensity.current).toFloat()
    val background = MaterialTheme.colorScheme.background
    val snow = if (snowBurstMs >= 0L) Modifier.snowfall(snowBurstMs) else Modifier
    LazyColumn(
        modifier = Modifier.fillMaxSize().then(snow).drawWithContent {
            drawContent()
            if (inset > 0f) {
                val opacity = if (state.firstVisibleItemIndex > 0) 1f
                    else (state.firstVisibleItemScrollOffset / inset).coerceIn(0f, 1f)
                drawRect(background, size = Size(size.width, inset), alpha = opacity)
            }
        },
        state = state, contentPadding = PaddingValues(bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(spacing), content = content,
    )
}

@Composable
internal fun ForestTitle(
    title: String, actions: ForestActions, subtitle: String? = null, onToday: (() -> Unit)? = null,
) {
    val forest = LocalForest.current
    val colors = MaterialTheme.colorScheme
    BoxWithConstraints(Modifier.fillMaxWidth().statusBarsPadding().padding(start = 22.dp, end = 12.dp, top = 12.dp)) {
        val tight = largeText() || maxWidth < 345.dp || onToday != null && maxWidth < 380.dp
        val separate = maxWidth < 300.dp || largeText() && (onToday != null || subtitle == null)
        val heading: @Composable (Modifier) -> Unit = { modifier ->
            Column(modifier) {
                Text(title, Modifier.semantics { heading() }, color = colors.onBackground,
                    style = if (tight) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.headlineLarge)
                if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodyMedium,
                    color = colors.onBackground, fontWeight = if (forest.bold) FontWeight.Bold else FontWeight.Medium)
            }
        }
        Column {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                if (separate) Spacer(Modifier.weight(1f)) else heading(Modifier.weight(1f))
                if (onToday != null) IconButton(onToday, Modifier.size(forest.target)) {
                    Icon(Icons.Default.DateRange, stringResource(R.string.return_to_today), tint = colors.onBackground)
                }
                IconButton(actions.settings, Modifier.size(forest.target)) {
                    Icon(Icons.Default.Settings, stringResource(R.string.settings), tint = colors.onBackground)
                }
                IconButton(actions.toggleTheme, Modifier.size(forest.target).background(colors.surface.copy(.92f), CircleShape)) {
                    SunMoon(forest.dark, colors.onSurface, stringResource(if (forest.dark) R.string.theme_light else R.string.theme_dark))
                }
            }
            if (separate) heading(Modifier.fillMaxWidth())
        }
    }
}

@Composable
internal fun CatalogHeader(title: String, count: Int, actions: ForestActions, onAdd: () -> Unit, onOrder: (() -> Unit)? = null) {
    val forest = LocalForest.current
    Box(Modifier.fillMaxWidth()) {
        if (!largeText()) ForestBackdrop(Modifier.matchParentSize(), tall = false)
        Column {
            ForestTitle(title, actions)
            Box(Modifier.fillMaxWidth().heightIn(min = if (largeText()) 72.dp else 152.dp)
                .padding(horizontal = 20.dp, vertical = 16.dp), contentAlignment = Alignment.BottomStart) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.weight(1f)) {
                        Text(pluralStringResource(R.plurals.catalog_count, count, count),
                            Modifier.background(forest.shadow.copy(.94f), RoundedCornerShape(22.dp))
                                .padding(horizontal = 15.dp, vertical = 8.dp),
                            color = Color.White, style = MaterialTheme.typography.titleSmall)
                    }
                    if (onOrder != null) FilledTonalIconButton(onOrder, Modifier.size(forest.target)) {
                        Icon(painterResource(R.drawable.ic_medication_sort), stringResource(R.string.medication_order))
                    }
                    FilledTonalIconButton(onAdd, Modifier.size(forest.target)) {
                        Icon(Icons.Default.Add, stringResource(R.string.add))
                    }
                }
            }
        }
    }
}

@Composable
internal fun ForestNavigation(section: String, select: (String) -> Unit) {
    val tabs = listOf(
        "today" to R.string.today, "history" to R.string.history,
        "medications" to R.string.medications, "cabinet" to R.string.cabinet,
    )
    val colors = MaterialTheme.colorScheme
    val forest = LocalForest.current
    BoxWithConstraints(Modifier.fillMaxWidth().navigationBarsPadding().background(colors.surface)) {
        val stacked = (largeText() || maxWidth < 370.dp) && maxHeight > 420.dp
        val iconsOnly = !stacked && (largeText() || maxHeight <= 360.dp)
        Column(Modifier.selectableGroup()) {
            HorizontalDivider(thickness = forest.stroke, color = colors.outlineVariant)
            Column(Modifier.padding(horizontal = 4.dp, vertical = if (stacked || iconsOnly) 4.dp else 7.dp)) {
                tabs.chunked(if (stacked) 2 else 4).forEach { group ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        group.forEach { (target, resource) ->
                            val active = section == target
                            val text = stringResource(resource)
                            val color = if (active) colors.primary else colors.onSurfaceVariant
                            Column(Modifier.weight(1f).clip(RoundedCornerShape(24.dp))
                                .background(if (stacked && active) colors.primary else Color.Transparent)
                                .selectable(active, role = Role.Tab) { select(target) }
                                .heightIn(min = if (iconsOnly) forest.target else 56.dp).padding(vertical = 4.dp),
                                verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                                if (!stacked) Box(Modifier.size(50.dp, 27.dp)
                                    .background(if (active) colors.primary.copy(.14f) else Color.Transparent, CircleShape),
                                    contentAlignment = Alignment.Center) {
                                    val label = text.takeIf { iconsOnly }
                                    when (target) {
                                        "today" -> Icon(Icons.Default.Home, label, Modifier.size(22.dp), color)
                                        "history" -> Icon(Icons.Default.DateRange, label, Modifier.size(22.dp), color)
                                        else -> Icon(painterResource(if (target == "cabinet") R.drawable.ic_cabinet else R.drawable.ic_capsule),
                                            label, Modifier.size(22.dp), color)
                                    }
                                }
                                if (!iconsOnly) Text(text, style = MaterialTheme.typography.labelSmall,
                                    fontWeight = if (active || forest.bold) FontWeight.Bold else FontWeight.Medium,
                                    textAlign = TextAlign.Center, color = if (stacked && active) colors.onPrimary else color)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SunMoon(night: Boolean, color: Color, label: String) {
    Canvas(Modifier.size(23.dp).semantics { contentDescription = label }) {
        val u = size.width / 24
        if (night) {
            drawCircle(color, u * 4.5f, style = Stroke(1.8f * u))
            repeat(8) {
                rotate(it * 45f) {
                    drawLine(color, Offset(12 * u, u), Offset(12 * u, 3.6f * u), 1.8f * u, StrokeCap.Round)
                }
            }
        } else {
            drawPath(Path().apply {
                moveTo(10 * u, 2 * u)
                cubicTo(-3 * u, 5 * u, 1 * u, 24 * u, 15 * u, 21 * u)
                quadraticTo(20 * u, 20 * u, 22 * u, 14 * u)
                cubicTo(13 * u, 18 * u, 6 * u, 10 * u, 10 * u, 2 * u)
                close()
            }, color, style = Stroke(1.8f * u, join = StrokeJoin.Round))
            drawCircle(color, 1.4f * u, Offset(17 * u, 6 * u))
        }
    }
}
