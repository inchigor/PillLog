package com.pilllog.app.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.runtime.getValue
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.provider.Settings
import android.text.format.DateFormat
import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pilllog.app.PillLogApplication
import com.pilllog.app.Readability
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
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
import kotlin.random.Random
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

internal class ForestTokens(val dark: Boolean, val mode: Readability) {
    val high = mode == Readability.HIGH
    val target = if (high) 56.dp else 48.dp
    val stroke = if (high) 2.dp else 1.dp

    fun tint(color: Color): Color {
        if (mode != Readability.SOFT) return color
        val gray = .30f * color.red + .59f * color.green + .11f * color.blue
        return lerp(color, Color(gray, gray, gray), .52f)
    }

    private fun tone(day: Long, night: Long) = tint(Color(if (dark) night else day))
    private val accent = if (high) tone(0xFF003F30, 0xFFA2FFDC) else tone(0xFF12604E, 0xFF99E5C5)
    private val background = if (high) tone(0xFFFFFFFF, 0xFF070908) else tone(0xFFF2F6F2, 0xFF101E1B)
    private val surface = if (high) tone(0xFFFFFFFF, 0xFF121514) else tone(0xFFFFFFFF, 0xFF1B302B)
    private val ink = if (high) tone(0xFF080F13, 0xFFFFFFFF) else tone(0xFF10382F, 0xFFF1FFF8)
    private val secondary = if (high) ink else tone(0xFF405852, 0xFFC1D6D0)
    private val onAccent = tone(0xFFFFFFFF, 0xFF092C22)
    private val selected = tone(0xFFD9EEE4, 0xFF24483D)
    private val outline = if (high) ink else tone(0xFF647B73, 0xFFA3B9B1)
    private val boundary = if (high) ink else tone(0xFFCEDCD6, 0xFF446159)
    val border = if (high) BorderStroke(stroke, boundary) else null
    val taken = tone(0xFF155E45, 0xFFA3F1D0)
    val waiting = secondary
    val overdue = tone(0xFF783D06, 0xFFFFD193)
    val skipped = tone(0xFF794033, 0xFFFFC1AA)
    val successSurface = tone(0xFFE5F4EC, 0xFF193A32)
    val colors = (if (dark) darkColorScheme() else lightColorScheme()).copy(
        primary = accent, onPrimary = onAccent, surfaceTint = accent,
        primaryContainer = selected, onPrimaryContainer = ink,
        secondary = secondary, onSecondary = onAccent,
        secondaryContainer = selected, onSecondaryContainer = ink,
        tertiary = overdue, onTertiary = onAccent,
        tertiaryContainer = tone(0xFFFFEACD, 0xFF483320), onTertiaryContainer = ink,
        error = tone(0xFF942A25, 0xFFFFB5AD), onError = tone(0xFFFFFFFF, 0xFF450704),
        errorContainer = tone(0xFFFFE4DF, 0xFF512522), onErrorContainer = ink,
        background = background, onBackground = ink, surface = surface, onSurface = ink,
        surfaceVariant = tone(0xFFE5EEE9, 0xFF30443E), onSurfaceVariant = secondary,
        surfaceContainerLowest = tone(0xFFFFFFFF, 0xFF0B1714),
        surfaceContainerLow = background, surfaceContainer = tone(0xFFEDF3EF, 0xFF203630),
        surfaceContainerHigh = tone(0xFFE8F0EB, 0xFF263C36),
        surfaceContainerHighest = tone(0xFFE0EBE5, 0xFF30453F),
        surfaceBright = tone(0xFFFFFFFF, 0xFF354A44), surfaceDim = tone(0xFFDCE7E1, 0xFF101E1B),
        inverseSurface = ink, inverseOnSurface = background, inversePrimary = tone(0xFF99E5C5, 0xFF12604E),
        outline = outline, outlineVariant = boundary,
    )
}

