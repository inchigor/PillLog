package com.pilllog.app.ui

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.text.format.DateFormat
import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pilllog.app.R
import com.pilllog.app.data.AlertMode
import com.pilllog.app.data.Form
import com.pilllog.app.data.IconShape
import com.pilllog.app.data.defaultIcon
import com.pilllog.app.data.quantityString
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

private val light = lightColorScheme(
    primary = Color(0xFF42654F), onPrimary = Color.White,
    surfaceTint = Color(0xFF42654F),
    inverseSurface = Color(0xFF2E342C), inverseOnSurface = Color(0xFFF1F3EB), inversePrimary = Color(0xFFA9CDB1),
    primaryContainer = Color(0xFFE2EEE3), onPrimaryContainer = Color(0xFF244732),
    secondary = Color(0xFF53665A), secondaryContainer = Color(0xFFE7EDE5),
    onSecondaryContainer = Color(0xFF364B3D),
    background = Color(0xFFF6F3ED), onBackground = Color(0xFF252921),
    surface = Color.White, onSurface = Color(0xFF252921),
    surfaceVariant = Color(0xFFE7E9E0), onSurfaceVariant = Color(0xFF555E53),
    surfaceContainerLow = Color(0xFFF4F2EC), surfaceContainer = Color(0xFFEFEEE7),
    surfaceContainerHigh = Color(0xFFEBEAE2), surfaceContainerHighest = Color(0xFFE5E5DB),
    outline = Color(0xFF737E72), outlineVariant = Color(0xFFE0E3D9),
)
private val dark = darkColorScheme(
    primary = Color(0xFFA9CDB1), onPrimary = Color(0xFF173824),
    surfaceTint = Color(0xFFA9CDB1),
    inverseSurface = Color(0xFFE8ECE4), inverseOnSurface = Color(0xFF252921), inversePrimary = Color(0xFF42654F),
    primaryContainer = Color(0xFF2B4735), onPrimaryContainer = Color(0xFFD0E8D3),
    secondary = Color(0xFFB7C8BB), secondaryContainer = Color(0xFF323F35),
    onSecondaryContainer = Color(0xFFDBE8DC),
    background = Color(0xFF191C18), onBackground = Color(0xFFE8ECE4),
    surface = Color(0xFF222720), onSurface = Color(0xFFE8ECE4),
    surfaceVariant = Color(0xFF383F36), onSurfaceVariant = Color(0xFFBFC8BB),
    surfaceContainerLow = Color(0xFF1D221C), surfaceContainer = Color(0xFF272D25),
    surfaceContainerHigh = Color(0xFF2E342C), surfaceContainerHighest = Color(0xFF373E34),
    outline = Color(0xFF8B998A), outlineVariant = Color(0xFF3E493D),
)
private val type = Typography().let {
    it.copy(
        headlineSmall = it.headlineSmall.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-0.5).sp),
        titleLarge = it.titleLarge.copy(fontWeight = FontWeight.SemiBold, fontSize = 21.sp, lineHeight = 27.sp),
        titleMedium = it.titleMedium.copy(fontWeight = FontWeight.SemiBold),
        titleSmall = it.titleSmall.copy(fontWeight = FontWeight.SemiBold),
    )
}

@Composable
fun PillTheme(darkMode: Boolean, content: @Composable () -> Unit) =
    MaterialTheme(colorScheme = if (darkMode) dark else light, typography = type, content = content)

@Composable fun successInk() = if (MaterialTheme.colorScheme.background == dark.background) Color(0xFFA2DFBD) else Color(0xFF276A49)
@Composable fun successWash() = if (MaterialTheme.colorScheme.background == dark.background) Color(0xFF243A33) else Color(0xFFE7F4ED)
@Composable fun warningInk() = if (MaterialTheme.colorScheme.background == dark.background) Color(0xFFFFC68C) else Color(0xFF894819)

