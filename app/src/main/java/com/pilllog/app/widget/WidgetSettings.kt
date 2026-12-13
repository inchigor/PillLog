package com.pilllog.app.widget

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException

private val Context.widgetStore by preferencesDataStore("widget")
private val styleKey = stringPreferencesKey("style")
private val opacityKey = intPreferencesKey("opacity_percent")
private val textSizeKey = stringPreferencesKey("text_size")
internal const val MIN_OPACITY = 0

internal enum class WidgetStyle { AUTO, LIGHT, DARK }

internal enum class WidgetTextSize(val scale: Float) { SMALL(0.85f), NORMAL(1f), LARGE(1.2f) }

internal data class WidgetSettings(
    val style: WidgetStyle = WidgetStyle.AUTO,
    val opacityPercent: Int = 100,
    val textSize: WidgetTextSize = WidgetTextSize.NORMAL,
)

internal val Context.widgetSettings
    get() = widgetStore.data.map { prefs ->
        WidgetSettings(
            WidgetStyle.entries.firstOrNull { it.name == prefs[styleKey] } ?: WidgetStyle.AUTO,
            (prefs[opacityKey] ?: 100).coerceIn(MIN_OPACITY, 100),
            WidgetTextSize.entries.firstOrNull { it.name == prefs[textSizeKey] } ?: WidgetTextSize.NORMAL,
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

internal data class WidgetPalette(val background: Int, val primary: Int, val text: Int, val onPrimary: Int)

internal fun widgetPalette(style: WidgetStyle, night: Boolean, opacityPercent: Int): WidgetPalette {
    val dark = style == WidgetStyle.DARK || (style == WidgetStyle.AUTO && night)
    val alpha = (opacityPercent.coerceIn(MIN_OPACITY, 100) * 255 + 50) / 100
    // Match widget_background, widget_primary and widget_text in values[-night].
    return if (dark) WidgetPalette((alpha shl 24) or 0x222720, 0xFFA9CDB1.toInt(), 0xFFE8ECE4.toInt(), 0xFF222720.toInt())
    else WidgetPalette((alpha shl 24) or 0xF6F3ED, 0xFF42654F.toInt(), 0xFF252921.toInt(), 0xFFF6F3ED.toInt())
}