internal val LocalForest = staticCompositionLocalOf { ForestTokens(false, Readability.NORMAL) }
private val type = Typography().let {
    it.copy(
        headlineSmall = it.headlineSmall.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-0.5).sp),
        titleLarge = it.titleLarge.copy(fontWeight = FontWeight.SemiBold, fontSize = 21.sp, lineHeight = 27.sp),
        titleMedium = it.titleMedium.copy(fontWeight = FontWeight.SemiBold),
        titleSmall = it.titleSmall.copy(fontWeight = FontWeight.SemiBold),
    )
}

private val strongType = type.copy(
    titleLarge = type.titleLarge.copy(fontWeight = FontWeight.ExtraBold),
    titleMedium = type.titleMedium.copy(fontWeight = FontWeight.ExtraBold),
    titleSmall = type.titleSmall.copy(fontWeight = FontWeight.ExtraBold),
    bodyLarge = type.bodyLarge.copy(fontWeight = FontWeight.Bold),
    bodyMedium = type.bodyMedium.copy(fontWeight = FontWeight.Bold),
    bodySmall = type.bodySmall.copy(fontWeight = FontWeight.Bold),
    labelLarge = type.labelLarge.copy(fontWeight = FontWeight.Bold),
    labelMedium = type.labelMedium.copy(fontWeight = FontWeight.Bold),
)

@Composable
fun PillTheme(darkMode: Boolean, content: @Composable () -> Unit) {
    val app = LocalContext.current.applicationContext as PillLogApplication
    val mode = app.readability.mode.collectAsStateWithLifecycle(Readability.NORMAL).value
    ForestTheme(darkMode, mode, content)
}

@Composable
internal fun ForestTheme(darkMode: Boolean, mode: Readability, content: @Composable () -> Unit) {
    val tokens = remember(darkMode, mode) { ForestTokens(darkMode, mode) }
    CompositionLocalProvider(LocalForest provides tokens, LocalMinimumInteractiveComponentSize provides tokens.target) {
        MaterialTheme(colorScheme = tokens.colors, typography = if (tokens.high) strongType else type, content = content)
    }
}

@Composable
internal fun animationsEnabled(): Boolean {
    val context = LocalContext.current
    return remember(context) {
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f
    }
}

