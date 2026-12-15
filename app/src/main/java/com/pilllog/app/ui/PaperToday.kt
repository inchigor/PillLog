package com.pilllog.app.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.pilllog.app.R
import com.pilllog.app.data.Event
import java.time.LocalTime

@Composable
internal fun PaperDayProgress(date: String, taken: Int, total: Int, level: Float) {
    val paper = LocalForest.current
    val colors = paper.colors
    val progress by animateFloatAsState(level,
        if (animationsEnabled()) spring(.83f, 115f) else snap(), label = "leaf progress")
    Column(Modifier.fillMaxWidth().padding(horizontal = paper.gutter)) {
        HorizontalDivider(Modifier.padding(top = 12.dp), paper.stroke, colors.onBackground)
        BoxWithConstraints(Modifier.fillMaxWidth().padding(vertical = 7.dp)) {
            val big = largeText()
            val numerator = paper.textStyle(if (big) 42 else 66, 500, FontFamily.Serif)
            val denominator = paper.textStyle(if (big) 30 else 42, 400, FontFamily.Serif)
            val countsWidth = textWidth("$taken", numerator) + textWidth(" / $total", denominator)
            val caption = stringResource(R.string.day_taken_caption)
            val dateStyle = paper.textStyle(16, 500)
            val captionStyle = paper.textStyle(15, 500)
            val textSpace = maxOf(textWidth(date, dateStyle), countsWidth, textWidth(caption, captionStyle))
            val artWidth = (maxWidth - textSpace - 4.dp).coerceAtMost(158.dp)
            if (!big && artWidth >= 80.dp) {
                Botanical(Modifier.width(artWidth).aspectRatio(158f / 132f).align(Alignment.CenterEnd), progress)
            }
            Column(Modifier.heightIn(min = if (big) 0.dp else 132.dp), verticalArrangement = Arrangement.Center) {
                Text(date, style = dateStyle, color = colors.onSurfaceVariant)
                val description = stringResource(R.string.today_progress, taken, total)
                Column(Modifier.clearAndSetSemantics { contentDescription = description }) {
                    FlowRow(itemVerticalAlignment = Alignment.CenterVertically) {
                        Text("$taken", style = numerator, color = colors.primary)
                        Text(" / $total", style = denominator, color = colors.onBackground)
                    }
                    Text(caption, style = captionStyle)
                }
            }
        }
        HorizontalDivider(thickness = paper.stroke, color = colors.outlineVariant)
    }
}

@Composable
internal fun Botanical(modifier: Modifier, progress: Float) {
    val paper = LocalForest.current
    val copper = paper.tone(0xFFC55232, 0xFFF39771)
    val leaf = paper.tone(0xFF2D5143, 0xFF91C6A2)
    Canvas(modifier.clipToBounds()) {
        val w = size.width
        val h = size.height
        val sun = Offset(w * .61f, h * .48f)
        drawCircle(Brush.verticalGradient(listOf(copper, copper.copy(.38f))), h * .39f, sun)
        repeat(6) { i ->
            drawCircle(copper.copy(.28f), h * (.405f + i * .019f), sun, style = Stroke(.65.dp.toPx()))
        }
        rotate((progress - .5f) * 10, Offset(w * .25f, h)) {
            drawPath(Path().apply {
                moveTo(w * .18f, h * 1.08f)
                quadraticTo(w * .37f, h * .42f, w * .77f, h * .12f)
            }, leaf, style = Stroke(1.8.dp.toPx()))
            repeat(8) { i ->
                val t = .12f + i * .105f
                val x = (.18f + .38f * t + .21f * t * t) * w
                val y = (1.08f - 1.32f * t + .36f * t * t) * h
                val length = h * (.44f - .18f * t)
                rotate(if (i % 2 == 0) -24f + i * 4f else 88f - i * 3f, Offset(x, y)) {
                    drawPath(Path().apply {
                        moveTo(x, y)
                        cubicTo(x - length * .22f, y - length * .32f, x - length * .18f, y - length * .8f, x, y - length)
                        cubicTo(x + length * .18f, y - length * .72f, x + length * .18f, y - length * .39f, x, y)
                    }, leaf)
                    drawLine(paper.colors.background.copy(.55f), Offset(x, y), Offset(x, y - length * .83f), .7.dp.toPx())
                }
            }
        }
    }
}

@Composable
internal fun PaperCompleted(count: Int) {
    val paper = LocalForest.current
    Row(Modifier.fillMaxWidth().padding(horizontal = paper.gutter).padding(top = 14.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.completed_count, count), Modifier.semantics { heading() },
            style = paper.textStyle(14, 400), color = paper.colors.onSurfaceVariant)
        HorizontalDivider(Modifier.weight(1f), paper.stroke, paper.colors.outlineVariant)
    }
}

