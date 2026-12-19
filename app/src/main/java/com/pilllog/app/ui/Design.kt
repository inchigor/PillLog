package com.pilllog.app.ui

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.format.DateFormat
import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pilllog.app.DisplayOptions
import com.pilllog.app.DisplayStyle
import com.pilllog.app.PillLogApplication
import com.pilllog.app.R
import com.pilllog.app.Readability
import com.pilllog.app.data.AlertMode
import com.pilllog.app.data.Form
import com.pilllog.app.data.IconShape
import com.pilllog.app.data.defaultIcon
import com.pilllog.app.data.quantityString
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

internal class ForestTokens(
    val dark: Boolean, val mode: Readability, val options: DisplayOptions = DisplayOptions(),
    val winter: Boolean = false,
) {
    val paper = options.style == DisplayStyle.PAPER
    val high = mode == Readability.HIGH
    val bold = high || options.bold
    val clearBorders = high || options.borders
    val target = if (bold || clearBorders) 56.dp else 48.dp
    val stroke = if (clearBorders) 2.dp else 1.dp
    val radius = if (paper) 4.dp else 20.dp
    val gutter = if (paper) 20.dp else 15.dp
    val elevation = if (paper) 0.dp else 5.dp

    fun tint(color: Color): Color {
        if (mode != Readability.SOFT) return color
        val gray = .30f * color.red + .59f * color.green + .11f * color.blue
        return lerp(color, Color(gray, gray, gray, color.alpha), .52f)
    }

    fun tone(day: Long, night: Long) = tint(Color(if (dark) night else day))
    private val accent = when {
        paper && high -> tone(0xFF79210B, 0xFFFFB79F)
        paper -> tone(0xFFA43721, 0xFFFFA087)
        high -> tone(0xFF003F30, 0xFFA2FFDC)
        else -> tone(0xFF12604E, 0xFF99E5C5)
    }
    private val background = when {
        high -> tone(0xFFFFFFFF, 0xFF070908)
        paper -> tone(0xFFFBF5E9, 0xFF211E1C)
        else -> tone(0xFFF2F6F2, 0xFF101E1B)
    }
    private val surface = when {
        high -> tone(0xFFFFFFFF, 0xFF121514)
        paper -> tone(0xFFF3E9D9, 0xFF302B27)
        else -> tone(0xFFFFFFFF, 0xFF1B302B)
    }
    private val ink = when {
        high -> tone(0xFF080F13, 0xFFFFFFFF)
        paper -> tone(0xFF2A2621, 0xFFFFF2DC)
        else -> tone(0xFF10382F, 0xFFF1FFF8)
    }
    private val secondary = when {
        high -> ink
        paper -> tone(0xFF50443B, 0xFFE2D4C3)
        else -> tone(0xFF405852, 0xFFC1D6D0)
    }
    private val onAccent = if (paper && dark) background else tone(0xFFFFFFFF, 0xFF092C22)
    private val selected = if (paper) lerp(background, accent, if (high) .15f else .10f)
        else tone(0xFFD9EEE4, 0xFF24483D)
    private val outline = when {
        high -> ink
        paper -> tone(0xFF78695B, 0xFFBEAA98)
        else -> tone(0xFF647B73, 0xFFA3B9B1)
    }
    private val boundary = when {
        paper -> ink.copy(alpha = if (clearBorders) .75f else .32f)
        high -> ink
        else -> tone(0xFFCEDCD6, 0xFF446159)
    }
    val border = BorderStroke(stroke, if (paper) boundary else ink.copy(alpha = if (clearBorders) .75f else .065f))
    val shadow = tone(0xFF0D372E, 0xFF0A2B29)
    val trackStart = tone(0xFFAAE8BF, 0xFF9DECD3)
    val trackEnd = tone(0xFFFFE09E, 0xFFFFE1A3)
    val taken = tone(0xFF155E45, 0xFFA3F1D0)
    val waiting = secondary
    val overdue = tone(0xFF783D06, 0xFFFFD193)
    val skipped = tone(0xFF794033, 0xFFFFC1AA)
    val successSurface = tone(0xFFE5F4EC, 0xFF193A32)
    private val base = (if (dark) darkColorScheme() else lightColorScheme()).copy(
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
    val colors = if (!paper) base else base.copy(
        surfaceVariant = surface, surfaceContainerLowest = background,
        surfaceContainer = surface, surfaceContainerHigh = surface, surfaceContainerHighest = surface,
        surfaceBright = tone(0xFFFFFBF4, 0xFF413934), surfaceDim = tone(0xFFE6DBCB, 0xFF1B1715),
        inversePrimary = tone(0xFFFFA087, 0xFFA43721),
    )
    val cardColor = if (paper) lerp(colors.background, colors.surface, .46f) else colors.surface
}

internal val LocalForest = staticCompositionLocalOf { ForestTokens(false, Readability.NORMAL) }

internal fun ForestTokens.textStyle(size: Int, weight: Int, family: FontFamily? = null) =
    TextStyle(
        fontFamily = family, fontWeight = FontWeight(if (bold) 700 else weight),
        fontSize = size.sp, lineHeight = (size * 1.23f).sp,
        letterSpacing = (if (size >= 27) -.75f else 0f).sp,
    )

private fun ForestTokens.typography(): Typography {
    val titleFont = if (paper) FontFamily.Serif else null
    return Typography(
        displayLarge = textStyle(34, 700), displayMedium = textStyle(32, 700), displaySmall = textStyle(30, 700),
        headlineLarge = textStyle(34, 700), headlineMedium = textStyle(27, 700), headlineSmall = textStyle(23, 700, titleFont),
        titleLarge = textStyle(20, if (paper) 500 else 650, titleFont),
        titleMedium = textStyle(19, 650, titleFont), titleSmall = textStyle(16, 600),
        bodyLarge = textStyle(16, 500), bodyMedium = textStyle(15, 400), bodySmall = textStyle(14, 400),
        labelLarge = textStyle(15, 600), labelMedium = textStyle(13, 600), labelSmall = textStyle(13, 500),
    )
}

@Composable
fun PillTheme(darkMode: Boolean, content: @Composable () -> Unit) {
    val app = LocalContext.current.applicationContext as PillLogApplication
    val mode by app.readability.mode.collectAsStateWithLifecycle(Readability.NORMAL)
    val options by app.readability.options.collectAsStateWithLifecycle(DisplayOptions())
    val winter by app.seasonalSnow.enabled.collectAsStateWithLifecycle(false)
    ForestTheme(darkMode, mode, options, winter, content)
}

@Composable
internal fun ForestTheme(
    darkMode: Boolean, mode: Readability, options: DisplayOptions = DisplayOptions(),
    winter: Boolean = false, content: @Composable () -> Unit,
) {
    val tokens = remember(darkMode, mode, options, winter) { ForestTokens(darkMode, mode, options, winter) }
    val typography = remember(tokens.bold, tokens.paper) { tokens.typography() }
    val motion = options.motion && mode == Readability.NORMAL && !tokens.bold && !tokens.clearBorders && systemMotion()
    CompositionLocalProvider(LocalForest provides tokens, LocalMinimumInteractiveComponentSize provides tokens.target,
        LocalMotion provides motion) {
        val shape = RoundedCornerShape(tokens.radius)
        val shapes = if (tokens.paper) Shapes(small = shape, medium = shape, large = shape, extraLarge = shape)
            else Shapes(large = shape)
        MaterialTheme(colorScheme = tokens.colors, typography = typography, shapes = shapes, content = content)
    }
}

private val LocalMotion = staticCompositionLocalOf { false }

@Composable
internal fun animationsEnabled() = LocalMotion.current

@Composable
private fun systemMotion(): Boolean {
    val resolver = LocalContext.current.contentResolver
    val key = Settings.Global.ANIMATOR_DURATION_SCALE
    fun enabled() = Settings.Global.getFloat(resolver, key, 1f) > 0f
    var active by remember(resolver) { mutableStateOf(enabled()) }
    DisposableEffect(resolver) {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) { active = enabled() }
        }
        resolver.registerContentObserver(Settings.Global.getUriFor(key), false, observer)
        onDispose { resolver.unregisterContentObserver(observer) }
    }
    return active
}

