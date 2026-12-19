package com.pilllog.app

import android.content.Context
import android.content.res.Configuration
import com.pilllog.app.data.Form
import com.pilllog.app.ui.stockAmount
import java.util.Locale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import com.pilllog.app.ui.EventStatus
import com.pilllog.app.ui.ForestTokens
import com.pilllog.app.ui.selectedDot
import com.pilllog.app.ui.weekStart
import java.io.File
import java.time.DayOfWeek
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReadabilityTest {
    @Test fun calendarWeeksStayAlignedAcrossYearAndMonthBoundaries() {
        val sunday = LocalDate.of(2027, 1, 3)
        val monday = sunday.minusDays(6)
        for (start in listOf(monday, sunday)) {
            for (offset in 0L..6L) {
                val day = start.plusDays(offset)
                assertEquals(start, weekStart(day, start.dayOfWeek))
                assertEquals(start.plusWeeks(1), weekStart(day.plusWeeks(1), start.dayOfWeek))
            }
        }
        assertEquals(monday.minusDays(1), weekStart(sunday.withDayOfMonth(1), DayOfWeek.SUNDAY))
    }

    @Test fun weekStartSurvivesReopeningWithoutChangingReadability() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val file = File(context.cacheDir, "${UUID.randomUUID()}.preferences_pb")
        suspend fun reopen(expected: DayOfWeek, next: DayOfWeek?) {
            val job = SupervisorJob()
            try {
                val store = PreferenceDataStoreFactory.create(scope = CoroutineScope(Dispatchers.IO + job)) { file }
                val settings = WeekStartSettings(store)
                assertEquals(expected, settings.firstDay.first())
                val readability = ReadabilitySettings(store)
                if (next == DayOfWeek.SUNDAY) readability.save(Readability.HIGH)
                if (next != null) settings.save(next)
                assertEquals(Readability.HIGH, readability.mode.first())
            } finally {
                job.cancelAndJoin()
            }
        }
        try {
            reopen(DayOfWeek.MONDAY, DayOfWeek.SUNDAY)
            reopen(DayOfWeek.SUNDAY, DayOfWeek.MONDAY)
            reopen(DayOfWeek.MONDAY, null)
        } finally {
            file.delete()
        }
    }

    @Test fun readabilitySurvivesClosingAndReopeningDataStore() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val file = File(context.cacheDir, "${UUID.randomUUID()}.preferences_pb")
        suspend fun reopen(expected: Readability, next: Readability?) {
            val job = SupervisorJob()
            try {
                val store = PreferenceDataStoreFactory.create(scope = CoroutineScope(Dispatchers.IO + job)) { file }
                val settings = ReadabilitySettings(store)
                assertEquals(expected, settings.mode.first())
                val custom = DisplayOptions(bold = true, borders = true, motion = false)
                assertEquals(if (expected == Readability.NORMAL) DisplayOptions() else custom, settings.options.first())
                if (next != null) {
                    settings.save(next)
                    val target = if (next == Readability.NORMAL) DisplayOptions() else custom
                    coroutineScope {
                        launch { settings.setBold(target.bold) }
                        launch { settings.setBorders(target.borders) }
                        launch { settings.setMotion(target.motion) }
                    }
                    assertEquals(target, settings.options.first())
                }
            } finally {
                job.cancelAndJoin()
            }
        }
        try {
            reopen(Readability.NORMAL, Readability.HIGH)
            reopen(Readability.HIGH, Readability.SOFT)
            reopen(Readability.SOFT, Readability.NORMAL)
            reopen(Readability.NORMAL, null)
        } finally {
            file.delete()
        }
    }

    @Test fun seasonalSnowSurvivesClosingAndReopeningDataStore() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val file = File(context.cacheDir, "${UUID.randomUUID()}.preferences_pb")
        suspend fun reopen(expected: Boolean, next: Boolean?) {
            val job = SupervisorJob()
            try {
                val store = PreferenceDataStoreFactory.create(scope = CoroutineScope(Dispatchers.IO + job)) { file }
                val settings = SeasonalSnowSettings(store)
                assertEquals(expected, settings.enabled.first())
                if (next != null) settings.save(next)
            } finally {
                job.cancelAndJoin()
            }
        }
        try {
            reopen(false, true)
            reopen(true, false)
            reopen(false, null)
        } finally {
            file.delete()
        }
    }

    @Test fun cardUnitsFollowLocaleAndPreserveFractionalQuantities() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        fun label(language: String, form: Form, quantity: Long): String {
            val configuration = Configuration(context.resources.configuration)
            configuration.setLocale(Locale.forLanguageTag(language))
            return context.createConfigurationContext(configuration).resources.stockAmount(form, quantity, longUnits = true)
        }
        assertEquals("21 таблетка", label("ru", Form.TABLET, 21_000_000))
        assertEquals("12 капсул", label("ru", Form.CAPSULE, 12_000_000))
        assertEquals("0,125 таблетки", label("ru", Form.TABLET, 125_000))
        assertEquals("1 capsule", label("en", Form.CAPSULE, 1_000_000))
        assertEquals("2 скупа", label("ru", Form.SCOOP, 2_000_000))
        assertEquals("5 скупов", label("ru", Form.SCOOP, 5_000_000))
        assertEquals("2 scoops", label("en", Form.SCOOP, 2_000_000))
        assertEquals("1.125 tablets", label("en", Form.TABLET, 1_125_000))
    }

    @Test fun selectedCalendarDotsContrastWithTheSelection() {
        for (mode in Readability.entries) for (dark in listOf(false, true)) {
            val forest = ForestTokens(dark, mode)
            val background = forest.colors.primary.luminance() + .05f
            for (status in EventStatus.entries) {
                val dot = forest.selectedDot(status).luminance() + .05f
                val ratio = maxOf(dot, background) / minOf(dot, background)
                assertTrue("$mode dark=$dark $status: $ratio", ratio >= 3f)
            }
        }
    }

    @Test fun forestTextHasAccessibleContrastInBothThemes() = checkTextContrast(DisplayStyle.FOREST)

    @Test fun paperTextHasAccessibleContrastInBothThemes() = checkTextContrast(DisplayStyle.PAPER)

    private fun checkTextContrast(style: DisplayStyle) {
        for (mode in Readability.entries) for (dark in listOf(false, true)) {
            val forest = ForestTokens(dark, mode, DisplayOptions(style = style))
            val colors = forest.colors
            fun check(fg: Color, bg: Color) {
                val a = fg.luminance() + .05f
                val b = bg.luminance() + .05f
                val ratio = maxOf(a, b) / minOf(a, b)
                assertTrue("$style $mode dark=$dark $fg on $bg: $ratio", ratio >= 4.5f)
            }
            for (surface in listOf(colors.background, colors.surface, forest.cardColor, colors.primaryContainer,
                colors.surfaceContainerHigh, colors.surfaceContainerHighest, forest.successSurface)) {
                for (text in listOf(colors.onSurface, colors.onSurfaceVariant, colors.primary,
                    forest.taken, forest.waiting, forest.overdue, forest.skipped)) check(text, surface)
            }
            check(Color.White, forest.shadow)
            check(colors.onPrimary, colors.primary)
            check(colors.inversePrimary, colors.inverseSurface)
            check(colors.inverseOnSurface, colors.inverseSurface)
        }
    }
}