// The first 16 entries are stored in existing medications, schedules and history.
private val legacyMedicationColors = listOf(
    0xFF7658C7 to R.string.color_violet, 0xFF278776 to R.string.color_teal,
    0xFFB95245 to R.string.color_coral, 0xFF3C70C4 to R.string.color_blue,
    0xFF99650A to R.string.color_amber, 0xFFAB507B to R.string.color_rose,
    0xFF45774A to R.string.color_green, 0xFF65696D to R.string.color_gray,
    0xFFAA581E to R.string.color_orange, 0xFF874051 to R.string.color_burgundy,
    0xFF39738C to R.string.color_sky, 0xFF6D7436 to R.string.color_olive,
    0xFF77584A to R.string.color_brown, 0xFF59698B to R.string.color_slate,
    0xFF81538D to R.string.color_plum, 0xFF29736B to R.string.color_jade,
)
private val selectableMedicationColors = listOf(
    R.string.palette_light to listOf(
        0xFFFFFFFF to R.string.color_white, 0xFFFFF1CE to R.string.color_cream,
        0xFFFFF391 to R.string.color_pale_yellow, 0xFFD4EF9C to R.string.color_pale_lime,
        0xFFA9DDF5 to R.string.color_pale_blue, 0xFFF5BFD8 to R.string.color_pale_pink,
        0xFFDCC6F1 to R.string.color_lavender, 0xFFD5D8DB to R.string.color_silver,
    ),
    R.string.palette_bright to listOf(
        0xFFFFD600 to R.string.color_yellow, 0xFF9BDC24 to R.string.color_lime,
        0xFF36B95C to R.string.color_leaf_green, 0xFF22B8B3 to R.string.color_turquoise,
        0xFF3989ED to R.string.color_azure, 0xFF9560DD to R.string.color_amethyst,
        0xFFEF69A4 to R.string.color_pink, 0xFFF48C30 to R.string.color_tangerine,
    ),
    R.string.palette_deep to listOf(
        0xFFCB4949 to R.string.color_red, 0xFF42784A to R.string.color_forest,
        0xFF286D82 to R.string.color_deep_teal, 0xFF345AB0 to R.string.color_cobalt,
        0xFF734C97 to R.string.color_deep_purple, 0xFF963D63 to R.string.color_wine,
        0xFF986A4D to R.string.color_cinnamon, 0xFF60666D to R.string.color_graphite,
    ),
)
private val medicationColors = legacyMedicationColors + selectableMedicationColors.flatMap { it.second }
internal val medicationColorGroups = selectableMedicationColors.mapIndexed { index, (label, colors) ->
    val start = legacyMedicationColors.size + index * colors.size
    label to (start until start + colors.size)
}
internal const val DEFAULT_MEDICATION_COLOR = 29

internal fun medicationColor(index: Int): Color = Color(medicationColors[index.coerceIn(medicationColors.indices)].first)
@StringRes internal fun medicationColorLabel(index: Int): Int = medicationColors[index.coerceIn(medicationColors.indices)].second
internal fun medicationColorInk(color: Color): Color = if (color.luminance() > .179f) Color.Black else Color.White

@StringRes fun formLabel(form: Form) = when (form) {
    Form.CAPSULE -> R.string.form_capsule
    Form.TABLET -> R.string.form_tablet
    Form.DROPS -> R.string.form_drops
    Form.SPRAY -> R.string.form_spray
    Form.INJECTION -> R.string.form_injection
    Form.OTHER -> R.string.form_other
    Form.MILLILITER -> R.string.unit_milliliters
    Form.SACHET -> R.string.unit_sachets
    Form.GRAM -> R.string.unit_grams
}
@StringRes fun alertLabel(mode: AlertMode) = when (mode) {
    AlertMode.DEFAULT -> R.string.alert_default
    AlertMode.SOUND_VIBRATION -> R.string.alert_both
    AlertMode.SOUND -> R.string.alert_sound
    AlertMode.VIBRATION -> R.string.alert_vibration
    AlertMode.SILENT -> R.string.alert_silent
}

@StringRes fun iconLabel(shape: IconShape): Int = when (shape) {
    IconShape.CAPSULE -> R.string.form_capsule
    IconShape.ROUND -> R.string.icon_round
    IconShape.SCORED -> R.string.icon_scored
    IconShape.OVAL -> R.string.icon_oval
    IconShape.OBLONG -> R.string.icon_oblong
    IconShape.DRAGEE -> R.string.icon_dragee
    IconShape.DROPS -> R.string.form_drops
    IconShape.SPRAY -> R.string.form_spray
    IconShape.INJECTION -> R.string.form_injection
    IconShape.POWDER -> R.string.icon_powder
    IconShape.SOLUTION -> R.string.icon_solution
    IconShape.BOTTLE -> R.string.icon_bottle
    IconShape.OTHER -> R.string.form_other
}

private fun iconOutline(base: Color, background: Color, isDark: Boolean): Color {
    if (base == Color.White) return if (isDark) Color(0xFF9CA39E) else Color(0xFF68716B)
    val shade = Color(0xFF182820)
    var edge = lerp(base, shade, .28f)
    val backgroundLightness = background.luminance()
    val target = if (isDark) Color.White else shade
    repeat(8) {
        val lightness = edge.luminance()
        val contrast = (maxOf(lightness, backgroundLightness) + .05f) /
            (minOf(lightness, backgroundLightness) + .05f)
        if (contrast >= 3f) return edge
        edge = lerp(edge, target, .22f)
    }
    return edge
}