@Composable
internal fun PaperEventRow(
    event: Event, status: EventStatus, statusLabel: String, time: String?, amount: String,
    compact: Boolean, highlight: Boolean, enabled: Boolean, onClick: () -> Unit,
    modifier: Modifier, action: @Composable () -> Unit,
) {
    val paper = LocalForest.current
    val colors = paper.colors
    val overdue = status == EventStatus.UNCONFIRMED
    val muted = colors.onSurfaceVariant
    val timeStyle = paper.textStyle(if (compact) 11 else 16, 550, FontFamily.Monospace)
    val actionStyle = paper.textStyle(if (compact) 11 else 16, 600)
    val actionWidth = if (compact) maxOf(textWidth(stringResource(R.string.undo), actionStyle),
        textWidth(stringResource(R.string.today_restore), actionStyle)) + 18.dp
        else textWidth(stringResource(R.string.today_take), actionStyle) + 24.dp
    Column(modifier.fillMaxWidth()) {
        BoxWithConstraints(Modifier.fillMaxWidth()
            .background(if (highlight) colors.primaryContainer else Color.Transparent)
            .padding(horizontal = paper.gutter)
            .clickable(enabled = enabled, onClick = onClick)
            .semantics { stateDescription = statusLabel }
            .padding(vertical = if (compact) 6.dp else 9.dp)) {
            val iconSize = if (compact) 28 else 40
            val timeWidth = if (time == null) 0.dp
                else maxOf(textWidth(time, timeStyle), textWidth(localTime(LocalTime.NOON), timeStyle))
            val timeColumn = if (time == null) 0.dp else timeWidth + paper.stroke + 16.dp
            val stacked = largeText() || timeWidth + iconSize.dp + actionWidth + 150.dp > maxWidth
            val timeLabel: @Composable () -> Unit = {
                if (time != null) Text(time, style = timeStyle, color = if (overdue) colors.primary else muted)
            }
            val icon: @Composable () -> Unit = {
                FormIcon(event.form, event.color, iconSize, iconShape = event.iconShape)
            }
            // A long name shrinks to stay on one line instead of breaking mid-word.
            val nameBase = if (compact) 15 else 22
            val nameRoom = if (stacked) maxWidth - iconSize.dp - 8.dp
                else (maxWidth - timeColumn - iconSize.dp - actionWidth - 16.dp)
                    .coerceAtLeast(80.dp)
            val nameSize = run {
                val measured = textWidth(event.name, paper.textStyle(nameBase, 500, FontFamily.Serif))
                if (measured <= nameRoom) nameBase
                else (nameBase * nameRoom.value / measured.value).toInt().coerceAtLeast(if (compact) 12 else 14)
            }
            val details: @Composable () -> Unit = {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(event.name, color = if (compact) muted else colors.onSurface, maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = paper.textStyle(nameSize, 500, FontFamily.Serif))
                    Text(amount, style = paper.textStyle(if (compact) 11 else 16, 400), color = muted)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        HistoryIndicator(listOf(status), Modifier.size(if (compact) 11.dp else 15.dp))
                        Text(statusLabel, style = paper.textStyle(if (compact) 10 else 14, 550), color = statusColor(status))
                    }
                }
            }
            if (stacked) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        icon()
                        Box(Modifier.weight(1f)) { details() }
                    }
                    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = if (time == null) Arrangement.End else Arrangement.SpaceBetween,
                        itemVerticalAlignment = Alignment.CenterVertically) {
                        timeLabel()
                        Box(Modifier.width(actionWidth), contentAlignment = Alignment.Center) { action() }
                    }
                }
            } else {
                Row(Modifier.fillMaxWidth().heightIn(min = if (compact) 48.dp else 68.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (time != null) {
                        Box(Modifier.width(timeWidth), contentAlignment = Alignment.CenterEnd) { timeLabel() }
                        Box(Modifier.width(paper.stroke).height(if (compact) 26.dp else 38.dp)
                            .background(if (overdue) colors.primary else colors.outlineVariant))
                    }
                    icon()
                    Box(Modifier.weight(1f)) { details() }
                    Box(Modifier.width(actionWidth), contentAlignment = Alignment.Center) { action() }
                }
            }
        }
        HorizontalDivider(Modifier.padding(horizontal = paper.gutter), paper.stroke, if (overdue || highlight) colors.primary else colors.outlineVariant)
    }
}

@Composable
internal fun PaperIntakeAction(
    label: String, description: String, status: EventStatus, enabled: Boolean, action: () -> Unit,
) {
    val paper = LocalForest.current
    val colors = paper.colors
    val shape = RoundedCornerShape(paper.radius)
    val compact = status == EventStatus.TAKEN || status == EventStatus.SKIPPED
    val filled = enabled && status == EventStatus.UNCONFIRMED
    val tint = when {
        filled -> colors.onPrimary
        compact || !enabled -> colors.onSurfaceVariant
        else -> colors.primary
    }
    val border = if (compact || !enabled) colors.outlineVariant else colors.primary
    Box(Modifier.fillMaxWidth().heightIn(min = paper.target).clip(shape)
        .background(if (filled) colors.primary else Color.Transparent)
        .border(paper.stroke, border, shape)
        .semantics { contentDescription = description }
        .clickable(enabled = enabled, role = Role.Button, onClick = action)
        .padding(horizontal = 4.dp, vertical = 6.dp), contentAlignment = Alignment.Center) {
        Text(label, style = paper.textStyle(if (compact) 11 else 16, 600), color = tint, textAlign = TextAlign.Center)
    }
}