@Composable fun successInk() = LocalForest.current.taken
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
    Form.SCOOP -> R.string.form_scoop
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
    IconShape.SCOOP -> R.string.icon_scoop
    IconShape.OTHER -> R.string.form_other
}

@Composable
fun FormIcon(form: Form, index: Int, size: Int = 40, cornerRadius: Dp = 13.dp, iconShape: IconShape? = null) {
    val isDark = LocalForest.current.dark
    val base = LocalForest.current.tint(medicationColor(index))
    val showTile = !LocalForest.current.paper
    val tileTint = if (base == Color.White) Color(0xFF8A968E) else base
    val tile = tileTint.copy(alpha = if (isDark) .32f else .14f)
    val fill = if (base == Color.White) Color(0xFFC9D4CE) else base
    val ink = if (base == Color.White) Color(0xFF68716B)
        else if (isDark) lerp(base, Color.White, .45f) else lerp(base, Color(0xFF182820), .42f)
    val detail = when {
        base == Color.White -> Color(0xFF68716B)
        base.luminance() >= .30f -> lerp(base, Color(0xFF182820), .62f)
        else -> lerp(base, Color.White, .75f)
    }
    val highlight = lerp(fill, Color.White, .70f)
    val glint = Color.White.copy(alpha = .32f)
    val shade = lerp(fill, Color.Black, .18f)
    val shapeBrush = Brush.verticalGradient(listOf(highlight, fill))
    Canvas(Modifier.size(size.dp)) {
        val unit = this.size.width / 40
        fun p(x: Float, y: Float) = Offset(x * unit, y * unit)
        fun s(w: Float, h: Float) = Size(w * unit, h * unit)
        val line = 1.7f * unit
        if (showTile) drawRoundRect(tile, cornerRadius = CornerRadius(cornerRadius.toPx()))
        when (iconShape ?: form.defaultIcon) {
            IconShape.CAPSULE -> rotate(-38f) {
                val capsule = s(28f, 13.4f)
                val radius = CornerRadius(6.7f * unit)
                val origin = p(6f, 13.3f)
                drawRoundRect(shade.copy(.36f), origin + p(0f, 2f), capsule, radius)
                drawRoundRect(Brush.verticalGradient(listOf(Color.White, highlight), 13 * unit, 27 * unit),
                    origin, capsule, radius)
                clipRect(left = 20 * unit) {
                    drawRoundRect(Brush.verticalGradient(listOf(lerp(fill, Color.White, .28f), fill, shade),
                        13 * unit, 27 * unit), origin, capsule, radius)
                }
                drawRoundRect(shade.copy(.4f), origin, capsule, radius, style = Stroke(.55f * unit))
                drawLine(glint, p(11f, 16f), p(28f, 16f), 1.1f * unit, StrokeCap.Round)
            }
            IconShape.SCORED, IconShape.ROUND -> rotate(-38f) {
                drawCircle(shade, 10.7f * unit, center + p(0f, 2f))
                drawCircle(Brush.verticalGradient(listOf(highlight, fill), 9 * unit, 32 * unit), 10.7f * unit)
                if ((iconShape ?: form.defaultIcon) == IconShape.SCORED) {
                    drawLine(shade.copy(.7f), p(10f, 20f), p(30f, 20f), 1.4f * unit)
                    drawLine(highlight, p(10f, 20.7f), p(30f, 20.7f), .7f * unit)
                }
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
                drawCircle(glint, 1.5f * unit, p(16.8f, 24.5f))
            }
            IconShape.SPRAY -> {
                drawRoundRect(shade.copy(alpha = .30f), p(15f, 17.6f), s(13f, 15f), CornerRadius(3 * unit))
                drawRoundRect(shapeBrush, p(15f, 16f), s(13f, 15f), CornerRadius(3 * unit))
                drawRoundRect(ink.copy(alpha = .5f), p(15f, 16f), s(13f, 15f), CornerRadius(3 * unit), style = Stroke(1.2f * unit))
                drawLine(glint, p(17.8f, 19f), p(17.8f, 28f), 1.8f * unit, StrokeCap.Round)
                drawLine(ink, p(21f, 15f), p(21f, 10f), line, StrokeCap.Round)
                drawLine(ink, p(13f, 10f), p(24f, 10f), line, StrokeCap.Round)
                drawCircle(ink, unit, p(9f, 8f))
                drawCircle(ink, unit, p(8f, 13f))
            }
            IconShape.INJECTION -> rotate(42f) {
                drawRoundRect(shapeBrush, p(16f, 12f), s(8f, 13f), CornerRadius(unit))
                drawRoundRect(ink.copy(alpha = .5f), p(16f, 12f), s(8f, 13f), CornerRadius(unit), style = Stroke(1.2f * unit))
                drawLine(ink, p(20f, 25f), p(20f, 32f), line, StrokeCap.Round)
                drawLine(ink, p(20f, 8f), p(20f, 12f), line, StrokeCap.Round)
                drawLine(ink, p(16f, 8f), p(24f, 8f), line, StrokeCap.Round)
                drawLine(detail, p(17f, 19f), p(21f, 19f), line, StrokeCap.Round)
            }
            IconShape.OVAL -> rotate(-38f) {
                drawOval(shade.copy(alpha = .30f), p(6f, 14.8f), s(28f, 15f))
                drawOval(shapeBrush, p(6f, 13f), s(28f, 15f))
                drawOval(ink.copy(alpha = .5f), p(6f, 13f), s(28f, 15f), style = Stroke(1.2f * unit))
                drawOval(glint, p(10f, 15.5f), s(7f, 3.4f))
            }
            IconShape.OBLONG -> rotate(-38f) {
                drawRoundRect(shade.copy(alpha = .30f), p(5f, 15.8f), s(30f, 13f), CornerRadius(4.5f * unit))
                drawRoundRect(shapeBrush, p(5f, 14f), s(30f, 13f), CornerRadius(4.5f * unit))
                drawRoundRect(ink.copy(alpha = .5f), p(5f, 14f), s(30f, 13f), CornerRadius(4.5f * unit), style = Stroke(1.2f * unit))
                drawLine(glint, p(9f, 17.5f), p(18f, 17.5f), 1.6f * unit, StrokeCap.Round)
            }
            IconShape.DRAGEE -> {
                drawCircle(shade.copy(alpha = .30f), 10.5f * unit, p(20f, 21.6f))
                drawCircle(Brush.verticalGradient(listOf(highlight, fill), 9 * unit, 31 * unit), 10.5f * unit, p(20f, 20f))
                drawOval(glint, p(15f, 15f), s(5f, 3f))
            }
            IconShape.POWDER -> {
                val packet = Path().apply {
                    moveTo(11 * unit, 9 * unit)
                    lineTo(29 * unit, 9 * unit)
                    lineTo(31 * unit, 31 * unit)
                    lineTo(9 * unit, 31 * unit)
                    close()
                }
                drawPath(packet, shapeBrush)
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
                clipRect(top = 21 * unit) { drawPath(glass, shapeBrush) }
                drawPath(glass, ink, style = Stroke(line))
                drawLine(detail, p(14f, 21f), p(26f, 21f), line)
            }
            IconShape.BOTTLE -> rotate(-9f) {
                drawRoundRect(shade, p(15f, 6f), s(10f, 6f), CornerRadius(2 * unit))
                drawRoundRect(Brush.horizontalGradient(listOf(shade, fill, shade)), p(11f, 12f),
                    s(18f, 22f), CornerRadius(4 * unit))
                drawRect(highlight, p(11f, 18f), s(18f, 10f))
                drawCircle(fill, 2.7f * unit, p(20f, 23f))
            }
            IconShape.SCOOP -> {
                // A measuring scoop: cup with powder, rim and a handle.
                val cup = Path().apply {
                    moveTo(9 * unit, 18 * unit)
                    lineTo(27 * unit, 18 * unit)
                    quadraticTo(27 * unit, 31 * unit, 18 * unit, 31 * unit)
                    quadraticTo(9 * unit, 31 * unit, 9 * unit, 18 * unit)
                    close()
                }
                drawPath(cup, shapeBrush)
                drawPath(cup, ink, style = Stroke(line))
                drawOval(highlight, p(9.6f, 17.5f), s(16.8f, 2.4f))
                drawLine(shade.copy(alpha = .45f), p(18f, 20f), p(18f, 29.5f), 1.1f * unit, StrokeCap.Round)
                drawLine(ink, p(26.5f, 16.5f), p(33f, 9f), 2.4f * unit, StrokeCap.Round)
                drawLine(glint, p(27f, 15.6f), p(31.5f, 10.1f), .9f * unit, StrokeCap.Round)
                listOf(p(12.5f, 14f), p(17f, 10.5f), p(21.5f, 14f)).forEach { drawCircle(detail, 1.1f * unit, it) }
            }
            IconShape.OTHER -> {
                drawRoundRect(shapeBrush, p(10f, 10f), s(20f, 20f), CornerRadius(6 * unit))
                drawRoundRect(ink, p(10f, 10f), s(20f, 20f), CornerRadius(6 * unit), style = Stroke(line))
                drawLine(detail, p(15f, 20f), p(25f, 20f), line, StrokeCap.Round)
                drawLine(detail, p(20f, 15f), p(20f, 25f), line, StrokeCap.Round)
            }
        }
    }
}