@Composable
fun FormIcon(form: Form, index: Int, size: Int = 40, cornerRadius: Dp = 13.dp, iconShape: IconShape? = null) {
    val isDark = MaterialTheme.colorScheme.background == dark.background
    val base = medicationColor(index)
    val legacy = index in legacyMedicationColors.indices
    val tileTint = if (base == Color.White) Color(0xFF8A968E) else base
    val tile = tileTint.copy(alpha = if (isDark) .22f else .14f)
    val ink = if (legacy) {
        if (isDark) lerp(base, Color.White, .38f) else base
    } else iconOutline(base, tile.compositeOver(MaterialTheme.colorScheme.surface), isDark)
    val shapeFill = if (legacy) Color.Transparent else base
    val detail = when {
        legacy || base == Color.White -> ink
        base.luminance() >= .23f -> lerp(base, Color(0xFF182820), .56f)
        else -> lerp(base, Color.White, .63f)
    }
    val background = if (legacy) base.copy(alpha = if (isDark) .23f else .12f) else tile
    Canvas(Modifier.size(size.dp).background(background, RoundedCornerShape(cornerRadius))) {
        val unit = this.size.width / 40
        fun p(x: Float, y: Float) = Offset(x * unit, y * unit)
        fun s(w: Float, h: Float) = Size(w * unit, h * unit)
        val line = 1.7f * unit
        when (iconShape ?: form.defaultIcon) {
            IconShape.CAPSULE -> rotate(-42f) {
                val capsuleSize = s(24f, 12f)
                val radius = CornerRadius(6 * unit)
                drawRoundRect(shapeFill, p(8f, 14f), capsuleSize, radius)
                if (!legacy) clipRect(left = 20 * unit) {
                    drawRoundRect(lerp(base, Color.White, .46f), p(8f, 14f), capsuleSize, radius)
                }
                drawRoundRect(ink, p(8f, 14f), capsuleSize, radius, style = Stroke(line))
                if (legacy) drawRoundRect(ink.copy(alpha = .6f), p(9.5f, 15.5f), s(11f, 9f), CornerRadius(4.5f * unit))
                drawLine(detail, p(20f, 14f), p(20f, 26f), line)
            }
            IconShape.SCORED -> {
                drawCircle(if (legacy) ink.copy(alpha = .16f) else shapeFill, 10f * unit, p(20f, 20f))
                drawCircle(ink, 10f * unit, p(20f, 20f), style = Stroke(line))
                drawLine(detail, p(14f, 26f), p(26f, 14f), line, StrokeCap.Round)
            }
            IconShape.DROPS -> {
                val drop = Path().apply {
                    moveTo(20 * unit, 9 * unit)
                    cubicTo(17 * unit, 15 * unit, 11 * unit, 20 * unit, 12 * unit, 25 * unit)
                    cubicTo(13 * unit, 34 * unit, 27 * unit, 34 * unit, 28 * unit, 25 * unit)
                    cubicTo(29 * unit, 20 * unit, 23 * unit, 15 * unit, 20 * unit, 9 * unit)
                    close()
                }
                drawPath(drop, if (legacy) ink.copy(alpha = .16f) else shapeFill)
                drawPath(drop, ink, style = Stroke(line))
            }
            IconShape.SPRAY -> {
                drawRoundRect(shapeFill, p(15f, 16f), s(13f, 15f), CornerRadius(3 * unit))
                drawRoundRect(ink, p(15f, 16f), s(13f, 15f), CornerRadius(3 * unit), style = Stroke(line))
                drawLine(ink, p(21f, 15f), p(21f, 10f), line, StrokeCap.Round)
                drawLine(ink, p(13f, 10f), p(24f, 10f), line, StrokeCap.Round)
                drawCircle(ink, unit, p(9f, 8f))
                drawCircle(ink, unit, p(8f, 13f))
            }
            IconShape.INJECTION -> rotate(42f) {
                drawRoundRect(shapeFill, p(16f, 12f), s(8f, 13f), CornerRadius(unit))
                drawRoundRect(ink, p(16f, 12f), s(8f, 13f), CornerRadius(unit), style = Stroke(line))
                drawLine(ink, p(20f, 25f), p(20f, 32f), line, StrokeCap.Round)
                drawLine(ink, p(20f, 8f), p(20f, 12f), line, StrokeCap.Round)
                drawLine(ink, p(16f, 8f), p(24f, 8f), line, StrokeCap.Round)
                drawLine(detail, p(17f, 19f), p(21f, 19f), line, StrokeCap.Round)
            }
            IconShape.ROUND -> {
                drawCircle(if (legacy) ink.copy(alpha = .20f) else shapeFill, 10 * unit, p(20f, 20f))
                drawCircle(ink, 10 * unit, p(20f, 20f), style = Stroke(line))
            }
            IconShape.OVAL -> rotate(-32f) {
                drawOval(if (legacy) ink.copy(alpha = .18f) else shapeFill, p(7f, 13f), s(26f, 14f))
                drawOval(ink, p(7f, 13f), s(26f, 14f), style = Stroke(line))
            }
            IconShape.OBLONG -> rotate(-32f) {
                drawRoundRect(if (legacy) ink.copy(alpha = .18f) else shapeFill, p(6f, 14f), s(28f, 12f), CornerRadius(4 * unit))
                drawRoundRect(ink, p(6f, 14f), s(28f, 12f), CornerRadius(4 * unit), style = Stroke(line))
            }
            IconShape.DRAGEE -> {
                drawCircle(if (legacy) ink else shapeFill, 9 * unit, p(20f, 20f))
                if (!legacy) drawCircle(ink, 9 * unit, p(20f, 20f), style = Stroke(line))
                drawOval(Color.White.copy(alpha = .68f), p(15f, 15f), s(5f, 3f))
            }
            IconShape.POWDER -> {
                val packet = Path().apply {
                    moveTo(11 * unit, 9 * unit)
                    lineTo(29 * unit, 9 * unit)
                    lineTo(31 * unit, 31 * unit)
                    lineTo(9 * unit, 31 * unit)
                    close()
                }
                drawPath(packet, shapeFill)
                drawPath(packet, ink, style = Stroke(line))
                drawLine(detail, p(11f, 13f), p(29f, 13f), line)
                listOf(p(17f, 25f), p(21f, 21f), p(25f, 26f)).forEach { drawCircle(detail, unit, it) }
            }
            IconShape.SOLUTION -> {
                drawLine(ink, p(12f, 10f), p(28f, 10f), line, StrokeCap.Round)
                val glass = Path().apply {
                    moveTo(12 * unit, 10 * unit)
                    lineTo(15 * unit, 30 * unit)
                    lineTo(25 * unit, 30 * unit)
                    lineTo(28 * unit, 10 * unit)
                    close()
                }
                clipRect(top = 21 * unit) { drawPath(glass, shapeFill) }
                drawPath(glass, ink, style = Stroke(line))
                drawLine(detail, p(14f, 21f), p(26f, 21f), line)
            }
            IconShape.BOTTLE -> {
                drawRoundRect(shapeFill, p(11f, 14f), s(18f, 18f), CornerRadius(4 * unit))
                drawRoundRect(shapeFill, p(15f, 8f), s(10f, 6f), CornerRadius(unit))
                drawRoundRect(ink, p(11f, 14f), s(18f, 18f), CornerRadius(4 * unit), style = Stroke(line))
                drawRoundRect(ink, p(15f, 8f), s(10f, 6f), CornerRadius(unit), style = Stroke(line))
                drawRect(detail.copy(alpha = .25f), p(12f, 21f), s(16f, 6f))
            }
            IconShape.OTHER -> {
                drawRoundRect(shapeFill, p(10f, 10f), s(20f, 20f), CornerRadius(6 * unit))
                drawRoundRect(ink, p(10f, 10f), s(20f, 20f), CornerRadius(6 * unit), style = Stroke(line))
                drawLine(detail, p(15f, 20f), p(25f, 20f), line, StrokeCap.Round)
                drawLine(detail, p(20f, 15f), p(20f, 25f), line, StrokeCap.Round)
            }
        }
    }
}

