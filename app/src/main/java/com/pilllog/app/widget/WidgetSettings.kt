package com.pilllog.app.widget

import android.content.Context
import androidx.compose.ui.graphics.toArgb
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.pilllog.app.DisplayOptions
import com.pilllog.app.DisplayStyle
import com.pilllog.app.PillLogApplication
import com.pilllog.app.Readability
import com.pilllog.app.ReadabilitySettings
import com.pilllog.app.ui.ForestTokens
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import java.io.IOException

private val Context.widgetStore by preferencesDataStore("widget")
private val styleKey = stringPreferencesKey("style")
private val opacityKey = intPreferencesKey("opacity_percent")
private val textSizeKey = stringPreferencesKey("text_size")
private val lastTakenNameKey = stringPreferencesKey("last_taken_name")
private val lastTakenAmountKey = stringPreferencesKey("last_taken_amount")
private val lastTakenScheduledKey = longPreferencesKey("last_taken_scheduled_ms")
private val lastTakenMarkedKey = longPreferencesKey("last_taken_marked_ms")
private val lastTakenIdKey = stringPreferencesKey("last_taken_id")
private val lastTakenTokenKey = stringPreferencesKey("last_taken_token")
internal const val MIN_OPACITY = 0

internal enum class WidgetStyle { AUTO, LIGHT, DARK }

internal enum class WidgetTextSize(val scale: Float) {
    EXTRA_SMALL(0.7f), SMALL(0.85f), NORMAL(1f), LARGE(1.2f)
}

// Brief on-widget confirmation after a tap, so an accidental second tap
// cannot mark the next intake before the user notices.
internal const val WIDGET_TAKEN_WINDOW_MS = 5_000L

internal data class WidgetTakenConfirmation(
    val name: String,
    val amount: String,
    val scheduledAtMillis: Long,
    val markedAtMillis: Long,
    val eventId: String = "",
    val undoToken: String = "",
) {
    fun isFresh(nowMillis: Long): Boolean =
        nowMillis - markedAtMillis in 0 until WIDGET_TAKEN_WINDOW_MS
}

internal data class WidgetSettings(
    val style: WidgetStyle = WidgetStyle.AUTO,
    val opacityPercent: Int = 100,
    val textSize: WidgetTextSize = WidgetTextSize.NORMAL,
    val lastTaken: WidgetTakenConfirmation? = null,
    val readability: Readability = Readability.NORMAL,
    val displayStyle: DisplayStyle = DisplayStyle.FOREST,
) {
    val paper get() = displayStyle == DisplayStyle.PAPER
}

// The widget owns the light/dark override only. The preview and both providers
// follow the same interface preferences as the rest of the app.
internal val PillLogApplication.widgetSettings
    get() = widgetPreferences.withDisplaySettings(readability)

internal fun Flow<WidgetSettings>.withDisplaySettings(readability: ReadabilitySettings) =
    combine(this, readability.mode, readability.options) { widget, mode, options ->
        widget.copy(readability = mode, displayStyle = options.style)
    }.distinctUntilChanged()

private val Context.widgetPreferences
    get() = widgetStore.data.map { prefs ->
        val takenName = prefs[lastTakenNameKey]
        val takenMarked = prefs[lastTakenMarkedKey] ?: 0L
        WidgetSettings(
            WidgetStyle.entries.firstOrNull { it.name == prefs[styleKey] } ?: WidgetStyle.AUTO,
            (prefs[opacityKey] ?: 100).coerceIn(MIN_OPACITY, 100),
            WidgetTextSize.entries.firstOrNull { it.name == prefs[textSizeKey] } ?: WidgetTextSize.NORMAL,
            if (takenName != null && takenMarked > 0) WidgetTakenConfirmation(
                takenName,
                prefs[lastTakenAmountKey] ?: "",
                prefs[lastTakenScheduledKey] ?: 0L,
                takenMarked,
                prefs[lastTakenIdKey].orEmpty(),
                prefs[lastTakenTokenKey].orEmpty(),
            ) else null,
        )
    }.catch { if (it is IOException) emit(WidgetSettings()) else throw it }

internal suspend fun Context.setWidgetStyle(style: WidgetStyle) {
    widgetStore.edit { it[styleKey] = style.name }
}

internal suspend fun Context.setWidgetOpacity(percent: Int) {
    widgetStore.edit { it[opacityKey] = percent.coerceIn(MIN_OPACITY, 100) }
}

internal suspend fun Context.setWidgetTextSize(size: WidgetTextSize) {
    widgetStore.edit { it[textSizeKey] = size.name }
}

internal suspend fun Context.setWidgetTakenConfirmation(confirmation: WidgetTakenConfirmation?, expectedToken: String? = null) {
    widgetStore.edit { prefs ->
        if (expectedToken != null && prefs[lastTakenTokenKey].orEmpty() != expectedToken) return@edit
        if (confirmation == null) {
            prefs.remove(lastTakenNameKey)
            prefs.remove(lastTakenAmountKey)
            prefs.remove(lastTakenScheduledKey)
            prefs.remove(lastTakenMarkedKey)
            prefs.remove(lastTakenIdKey)
            prefs.remove(lastTakenTokenKey)
        } else {
            prefs[lastTakenNameKey] = confirmation.name
            prefs[lastTakenAmountKey] = confirmation.amount
            prefs[lastTakenScheduledKey] = confirmation.scheduledAtMillis
            prefs[lastTakenMarkedKey] = confirmation.markedAtMillis
            prefs[lastTakenIdKey] = confirmation.eventId
            prefs[lastTakenTokenKey] = confirmation.undoToken
        }
    }
}

internal data class WidgetPalette(
    val background: Int, val primary: Int, val text: Int, val onPrimary: Int,
    val secondaryText: Int, val timeBackground: Int, val amountBackground: Int,
    val dark: Boolean, val mode: Readability, val paper: Boolean, val rule: Int,
)

internal fun widgetPalette(
    style: WidgetStyle, night: Boolean, opacityPercent: Int, mode: Readability = Readability.NORMAL,
    displayStyle: DisplayStyle = DisplayStyle.FOREST,
): WidgetPalette {
    val dark = style == WidgetStyle.DARK || (style == WidgetStyle.AUTO && night)
    val alpha = (opacityPercent.coerceIn(MIN_OPACITY, 100) * 255 + 50) / 100
    val forest = ForestTokens(dark, mode, DisplayOptions(style = displayStyle))
    val colors = forest.colors
    return WidgetPalette(
        (alpha shl 24) or (colors.background.toArgb() and 0x00FFFFFF),
        colors.primary.toArgb(), colors.onSurface.toArgb(), colors.onPrimary.toArgb(),
        colors.onSurfaceVariant.toArgb(),
        (if (forest.paper || forest.high) colors.surface else colors.primaryContainer).toArgb(),
        (if (forest.paper || forest.high) colors.surface else forest.successSurface).toArgb(),
        dark, mode, forest.paper,
        if (forest.paper) colors.outlineVariant.toArgb() else (colors.primary.toArgb() and 0x00FFFFFF) or 0x38000000,
    )
}