@Composable
fun PillTopBar(title: String, onBack: () -> Unit) {
    val forest = LocalForest.current
    if (forest.paper) {
        Column(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 16.dp)) {
            Row(Modifier.heightIn(min = forest.target), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                IconButton(onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back), tint = forest.colors.primary)
                }
                Text(title, Modifier.weight(1f).padding(vertical = 8.dp),
                    style = forest.textStyle(if (largeText()) 22 else 30, 500, FontFamily.Serif))
            }
            HorizontalDivider(thickness = forest.stroke, color = forest.colors.onBackground)
        }
        return
    }
    Surface(color = MaterialTheme.colorScheme.background) {
        Row(
            Modifier.fillMaxWidth().statusBarsPadding().padding(start = 5.dp, end = 10.dp).heightIn(min = 56.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back))
            }
            Text(title, Modifier.weight(1f).padding(vertical = 8.dp), style = MaterialTheme.typography.titleLarge)
        }
    }
}

@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    if (LocalForest.current.paper) PaperHeading(text, modifier)
    else Text(text, modifier, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onBackground)
}

@Composable
fun GroupCard(
    modifier: Modifier = Modifier, cornerRadius: Dp = LocalForest.current.radius, color: Color? = null,
    shadowElevation: Dp = 0.dp, content: @Composable ColumnScope.() -> Unit,
) {
    val forest = LocalForest.current
    Surface(modifier.fillMaxWidth(), shape = RoundedCornerShape(if (forest.paper) forest.radius else cornerRadius),
        color = color ?: forest.cardColor, shadowElevation = shadowElevation,
        border = LocalForest.current.border) {
        Column(content = content)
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
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null,
            tint = if (LocalForest.current.paper && enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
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
        val colors = MaterialTheme.colorScheme
        if (LocalForest.current.paper) Switch(checked, onCheckedChange = null, colors = SwitchDefaults.colors(
            checkedTrackColor = colors.primary, checkedThumbColor = colors.onPrimary,
            uncheckedTrackColor = colors.surface, uncheckedThumbColor = colors.onSurfaceVariant,
            uncheckedBorderColor = colors.onSurfaceVariant,
        )) else Switch(checked, onCheckedChange = null, thumbContent = if (checked) {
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
    PillAlertDialog(onDismissRequest = onDismiss, title = { Text(title) }, text = {
        val forest = LocalForest.current
        Column(Modifier.fillMaxWidth().dialogBodyScroll().selectableGroup()) {
            values.forEach { value ->
                val shape = RoundedCornerShape(if (forest.paper) forest.radius else 10.dp)
                Row(Modifier.fillMaxWidth().clip(shape).selectable(value == current, role = Role.RadioButton) {
                    onSelect(value)
                    onDismiss()
                }.heightIn(min = LocalForest.current.target), verticalAlignment = Alignment.CenterVertically) {
                    if (forest.paper) {
                        val active = value == current
                        Text(label(value), Modifier.weight(1f).padding(vertical = 6.dp),
                            color = if (active) forest.colors.primary else forest.colors.onSurface,
                            style = forest.textStyle(16, if (active) 700 else 450))
                    }
                    RadioButton(selected = value == current, onClick = null, modifier = Modifier.padding(horizontal = 12.dp))
                    if (!forest.paper) Text(label(value), Modifier.weight(1f).padding(end = 8.dp, top = 6.dp, bottom = 6.dp))
                }
                if (forest.paper) HorizontalDivider(thickness = forest.stroke, color = forest.colors.outlineVariant)
            }
        }
    }, confirmButton = { DialogAction(onDismiss, primary = false) { Text(stringResource(R.string.cancel)) } })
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
fun pickerTheme(): Int {
    val forest = LocalForest.current
    return when {
        forest.paper && forest.dark -> R.style.PaperPickerDark
        forest.paper -> R.style.PaperPickerLight
        forest.dark -> R.style.PickerDark
        else -> R.style.PickerLight
    }
}

fun datePicker(context: android.content.Context, theme: Int, date: LocalDate, onResult: (LocalDate) -> Unit) =
    DatePickerDialog(context, theme, { _, year, month, day -> onResult(LocalDate.of(year, month + 1, day)) },
        date.year, date.monthValue - 1, date.dayOfMonth).apply {
        datePicker.minDate = LocalDate.of(1900, 1, 1).atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
    }.show()

fun timePicker(context: android.content.Context, theme: Int, time: LocalTime, onResult: (LocalTime) -> Unit) =
    TimePickerDialog(context, theme, { _, hour, minute -> onResult(LocalTime.of(hour, minute)) },
        time.hour, time.minute, DateFormat.is24HourFormat(context)).show()
