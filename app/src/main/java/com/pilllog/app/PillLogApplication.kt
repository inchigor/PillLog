package com.pilllog.app

import android.app.Application
import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.room.Room
import com.pilllog.app.data.MIGRATION_1_2
import com.pilllog.app.data.MIGRATION_2_3
import com.pilllog.app.data.MIGRATION_3_4
import com.pilllog.app.data.MIGRATION_4_5
import com.pilllog.app.data.MIGRATION_5_6
import com.pilllog.app.data.MIGRATION_6_7
import com.pilllog.app.data.MIGRATION_7_8
import com.pilllog.app.data.MIGRATION_8_9
import com.pilllog.app.data.MIGRATION_9_10
import com.pilllog.app.data.MIGRATION_10_11
import com.pilllog.app.data.MIGRATION_11_12
import com.pilllog.app.data.MIGRATION_12_13
import com.pilllog.app.data.MIGRATION_13_14
import com.pilllog.app.data.MIGRATION_14_15
import com.pilllog.app.data.LocalBackups
import com.pilllog.app.data.HistoryPreferences
import com.pilllog.app.data.PillDatabase
import com.pilllog.app.data.PillRepository
import com.pilllog.app.reminder.Reminders
import com.pilllog.app.reminder.LowStockAlerts
import com.pilllog.app.security.AppLock
import com.pilllog.app.widget.IntakeWidget
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException
import java.time.DayOfWeek
import kotlinx.serialization.json.Json
import kotlinx.serialization.SerializationException

private val Context.deviceSettings by preferencesDataStore("interface")
private val historyKey = stringPreferencesKey("history_cards")

enum class Readability { NORMAL, HIGH, SOFT }

internal enum class DisplayStyle { FOREST, PAPER }

internal data class DisplayOptions(
    val bold: Boolean = false,
    val borders: Boolean = false,
    val motion: Boolean = true,
    val style: DisplayStyle = DisplayStyle.FOREST,
)

internal class ReadabilitySettings(private val store: DataStore<Preferences>) {
    private val key = stringPreferencesKey("readability")
    private val bold = booleanPreferencesKey("bold_text")
    private val borders = booleanPreferencesKey("clear_borders")
    private val motion = booleanPreferencesKey("motion")
    private val style = stringPreferencesKey("display_style")
    val options = store.data.map { prefs ->
        DisplayOptions(
            bold = prefs[bold] ?: false, borders = prefs[borders] ?: false, motion = prefs[motion] ?: true,
            style = DisplayStyle.entries.firstOrNull { it.name == prefs[style] } ?: DisplayStyle.FOREST,
        )
    }.catch { if (it is IOException) emit(DisplayOptions()) else throw it }

    suspend fun setStyle(value: DisplayStyle) {
        store.edit { it[style] = value.name }
    }

    suspend fun setBold(value: Boolean) {
        store.edit { it[bold] = value }
    }

    suspend fun setBorders(value: Boolean) {
        store.edit { it[borders] = value }
    }

    suspend fun setMotion(value: Boolean) {
        store.edit { it[motion] = value }
    }

    val mode = store.data.map { prefs ->
        Readability.entries.firstOrNull { it.name == prefs[key] } ?: Readability.NORMAL
    }.catch { if (it is IOException) emit(Readability.NORMAL) else throw it }

    suspend fun save(mode: Readability) {
        store.edit { it[key] = mode.name }
    }
}

internal class WeekStartSettings(private val store: DataStore<Preferences>) {
    private val key = booleanPreferencesKey("week_starts_sunday")
    val firstDay = store.data.map { if (it[key] == true) DayOfWeek.SUNDAY else DayOfWeek.MONDAY }
        .catch { if (it is IOException) emit(DayOfWeek.MONDAY) else throw it }

    suspend fun save(day: DayOfWeek) {
        require(day == DayOfWeek.MONDAY || day == DayOfWeek.SUNDAY)
        store.edit { it[key] = day == DayOfWeek.SUNDAY }
    }
}

internal class SeasonalSnowSettings(private val store: DataStore<Preferences>) {
    private val key = booleanPreferencesKey("seasonal_snow")
    val enabled = store.data.map { prefs -> prefs[key] ?: false }
        .catch { if (it is IOException) emit(false) else throw it }

    suspend fun save(value: Boolean) {
        store.edit { it[key] = value }
    }
}

class PillLogApplication : Application() {
    val repository by lazy {
        PillRepository(Room.databaseBuilder(this, PillDatabase::class.java, "pilllog.db")
            .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6,
                MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10, MIGRATION_10_11, MIGRATION_11_12, MIGRATION_12_13, MIGRATION_13_14, MIGRATION_14_15)
            .build())
    }
    val reminders by lazy { Reminders(this, repository) }
    val lowStockAlerts by lazy { LowStockAlerts(this, repository) }
    val appLock by lazy { AppLock(this) }
    override fun onCreate() {
        super.onCreate()
        appLock
        background.launch {
            runCatching { repository.normalizeLegacyTemporaryPauses() }
        }
        lowStockAlerts.observe(background)
        IntakeWidget.observe(this)
    }

    val localBackups by lazy { LocalBackups(this) }
    val background = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    internal val readability by lazy { ReadabilitySettings(deviceSettings) }
    internal val weekStart by lazy { WeekStartSettings(deviceSettings) }
    internal val seasonalSnow by lazy { SeasonalSnowSettings(deviceSettings) }

    val historyPreferences by lazy {
        deviceSettings.data.map { settings ->
            try {
                settings[historyKey]?.let { Json.decodeFromString<HistoryPreferences>(it) } ?: HistoryPreferences()
            } catch (_: SerializationException) {
                HistoryPreferences()
            }
        }.catch { if (it is IOException) emit(HistoryPreferences()) else throw it }
    }

    suspend fun saveHistoryPreferences(value: HistoryPreferences) {
        deviceSettings.edit { it[historyKey] = Json.encodeToString(value) }
    }
}
