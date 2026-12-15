package com.pilllog.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

@Composable
internal fun PaperButton(
    onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
    primary: Boolean = true, destructive: Boolean = false, content: @Composable () -> Unit,
) {
    val paper = LocalForest.current
    val colors = paper.colors
    val accent = if (destructive) colors.error else colors.primary
    val ink = when {
        !enabled -> colors.onSurfaceVariant
        !primary -> accent
        destructive -> colors.onError
        else -> colors.onPrimary
    }
    Surface(onClick = onClick, enabled = enabled, shape = MaterialTheme.shapes.small,
        modifier = modifier.fillMaxWidth().heightIn(min = paper.target).semantics { role = Role.Button },
        color = if (!enabled) colors.surface else if (primary) accent else Color.Transparent,
        contentColor = ink, border = BorderStroke(paper.stroke, if (enabled) accent else colors.outlineVariant)) {
        Box(Modifier.padding(10.dp), contentAlignment = Alignment.Center) {
            ProvideTextStyle(paper.textStyle(17, 650).copy(textAlign = TextAlign.Center), content)
        }
    }
}

@Composable
internal fun PaperTabs(titles: List<Int>, selected: Int, onSelect: (Int) -> Unit) {
    val paper = LocalForest.current
    val colors = paper.colors
    BoxWithConstraints(Modifier.fillMaxWidth().selectableGroup()) {
        val style = paper.textStyle(16, 700)
        val stacked = titles.any { textWidth(stringResource(it), style) + 8.dp > maxWidth / titles.size }
        val tab: @Composable (Int, Modifier) -> Unit = { index, modifier ->
            val active = index == selected
            Column(modifier.selectable(active, role = Role.Tab) { onSelect(index) }) {
                Box(Modifier.fillMaxWidth().heightIn(min = paper.target).padding(4.dp), contentAlignment = Alignment.Center) {
                    Text(stringResource(titles[index]), color = if (active) colors.primary else colors.onSurfaceVariant,
                        style = if (active) style else paper.textStyle(16, 500), textAlign = TextAlign.Center)
                }
                HorizontalDivider(thickness = if (active) 3.dp else paper.stroke,
                    color = if (active) colors.primary else colors.outlineVariant)
            }
        }
        if (stacked) Column { titles.indices.forEach { tab(it, Modifier.fillMaxWidth()) } }
        else Row { titles.indices.forEach { tab(it, Modifier.weight(1f)) } }
    }
}

@Composable
internal fun PaperHeading(text: String, modifier: Modifier = Modifier) {
    val paper = LocalForest.current
    Row(modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(text, Modifier.semantics { heading() }, style = paper.textStyle(if (largeText()) 18 else 22, 550, FontFamily.Serif))
        BoxWithConstraints(Modifier.weight(1f)) {
            if (maxWidth >= 24.dp) HorizontalDivider(thickness = paper.stroke, color = paper.colors.outlineVariant)
        }
    }
}

@Composable
internal fun PaperEmpty(title: String, description: String) {
    val paper = LocalForest.current
    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Botanical(Modifier.widthIn(max = 158.dp).aspectRatio(158f / 132f), .7f)
        Spacer(Modifier.height(20.dp))
        Text(title, style = paper.textStyle(24, 500, FontFamily.Serif), textAlign = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        Text(description, style = paper.textStyle(16, 400), color = paper.colors.onSurfaceVariant, textAlign = TextAlign.Center)
    }
}
