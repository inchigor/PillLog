package com.pilllog.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pilllog.app.R

class ForestActions(val settings: () -> Unit, val toggleTheme: () -> Unit)

@Composable
internal fun largeText() = LocalDensity.current.fontScale > 1.25f

@Composable
internal fun textWidth(text: String, style: TextStyle): Dp {
    val width = rememberTextMeasurer().measure(text, style, softWrap = false).size.width
    return with(LocalDensity.current) { width.toDp() }
}

/** The first item draws behind the system bar. Protect its icons as the landscape scrolls away. */
@Composable
internal fun ForestList(
    state: LazyListState = rememberLazyListState(), spacing: Dp = 12.dp,
    content: LazyListScope.() -> Unit,
) {
    val inset = WindowInsets.statusBars.getTop(LocalDensity.current).toFloat()
    val background = MaterialTheme.colorScheme.background
    LazyColumn(
        modifier = Modifier.fillMaxSize().drawWithContent {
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
    monthExpanded: Boolean = false, onToggleMonth: (() -> Unit)? = null, page: String = "01",
) {
    val forest = LocalForest.current
    val colors = MaterialTheme.colorScheme
    BoxWithConstraints(Modifier.fillMaxWidth().statusBarsPadding().padding(
        start = if (forest.paper) forest.gutter else 22.dp, end = 12.dp, top = if (forest.paper) 8.dp else 12.dp)) {
        val tight = largeText() || maxWidth < 345.dp || onToday != null && maxWidth < 380.dp
        val style = when {
            forest.paper -> forest.textStyle(if (largeText()) 27 else 43, 500, FontFamily.Serif)
            tight -> MaterialTheme.typography.headlineSmall
            else -> MaterialTheme.typography.headlineLarge
        }
        val buttons = forest.target * (if (onToday == null) 2 else 3)
        val arrow = if (onToggleMonth == null) 0.dp else 28.dp
        val separate = textWidth(title, style) + arrow + buttons > maxWidth || forest.paper && largeText()
        val toggleLabel = stringResource(if (monthExpanded) R.string.calendar_collapse else R.string.calendar_expand)
        val heading: @Composable (Modifier) -> Unit = { modifier ->
            Row(modifier.then(if (onToggleMonth == null) Modifier else Modifier
                .clickable(role = Role.Button, onClickLabel = toggleLabel, onClick = onToggleMonth)
                .heightIn(min = forest.target)), verticalAlignment = Alignment.CenterVertically) {
                Text(title, Modifier.weight(1f, fill = false).semantics { heading() }, color = colors.onBackground, style = style)
                if (onToggleMonth != null) Icon(
                    if (monthExpanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                    null, Modifier.size(28.dp), tint = colors.onBackground)
            }
        }
        Column {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                if (forest.paper) {
                    Column(Modifier.weight(1f)) {
                        val separator = if (largeText()) " / " else "   /   "
                        Text(stringResource(R.string.app_name) + separator + page, color = colors.primary,
                            style = forest.textStyle(14, 600, FontFamily.Monospace))
                        if (!separate) heading(Modifier.fillMaxWidth())
                    }
                } else if (separate) Spacer(Modifier.weight(1f)) else heading(Modifier.weight(1f))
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
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodyMedium,
                color = colors.onBackground, fontWeight = if (forest.bold) FontWeight.Bold else FontWeight.Medium)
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
                    BoxWithConstraints(Modifier.weight(1f)) {
                        val label = pluralStringResource(R.plurals.catalog_count, count, count)
                        val fits = textWidth(label, MaterialTheme.typography.titleSmall) + 30.dp <= maxWidth
                        Text(if (fits) label else stringResource(R.string.catalog_total, count),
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
internal fun ForestNavigation(section: String, snow: Snowfall?, select: (String) -> Unit) {
    val tabs = listOf(
        "today" to R.string.today, "history" to R.string.history,
        "medications" to R.string.medications, "cabinet" to R.string.cabinet,
    )
    val colors = MaterialTheme.colorScheme
    val forest = LocalForest.current
    val surface = if (forest.paper) colors.background else colors.surface
    BoxWithConstraints(Modifier.fillMaxWidth().navigationBarsPadding().background(surface).snowfall(snow)) {
        val label = MaterialTheme.typography.labelSmall
        val compactLabel = if (forest.paper) forest.textStyle(14, 500) else label.copy(fontSize = 12.sp, lineHeight = (12 * 1.23f).sp)
        val longest = tabs.map { textWidth(stringResource(it.second), compactLabel.copy(fontWeight = FontWeight.Bold)) }.max()
        val stacked = largeText() || maxWidth < 370.dp || (longest + 4.dp) * tabs.size > maxWidth - 8.dp
        val labelStyle = if (stacked && !forest.paper) label else compactLabel
        Column(Modifier.selectableGroup()) {
            HorizontalDivider(thickness = forest.stroke, color = colors.outlineVariant)
            Column(Modifier.padding(horizontal = 4.dp, vertical = if (stacked) 4.dp else 7.dp)) {
                tabs.chunked(if (stacked) 2 else 4).forEach { group ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        group.forEach { (target, resource) ->
                            val active = section == target
                            val text = stringResource(resource)
                            val color = if (active) colors.primary else colors.onSurfaceVariant
                            Column(Modifier.weight(1f).clip(RoundedCornerShape(if (forest.paper) forest.radius else 24.dp))
                                .background(if (stacked && active) colors.primary else Color.Transparent)
                                .selectable(active, role = Role.Tab) { select(target) }
                                .heightIn(min = if (stacked) 56.dp else maxOf(forest.target, 54.dp))
                                .padding(if (stacked) PaddingValues(4.dp) else PaddingValues(vertical = 5.dp)),
                                verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                                if (!stacked) Box(Modifier.size(50.dp, 27.dp)
                                    .background(if (active && !forest.paper) colors.primary.copy(.14f) else Color.Transparent, CircleShape),
                                    contentAlignment = Alignment.Center) {
                                    when (target) {
                                        "today" -> Icon(Icons.Default.Home, null, Modifier.size(22.dp), color)
                                        "history" -> Icon(Icons.Default.DateRange, null, Modifier.size(22.dp), color)
                                        else -> Icon(painterResource(if (target == "cabinet") R.drawable.ic_cabinet else R.drawable.ic_capsule),
                                            null, Modifier.size(22.dp), color)
                                    }
                                }
                                Text(text, style = labelStyle,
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