@Composable
fun PillTopBar(
    title: String, onBack: (() -> Unit)? = null, onSettings: (() -> Unit)? = null,
    subtitle: String? = null, onToday: (() -> Unit)? = null,
) {
    Surface(color = MaterialTheme.colorScheme.background) {
        Row(
            Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.statusBars)
                .padding(start = if (onBack == null) 19.dp else 5.dp, end = 10.dp).heightIn(min = 56.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (onBack != null) IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back))
            } else if (title == stringResource(R.string.app_name)) {
                FormIcon(Form.CAPSULE, 0, 30)
                Spacer(Modifier.width(9.dp))
            }
            Column(Modifier.weight(1f).padding(vertical = if (subtitle == null) 8.dp else 6.dp)) {
                Text(title, style = MaterialTheme.typography.titleLarge)
                if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (onToday != null) IconButton(onClick = onToday) {
                Icon(Icons.Default.DateRange, stringResource(R.string.return_to_today), tint = MaterialTheme.colorScheme.primary)
            }
            if (onSettings != null) IconButton(onClick = onSettings) {
                Icon(Icons.Default.Settings, stringResource(R.string.settings), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
fun GroupCard(
    modifier: Modifier = Modifier, cornerRadius: Dp = 19.dp, content: @Composable ColumnScope.() -> Unit,
) {
    Surface(modifier.fillMaxWidth(), shape = RoundedCornerShape(cornerRadius), color = MaterialTheme.colorScheme.surface) {
        Column(content = content)
    }
}

@Composable
fun SettingRow(title: String, value: String? = null, enabled: Boolean = true, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .heightIn(min = 55.dp).padding(horizontal = 15.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (value != null) Text(value, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun ToggleRow(title: String, checked: Boolean, subtitle: String? = null, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().toggleable(value = checked, role = Role.Switch, onValueChange = onChange)
            .heightIn(min = 55.dp).padding(horizontal = 15.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (subtitle != null) Text(subtitle, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        }
        Switch(checked, onCheckedChange = null, thumbContent = if (checked) {
            { Icon(Icons.Default.Check, null, Modifier.size(13.dp)) }
        } else null)
    }
}

@Composable
fun RowDivider() = HorizontalDivider(Modifier.padding(horizontal = 15.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .55f))

@Composable
fun EmptyState(title: String, body: String? = null, action: String? = null, onClick: () -> Unit = {}) {
    Column(
        Modifier.fillMaxWidth().padding(vertical = 30.dp, horizontal = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        FormIcon(Form.CAPSULE, 0, 44)
        Spacer(Modifier.height(3.dp))
        Text(title, style = MaterialTheme.typography.titleMedium, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        if (body != null) Text(body, style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        if (action != null) TextButton(onClick) { Text(action) }
    }
}

@Composable
fun <T> ChoiceDialog(title: String, values: List<T>, current: T, label: @Composable (T) -> String,
                     onDismiss: () -> Unit, onSelect: (T) -> Unit) {
    AlertDialog(onDismissRequest = onDismiss, title = { Text(title) }, text = {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
            values.forEach { value ->
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable(role = Role.RadioButton) {
                    onSelect(value)
                    onDismiss()
                }.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected = value == current, onClick = null, modifier = Modifier.padding(horizontal = 12.dp))
                    Text(label(value), Modifier.weight(1f).padding(end = 8.dp, top = 6.dp, bottom = 6.dp))
                }
            }
        }
    }, confirmButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel)) } })
}

@Composable fun locale(): Locale = LocalConfiguration.current.locales[0]
@Composable fun localDate(date: LocalDate): String =
    date.format(DateTimeFormatter.ofLocalizedDate(java.time.format.FormatStyle.MEDIUM).withLocale(locale()))
@Composable fun localTime(time: LocalTime): String = localTime(LocalContext.current, time, locale())

internal fun localTime(context: android.content.Context, time: LocalTime, locale: Locale): String {
    val pattern = DateFormat.getBestDateTimePattern(locale, if (DateFormat.is24HourFormat(context)) "Hm" else "hm")
    return time.format(DateTimeFormatter.ofPattern(pattern, locale))
}
@Composable fun formattedQuantity(value: Long) = formattedQuantity(value, locale())
internal fun formattedQuantity(value: Long, locale: Locale) =
    if (locale.language == "ru") quantityString(value).replace('.', ',') else quantityString(value)

@Composable
fun pickerTheme(): Int = if (MaterialTheme.colorScheme.background == dark.background) R.style.PickerDark else R.style.PickerLight

fun datePicker(context: android.content.Context, theme: Int, date: LocalDate, onResult: (LocalDate) -> Unit) =
    DatePickerDialog(context, theme, { _, year, month, day -> onResult(LocalDate.of(year, month + 1, day)) },
        date.year, date.monthValue - 1, date.dayOfMonth).apply {
        datePicker.minDate = LocalDate.of(1900, 1, 1).atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
    }.show()

fun timePicker(context: android.content.Context, theme: Int, time: LocalTime, onResult: (LocalTime) -> Unit) =
    TimePickerDialog(context, theme, { _, hour, minute -> onResult(LocalTime.of(hour, minute)) },
        time.hour, time.minute, DateFormat.is24HourFormat(context)).show()
