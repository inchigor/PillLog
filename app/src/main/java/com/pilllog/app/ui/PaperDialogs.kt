package com.pilllog.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.pilllog.app.R

@Composable
private fun PaperDialog(onDismiss: () -> Unit, title: @Composable () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val paper = LocalForest.current
    Dialog(onDismiss, DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.imePadding().padding(16.dp).widthIn(max = 440.dp).fillMaxWidth(),
            shape = MaterialTheme.shapes.large, color = paper.colors.background, border = paper.border) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.semantics { heading() }) {
                    ProvideTextStyle(paper.textStyle(if (largeText()) 23 else 29, 500, FontFamily.Serif), title)
                }
                HorizontalDivider(thickness = paper.stroke, color = paper.colors.onBackground)
                content()
            }
        }
    }
}

// Paper scrolls the title and actions together with the body.
@Composable
internal fun Modifier.dialogBodyScroll() =
    if (LocalForest.current.paper) this else verticalScroll(rememberScrollState())

@Composable
internal fun PillAlertDialog(
    onDismissRequest: () -> Unit, title: @Composable () -> Unit, text: @Composable () -> Unit,
    confirmButton: @Composable () -> Unit, dismissButton: (@Composable () -> Unit)? = null,
    containerColor: Color = AlertDialogDefaults.containerColor, shape: Shape = AlertDialogDefaults.shape,
) {
    if (LocalForest.current.paper) {
        PaperDialog(onDismissRequest, title) {
            text()
            confirmButton()
            dismissButton?.invoke()
        }
    } else AlertDialog(onDismissRequest = onDismissRequest, title = title, text = text,
        confirmButton = confirmButton, dismissButton = dismissButton, containerColor = containerColor, shape = shape)
}

@Composable
internal fun DialogAction(
    onClick: () -> Unit, enabled: Boolean = true, primary: Boolean = true,
    destructive: Boolean = false, content: @Composable () -> Unit,
) {
    if (LocalForest.current.paper) PaperButton(onClick, enabled = enabled, primary = primary,
        destructive = destructive, content = content)
    else TextButton(onClick, enabled = enabled) { content() }
}

@Composable
internal fun MainAction(
    onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
    colors: ButtonColors = ButtonDefaults.buttonColors(), destructive: Boolean = false, content: @Composable () -> Unit,
) {
    if (LocalForest.current.paper) PaperButton(onClick, modifier, enabled, destructive = destructive, content = content)
    else Button(onClick, modifier, enabled, colors = colors) { content() }
}

@Composable
internal fun SecondaryAction(
    onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable () -> Unit,
) {
    if (LocalForest.current.paper) PaperButton(onClick, modifier, enabled, primary = false, content = content)
    else OutlinedButton(onClick, modifier, enabled) { content() }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PillSheet(
    title: Int, onDismiss: () -> Unit, enabled: Boolean = true, cancel: Int = R.string.cancel,
    inset: Dp = 20.dp, bottom: Dp = 16.dp, spacing: Dp = 9.dp, ime: Boolean = false,
    containerColor: Color = MaterialTheme.colorScheme.background, overline: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    if (LocalForest.current.paper) {
        PaperDialog(onDismiss, { Text(stringResource(title)) }) {
            overline?.invoke()
            content()
            PaperButton(onDismiss, enabled = enabled, primary = false) { Text(stringResource(cancel)) }
        }
    } else ModalBottomSheet(onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = containerColor) {
        Column(Modifier.fillMaxWidth().then(if (ime) Modifier.imePadding() else Modifier)
            .verticalScroll(rememberScrollState()).padding(start = inset, end = inset, bottom = bottom),
            verticalArrangement = Arrangement.spacedBy(spacing)) {
            overline?.invoke()
            Text(stringResource(title), style = MaterialTheme.typography.titleLarge)
            content()
        }
    }
}