@Composable fun successInk() = LocalForest.current.taken
@Composable fun successWash() = LocalForest.current.successSurface
@Composable fun warningInk() = LocalForest.current.overdue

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
    val isDark = LocalForest.current.dark
    val base = LocalForest.current.tint(medicationColor(index))
    val tileTint = if (base == Color.White) Color(0xFF8A968E) else base
    val tile = tileTint.copy(alpha = if (isDark) .22f else .18f)
    val fill = if (base == Color.White) Color(0xFFC9D4CE) else base
    val ink = if (base == Color.White) Color(0xFF68716B)
        else if (isDark) lerp(base, Color.White, .45f) else lerp(base, Color(0xFF182820), .42f)
    val shapeFill = fill
    val detail = when {
        base == Color.White -> Color(0xFF68716B)
        base.luminance() >= .30f -> lerp(base, Color(0xFF182820), .62f)
        else -> lerp(base, Color.White, .75f)
    }
    val highlight = lerp(fill, Color.White, .55f)
    val background = tile
    Canvas(Modifier.size(size.dp).background(background, RoundedCornerShape(cornerRadius))) {
        val unit = this.size.width / 40
        fun p(x: Float, y: Float) = Offset(x * unit, y * unit)
        fun s(w: Float, h: Float) = Size(w * unit, h * unit)
        val line = 1.7f * unit
        when (iconShape ?: form.defaultIcon) {
            IconShape.CAPSULE -> rotate(-42f) {
                val capsuleSize = s(27f, 13.5f)
                val radius = CornerRadius(6.75f * unit)
                val origin = p(6.5f, 13.25f)
                drawRoundRect(ink.copy(alpha = .22f), origin + Offset(0f, 1.8f * unit), capsuleSize, radius)
                drawRoundRect(shapeFill, origin, capsuleSize, radius)
                clipRect(left = 20 * unit) {
                    drawRoundRect(highlight, origin, capsuleSize, radius)
                }
                drawRoundRect(ink.copy(alpha = .5f), origin, capsuleSize, radius, style = Stroke(1.2f * unit))
                drawLine(Color.White.copy(alpha = .65f), p(9.5f, 16.8f), p(16.5f, 16.8f), 1.6f * unit, StrokeCap.Round)
                drawLine(detail, p(20f, 13.25f), p(20f, 26.75f), line)
            }
            IconShape.SCORED -> {
                drawCircle(ink.copy(alpha = .22f), 12f * unit, p(20f, 21.6f))
                drawCircle(Brush.radialGradient(listOf(highlight, fill), p(20f, 20f), 12f * unit), 12f * unit, p(20f, 20f))
                drawLine(detail, p(13.5f, 26.5f), p(26.5f, 13.5f), line, StrokeCap.Round)
            }
            IconShape.DROPS -> {
                val drop = Path().apply {
                    moveTo(20 * unit, 9 * unit)
                    cubicTo(17 * unit, 15 * unit, 11 * unit, 20 * unit, 12 * unit, 25 * unit)
                    cubicTo(13 * unit, 34 * unit, 27 * unit, 34 * unit, 28 * unit, 25 * unit)
                    cubicTo(29 * unit, 20 * unit, 23 * unit, 15 * unit, 20 * unit, 9 * unit)
                    close()
                }
                drawPath(drop, Brush.verticalGradient(listOf(highlight, fill)))
                drawPath(drop, ink.copy(alpha = .5f), style = Stroke(1.2f * unit))
                drawCircle(Color.White.copy(alpha = .65f), 1.5f * unit, p(16.8f, 24.5f))
            }
            IconShape.SPRAY -> {
                drawRoundRect(ink.copy(alpha = .22f), p(15f, 17.6f), s(13f, 15f), CornerRadius(3 * unit))
                drawRoundRect(shapeFill, p(15f, 16f), s(13f, 15f), CornerRadius(3 * unit))
                drawRoundRect(ink.copy(alpha = .5f), p(15f, 16f), s(13f, 15f), CornerRadius(3 * unit), style = Stroke(1.2f * unit))
                drawLine(Color.White.copy(alpha = .5f), p(17.8f, 19f), p(17.8f, 28f), 1.8f * unit, StrokeCap.Round)
                drawLine(ink, p(21f, 15f), p(21f, 10f), line, StrokeCap.Round)
                drawLine(ink, p(13f, 10f), p(24f, 10f), line, StrokeCap.Round)
                drawCircle(ink, unit, p(9f, 8f))
                drawCircle(ink, unit, p(8f, 13f))
            }
            IconShape.INJECTION -> rotate(42f) {
                drawRoundRect(shapeFill, p(16f, 12f), s(8f, 13f), CornerRadius(unit))
                drawRoundRect(ink.copy(alpha = .5f), p(16f, 12f), s(8f, 13f), CornerRadius(unit), style = Stroke(1.2f * unit))
                drawLine(ink, p(20f, 25f), p(20f, 32f), line, StrokeCap.Round)
                drawLine(ink, p(20f, 8f), p(20f, 12f), line, StrokeCap.Round)
                drawLine(ink, p(16f, 8f), p(24f, 8f), line, StrokeCap.Round)
                drawLine(detail, p(17f, 19f), p(21f, 19f), line, StrokeCap.Round)
            }
            IconShape.ROUND -> {
                drawCircle(ink.copy(alpha = .22f), 11.5f * unit, p(20f, 21.6f))
                drawCircle(Brush.radialGradient(listOf(highlight, fill), p(20f, 20f), 11.5f * unit), 11.5f * unit, p(20f, 20f))
            }
            IconShape.OVAL -> rotate(-32f) {
                drawOval(ink.copy(alpha = .22f), p(6f, 14.8f), s(28f, 15f))
                drawOval(shapeFill, p(6f, 13f), s(28f, 15f))
                drawOval(ink.copy(alpha = .5f), p(6f, 13f), s(28f, 15f), style = Stroke(1.2f * unit))
                drawOval(Color.White.copy(alpha = .55f), p(10f, 15.5f), s(7f, 3.4f))
            }
            IconShape.OBLONG -> rotate(-32f) {
                drawRoundRect(ink.copy(alpha = .22f), p(5f, 15.8f), s(30f, 13f), CornerRadius(4.5f * unit))
                drawRoundRect(shapeFill, p(5f, 14f), s(30f, 13f), CornerRadius(4.5f * unit))
                drawRoundRect(ink.copy(alpha = .5f), p(5f, 14f), s(30f, 13f), CornerRadius(4.5f * unit), style = Stroke(1.2f * unit))
                drawLine(Color.White.copy(alpha = .55f), p(9f, 17.5f), p(18f, 17.5f), 1.6f * unit, StrokeCap.Round)
            }
            IconShape.DRAGEE -> {
                drawCircle(ink.copy(alpha = .22f), 10.5f * unit, p(20f, 21.6f))
                drawCircle(Brush.radialGradient(listOf(highlight, fill), p(20f, 20f), 10.5f * unit), 10.5f * unit, p(20f, 20f))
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
    modifier: Modifier = Modifier, cornerRadius: Dp = 19.dp, color: Color? = null,
    shadowElevation: Dp = 0.dp, content: @Composable ColumnScope.() -> Unit,
) {
    Surface(modifier.fillMaxWidth(), shape = RoundedCornerShape(cornerRadius),
        color = color ?: MaterialTheme.colorScheme.surface, shadowElevation = shadowElevation,
        border = LocalForest.current.border) {
        Column(content = content)
    }
}

/** Static Quiet Forest backdrop: gradient sky, sun that tracks day progress, layered ridges. */
@Composable
internal fun ForestLandscape(modifier: Modifier = Modifier, level: Float = 0f, animate: Boolean = true) {
    val transition = rememberInfiniteTransition(label = "forest sparkles")
    val sparkleTime by transition.animateFloat(
        0f, 1f, infiniteRepeatable(tween(3600, easing = LinearEasing), RepeatMode.Reverse), label = "sparkle time",
    )
    val forest = LocalForest.current
    val dark = forest.dark
    fun tone(day: Long, night: Long) = forest.tint(Color(if (dark) night else day))
    val skyTop = tone(0xFFD5EBE4, 0xFF102A31)
    val horizon = tone(0xFFFFE4BA, 0xFF48647A)
    val skyBase = tone(0xFFF2BE8E, 0xFF765F72)
    val sunlight = tone(0xFFFFF9DA, 0xFFFFEBCC)
    val farRidge = tone(0xFFB9CBB7, 0xFF435568)
    val nearRidge = tone(0xFF85ADA0, 0xFF2F4854)
    val farTrees = tone(0xFF497F71, 0xFF1C3842)
    val nearTrees = tone(0xFF174B40, 0xFF0E292B)
    val shadow = tone(0xFF0D372E, 0xFF0A2B29)
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        drawRect(Brush.verticalGradient(listOf(skyTop, horizon, skyBase)))
        val sun = Offset(w * (.58f + .15f * level.coerceIn(0f, 1f)), h * .24f)
        drawCircle(Brush.radialGradient(listOf(sunlight.copy(.82f), Color.Transparent), sun, w * .33f), w * .33f, sun)
        drawCircle(sunlight, w * .089f, sun)
        for (i in 1..3) drawCircle(sunlight.copy(.38f), w * (.09f + i * .024f), sun, style = Stroke(.7.dp.toPx()))
        val random = Random(81)
        if (dark) repeat(48) {
            drawCircle(sunlight.copy(random.nextFloat() * .65f), (.4f + random.nextFloat() * .7f).dp.toPx(),
                Offset(w * random.nextFloat(), h * .5f * random.nextFloat()))
        }
        fun ridge(y: Float, depth: Float, phase: Double, color: Color, trees: Boolean) {
            fun top(x: Float) = h * (y + depth * (kotlin.math.sin(x * 6.8 + phase) * .61 +
                kotlin.math.cos(x * 13.0 + phase) * .29 + kotlin.math.sin(x * 31.0 + phase) * .1 +
                kotlin.math.sin(x * 87.0) * .028)).toFloat()
            val path = Path().apply {
                moveTo(0f, h)
                for (i in 0..200) lineTo(w * i / 200f, top(i / 200f))
                lineTo(w, h)
                close()
            }
            drawPath(path, color)
            if (trees) repeat(165) {
                val x = random.nextFloat()
                val treeH = h * (.012f + random.nextFloat() * .075f) * (.45f + kotlin.math.abs(x - .5f) * 2)
                val root = top(x) + treeH * .12f
                val left = x * w
                drawPath(Path().apply {
                    repeat(4) { b ->
                        val base = root - treeH * (3 - b) * .19f
                        val r = treeH * (.067f + b * .03f)
                        moveTo(left - r, base)
                        lineTo(left, base - treeH * .44f)
                        lineTo(left + r, base)
                        close()
                    }
                }, color)
            }
        }
        ridge(.59f, .11f, 1.0, farRidge, false)
        ridge(.65f, .12f, 4.0, nearRidge, false)
        ridge(.73f, .15f, 5.4, farTrees, true)
        ridge(.81f, .13f, 3.4, nearTrees, true)
        val sparkleRandom = Random(4242)
        val t = if (animate) sparkleTime else .35f
        repeat(27) { i ->
            val x = sparkleRandom.nextFloat() * w
            val y = h * (.30f + .55f * sparkleRandom.nextFloat())
            val phase = kotlin.math.sin(t * 6.28318f + i * 1.7f)
            val alpha = ((if (animate) .35f + .6f * kotlin.math.abs(phase) else .5f)).coerceIn(0f, .95f)
            val color = if (y < h * .55f) sunlight else Color.White
            if (i % 3 == 0) {
                val r = (2.4f + sparkleRandom.nextFloat() * 3f).dp.toPx() * (0.75f + 0.3f * phase)
                val star = Path().apply {
                    moveTo(x, y - r)
                    quadraticBezierTo(x, y, x + r, y)
                    quadraticBezierTo(x, y, x, y + r)
                    quadraticBezierTo(x, y, x - r, y)
                    quadraticBezierTo(x, y, x, y - r)
                    close()
                }
                drawPath(star, color.copy(alpha = alpha))
            } else {
                drawCircle(color.copy(alpha = alpha), (0.8f + sparkleRandom.nextFloat() * 1.4f).dp.toPx(), Offset(x, y))
            }
        }
        drawRect(Brush.verticalGradient(listOf(Color.Transparent, shadow.copy(.87f)), h * .55f, h))
    }
}

@Composable
fun SettingRow(title: String, value: String? = null, enabled: Boolean = true, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .heightIn(min = 56.dp).padding(horizontal = 15.dp, vertical = 9.dp),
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
            .heightIn(min = 56.dp).padding(horizontal = 15.dp, vertical = 5.dp),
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
fun RowDivider() = HorizontalDivider(Modifier.padding(horizontal = 15.dp), thickness = LocalForest.current.stroke,
    color = MaterialTheme.colorScheme.outlineVariant)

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
                }.heightIn(min = LocalForest.current.target), verticalAlignment = Alignment.CenterVertically) {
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
fun pickerTheme(): Int = if (LocalForest.current.dark) R.style.PickerDark else R.style.PickerLight

fun datePicker(context: android.content.Context, theme: Int, date: LocalDate, onResult: (LocalDate) -> Unit) =
    DatePickerDialog(context, theme, { _, year, month, day -> onResult(LocalDate.of(year, month + 1, day)) },
        date.year, date.monthValue - 1, date.dayOfMonth).apply {
        datePicker.minDate = LocalDate.of(1900, 1, 1).atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
    }.show()

fun timePicker(context: android.content.Context, theme: Int, time: LocalTime, onResult: (LocalTime) -> Unit) =
    TimePickerDialog(context, theme, { _, hour, minute -> onResult(LocalTime.of(hour, minute)) },
        time.hour, time.minute, DateFormat.is24HourFormat(context)).show()
