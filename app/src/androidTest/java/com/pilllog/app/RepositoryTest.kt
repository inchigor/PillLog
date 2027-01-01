package com.pilllog.app

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.pilllog.app.data.*
import com.pilllog.app.ui.TodayItem
import com.pilllog.app.ui.reminderIndex
import com.pilllog.app.ui.todayGroups
import com.pilllog.app.ui.todayItems
import com.pilllog.app.widget.confirmWidgetIntake
import com.pilllog.app.widget.WidgetTakenConfirmation
import com.pilllog.app.widget.WidgetProgress
import com.pilllog.app.widget.widgetProgress
import com.pilllog.app.widget.undoToken
import com.pilllog.app.widget.undoWidgetIntake
import com.pilllog.app.widget.widgetToken
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class RepositoryTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val dbName = "test-${UUID.randomUUID()}.db"
    private val day = LocalDate.of(2026, 11, 29)
    private var now = day.atTime(8, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    private lateinit var db: PillDatabase
    private lateinit var repo: PillRepository

    @Before fun open() {
        db = Room.databaseBuilder(context, PillDatabase::class.java, dbName).build()
        repo = PillRepository(db) { now }
    }

    @After fun close() {
        db.close()
        context.deleteDatabase(dbName)
    }

    private suspend fun create(
        name: String = "Fictional A",
        minutes: List<Int> = listOf(480, 540),
    ): Pair<Medication, Schedule> {
        val med = Medication(UUID.randomUUID().toString(), name, Form.TABLET, 1, stockEnabled = true,
            dosage = "Example only")
        val plan = Schedule("", med.id, med.name, med.form, med.color, "Example only",
            125_000, day.toEpochDay(), null, 127, minutes, 0)
        repo.saveMedication(med, plan, 2_000_000)
        return med to requireNotNull(repo.dao.currentSchedule(med.id))
    }

    @Test fun todayKeepsTimeAndGroupPositionsAcrossMarksAndUndo() = runBlocking {
        val date = day.toEpochDay()
        create("Fictional A", listOf(510, 630, 750, 1260))
        create("Fictional B", listOf(630))
        now = day.atTime(18, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val initial = repo.dayEntries(date)
        val expected = initial.map { it.event.id }
        suspend fun verify() {
            // Feed the groups in a different order, keeping ties in the user's chosen order.
            val entries = repo.dayEntries(date).sortedByDescending { it.event.minute }
            val groups = todayGroups(entries)
            assertEquals(listOf(510, 630, 750, 1260), groups.keys.toList())
            assertEquals(expected, groups.values.flatten().map { it.event.id })
        }
        verify()
        val saved = repo.markEvents(listOf(initial[0].event, initial[2].event), MarkKind.TAKEN)
        assertEquals(2, saved.size)
        verify()
        assertEquals(1, repo.markEvents(listOf(initial[1].event), MarkKind.SKIPPED).size)
        verify()
        repo.undo(saved)
        verify()
    }

    @Test fun todayHeadersScopeActionsAndReminderPositionsToPendingIntakes() = runBlocking {
        val date = day.toEpochDay()
        create("Fictional A", listOf(480, 600, 720))
        create("Fictional B", listOf(480, 720))
        now = day.atTime(14, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val rows = repo.dayEntries(date)
        val items = todayItems(rows, emptySet())
        val groups = items.filterIsInstance<TodayItem.Group>()
        assertEquals(listOf(480, 720), groups.map { it.minute })
        assertEquals(listOf(true, true, false, true, true), items.filterIsInstance<TodayItem.Intake>().map { it.grouped })
        assertEquals(0, items.reminderIndex(480))
        assertEquals(3, items.reminderIndex(600))
        assertEquals(4, items.reminderIndex(720))
        assertEquals(-1, items.reminderIndex(900))
        assertTrue(groups.last().available(now - 86_400_000, emptySet()).isEmpty())
        assertEquals(listOf(rows[4].event), groups.last().available(now, setOf(rows[3].event.id)))

        val saved = repo.markEvents(groups.last().available(now, emptySet()), MarkKind.TAKEN)
        assertEquals(rows.takeLast(2).map { it.event.id }, saved)
        val skipped = repo.markEvents(listOf(rows.first().event), MarkKind.SKIPPED)
        val changed = repo.dayEntries(date)
        val playing = todayItems(changed, saved.toSet())
        assertTrue(playing.filterIsInstance<TodayItem.Group>().single().available(now, emptySet()).isEmpty())

        val settled = todayItems(changed, emptySet())
        assertEquals(listOf(1, 2, 0, 3, 4).map { TodayItem.Intake(changed[it]) },
            settled.filterIsInstance<TodayItem.Intake>())
        assertEquals(TodayItem.Completed(3), settled[2])
        assertEquals(0, settled.reminderIndex(480))
        assertEquals(4, settled.reminderIndex(720))
        assertTrue(settled.none { it is TodayItem.Group })
        repo.undo(saved + skipped)
        assertEquals(items, todayItems(repo.dayEntries(date), emptySet()))
    }

    @Test fun nextIntakeKeepsDueRevisionThenUsesFutureScheduleAndPauses() = runBlocking {
        val (med, plan) = create()
        val due = plan.occurrences(day.toEpochDay()).first()
        now += 60_000
        repo.saveMedication(med, plan.copy(minutes = listOf(480)))
        assertEquals(due, repo.nextIntake())
        repo.markEvents(listOf(due), MarkKind.TAKEN)
        assertEquals(day.plusDays(1).toEpochDay(), repo.nextIntake()?.day)
        repo.pauseUntil(med.id, day.plusDays(5).toEpochDay())
        assertEquals(day.plusDays(6).toEpochDay(), repo.nextIntake()?.day)
        repo.setSchedulePaused(med.id, true)
        assertNull(repo.nextIntake())
        assertEquals(1, repo.dao.marks().size)
    }

    @Test fun widgetFillsThreeRowsFromOneScheduleAndCanConfirmTheSecondDueRow() = runBlocking {
        val (med, plan) = create()
        val today = plan.occurrences(day.toEpochDay())
        val tomorrow = plan.occurrences(day.plusDays(1).toEpochDay())
        assertEquals(today + tomorrow.first(), repo.upcomingIntakes(3))
        now = today.last().timestamp() + 60_000
        assertEquals(today + tomorrow.first(), repo.upcomingIntakes(3))
        val token = today.last().widgetToken()
        assertNull(repo.confirmWidgetIntake(token) { true })
        assertTrue(repo.dao.marks().isEmpty())
        assertEquals(today.last(), repo.confirmWidgetIntake(token) { false }?.event)
        assertNull(repo.confirmWidgetIntake(token) { false })
        assertEquals(today.last().id, repo.dao.marks().single().id)
        assertEquals(1_875_000L, repo.dao.medication(med.id)?.stock)
        assertEquals(listOf(today.first()) + tomorrow, repo.upcomingIntakes(3))
    }

    @Test fun widgetConfirmsOnlyTheDisplayedDueIntakeOnceWhenUnlocked() = runBlocking {
        val (med, plan) = create()
        val (other, _) = create("Fictional B")
        val (due, later) = plan.occurrences(day.toEpochDay())
        val token = due.widgetToken()
        assertNull(repo.confirmWidgetIntake(token) { true })
        assertNull(repo.confirmWidgetIntake(token) { null })
        assertNull(repo.confirmWidgetIntake(due.copy(quantity = 10).widgetToken()) { false })
        repo.saveOptions(med.id) { it.copy(paused = true) }
        assertNull(repo.confirmWidgetIntake(token) { false })
        repo.saveOptions(med.id) { it.copy(paused = false) }
        assertTrue(repo.dao.marks().isEmpty())
        assertEquals(due, repo.confirmWidgetIntake(token) { false }?.event)
        assertEquals(other.id, repo.nextIntake()?.medicationId)
        assertNull(repo.confirmWidgetIntake(token) { false })
        assertEquals(1_875_000L, repo.dao.medication(med.id)?.stock)
        assertEquals(2_000_000L, repo.dao.medication(other.id)?.stock)
        assertEquals(due.id, repo.dao.marks().single().id)
        repo.setArchived(other.id, true)
        assertEquals(later, repo.nextIntake())
        assertEquals(later, repo.confirmWidgetIntake(later.widgetToken()) { false }?.event)
        assertEquals(1_750_000L, repo.dao.medication(med.id)?.stock)
    }

    @Test fun widgetUndoRestoresStockOnceAndRejectsExpiredLockedAndReplacedMarks() = runBlocking {
        val (med, schedule) = create()
        val due = schedule.occurrences(day.toEpochDay()).first()
        val mark = requireNotNull(repo.confirmWidgetIntake(due.widgetToken()) { false })
        val token = mark.undoToken()
        val receipt = WidgetTakenConfirmation(due.name, "", mark.plannedAt, mark.recordedAt, mark.id, token)
        assertFalse(repo.undoWidgetIntake(receipt, token, { now }) { true })
        assertFalse(repo.undoWidgetIntake(receipt, token, { now + 5000 }) { false })
        assertFalse(repo.undoWidgetIntake(receipt, "wrong", { now }) { false })
        assertEquals(mark, repo.dao.mark(mark.id))
        assertTrue(repo.undoWidgetIntake(receipt, token, { now }) { false })
        assertFalse(repo.undoWidgetIntake(receipt, token, { now }) { false })
        assertNull(repo.dao.mark(mark.id))
        assertEquals(2_000_000L, repo.dao.medication(med.id)?.stock)
        now += 100
        val replacement = requireNotNull(repo.confirmWidgetIntake(due.widgetToken()) { false })
        assertFalse(repo.undoWidgetIntake(receipt, token, { now }) { false })
        assertEquals(replacement, repo.dao.mark(mark.id))
        assertEquals(1_875_000L, repo.dao.medication(med.id)?.stock)
    }

    @Test fun widgetProgressDistinguishesUnmarkedSkippedAndTaken() = runBlocking {
        suspend fun progress() = widgetProgress(repo.dayEntries(day.toEpochDay()))
        assertEquals(WidgetProgress(0, 0, 0), progress())
        val (_, schedule) = create(minutes = listOf(480, 540, 600))
        val events = schedule.occurrences(day.toEpochDay()).toList()
        assertEquals(WidgetProgress(0, 0, 3), progress())
        now += 90 * 60_000
        repo.markEvents(listOf(events.first()), MarkKind.TAKEN)
        repo.markEvents(listOf(events[1]), MarkKind.SKIPPED)
        assertEquals(WidgetProgress(1, 1, 3), progress())
        repo.undo(listOf(events.first().id))
        assertEquals(WidgetProgress(0, 1, 3), progress())
    }

    @Test fun concurrentConfirmDebitsOnceAndUndoPersistsAcrossReopen() = runBlocking {
        val (med, plan) = create()
        val event = plan.occurrences(day.toEpochDay()).first()
        assertEquals(2_000_000L, repo.dao.medication(med.id)?.stock)
        val results = (1..12).map { async { repo.markEvents(listOf(event, event), MarkKind.TAKEN) } }.awaitAll()
        assertEquals(1, results.sumOf { it.size })
        assertEquals(1_875_000L, repo.dao.medication(med.id)?.stock)
        assertEquals(2, repo.dao.stock().size)
        assertEquals(event.timestamp(), repo.dao.mark(event.id)?.plannedAt)
        db.close()
        open()
        assertEquals(MarkKind.TAKEN, repo.dao.mark(event.id)?.kind)
        assertEquals(1_875_000L, repo.dao.medication(med.id)?.stock)
        repo.undo(listOf(event.id, event.id))
        assertNull(repo.dao.mark(event.id))
        assertEquals(2_000_000L, repo.dao.medication(med.id)?.stock)
        assertEquals(3, repo.dao.stock().size)
    }

    @Test fun groupFailureRollsBackPriorMarkAndStock() = runBlocking {
        val (first, plan1) = create()
        val (second, plan2) = create("Fictional B")
        repo.dao.saveMedication(second.copy(stock = Long.MIN_VALUE))
        val events = (plan1.occurrences(day.toEpochDay()) + plan2.occurrences(day.toEpochDay()))
        try {
            repo.markEvents(events, MarkKind.TAKEN)
            fail("Expected arithmetic overflow")
        } catch (_: ArithmeticException) {
            assertTrue(repo.dao.marks().isEmpty())
            assertEquals(2_000_000L, repo.dao.medication(first.id)?.stock)
            assertEquals(2, repo.dao.stock().size)
        }
    }

    @Test fun editArchiveAndReopenPreserveHistoricalPrescription() = runBlocking {
        val (med, plan) = create()
        val occurrence = plan.occurrences(day.toEpochDay()).first()
        repo.markEvents(listOf(occurrence), MarkKind.SKIPPED)
        val intended = med.copy(name = "Fictional revised")
        repo.saveMedication(intended, plan.copy(minutes = listOf(570)))
        repo.saveMedication(intended, plan.copy(minutes = listOf(590)))
        repo.setArchived(med.id, true)
        val rows = repo.days(day, day).first().getValue(day.toEpochDay())
        assertEquals(listOf(480), rows.map { it.event.minute })
        assertEquals(med.name, rows.single().event.name)
        assertEquals(MarkKind.SKIPPED, rows.single().mark?.kind)
        assertEquals(2_000_000L, repo.dao.medication(med.id)?.stock)
        assertTrue(repo.nextEvents(now, false).isEmpty())
        repo.setArchived(med.id, false)
        val next = repo.nextEvents(now, false).single()
        assertEquals(590, next.entry.event.minute)
        assertEquals("Fictional revised", next.entry.event.name)
        repo.undo(listOf(occurrence.id))
        assertNull(repo.days(day, day).first().getValue(day.toEpochDay()).first().mark)
    }

    @Test fun undoAfterPhysicalCountLeavesCountAndTimeEditDoesNotDebit() = runBlocking {
        val (med, plan) = create()
        val event = plan.occurrences(day.toEpochDay()).first()
        repo.markEvents(listOf(event), MarkKind.TAKEN)
        repo.editActualTime(event.id, now - 300_000)
        assertEquals(now - 300_000, repo.dao.mark(event.id)?.actualAt)
        assertEquals(now, repo.dao.mark(event.id)?.plannedAt)
        assertEquals(1_875_000L, repo.dao.medication(med.id)?.stock)
        repo.changeStock(med.id, StockKind.COUNT, 7_250_000)
        repo.changeStock(med.id, StockKind.ADD, 125_000)
        repo.undo(listOf(event.id))
        assertEquals(7_375_000L, repo.dao.medication(med.id)?.stock)
        assertEquals(0L, repo.dao.stock().last().delta)
        assertEquals(125_000L, parseQuantity("0,125"))
    }

    @Test fun appearancePaletteRoundTripsWithoutReassigningLegacyColorsOrShapes() = runBlocking {
        val (_, plan) = create()
        val snapshot = repo.snapshot()
        for (color in 0 until MEDICATION_COLOR_COUNT) {
            val shape = if (color % 2 == 0) IconShape.ROUND else IconShape.OBLONG
            val data = snapshot.copy(
                medications = listOf(snapshot.medications.single().copy(color = color, iconShape = shape)),
                schedules = listOf(plan.copy(color = color, iconShape = shape)),
            )
            val output = ByteArrayOutputStream()
            Backup.write(data, output, null)
            assertEquals(data, Backup.decode(output.toByteArray(), null))
        }
    }

    @Test fun courseDaysIconsAndPackageMemoryPreserveHistoryAndBackup() = runBlocking {
        val (med, plan) = create()
        val first = plan.occurrences(day.toEpochDay()).first()
        repo.markEvents(listOf(first), MarkKind.TAKEN)
        val start = day.toEpochDay()
        val end = courseEndDay(start, 3)
        assertEquals(start + 2, end)
        assertEquals(start, courseEndDay(start, 1))
        assertNull(courseEndDay(start, 0))
        repo.changeStock(med.id, StockKind.ADD, 10_000_000, packageSize = 10)
        repo.changeStock(med.id, StockKind.ADD, 125_000)
        repo.saveMedication(med.copy(iconShape = IconShape.BOTTLE, color = 15),
            plan.copy(dosage = "", startDay = start, endDay = end, courseDays = 3))
        val current = requireNotNull(repo.dao.currentSchedule(med.id))
        assertEquals(3, current.courseDays)
        assertEquals(IconShape.BOTTLE, current.occurrences(start + 2).first().iconShape)
        assertEquals(med.form, current.occurrences(start + 2).first().form)
        assertTrue(current.occurrences(start + 3).isEmpty())
        assertEquals(first, repo.dao.mark(first.id)?.event)
        assertEquals(10, repo.dao.medication(med.id)?.lastPackageSize)

        repo.updatePreferences { it.copy(popupReminders = true) }
        val snapshot = repo.snapshot()
        val output = ByteArrayOutputStream()
        Backup.write(snapshot, output, null)
        assertEquals(snapshot, Backup.decode(output.toByteArray(), null))

        fun base64(bytes: ByteArray) = android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP)
        val legacyPayload = """{"medications":[],"schedules":[],"marks":[],"stock":[],"preferences":{"id":0,"repeats":2}}"""
            .encodeToByteArray()
        val hash = base64(java.security.MessageDigest.getInstance("SHA-256").digest(legacyPayload))
        val legacy = """{"format":"PillLog","version":1,"payload":"${base64(legacyPayload)}","sha256":"$hash"}"""
        val preferences = Backup.decode(legacy.encodeToByteArray(), null).preferences
        assertFalse(preferences.popupReminders)
        assertEquals(2, preferences.repeats)
        // Authenticate a version 1 envelope as the old app did.
        val salt = ByteArray(16) { 3 }
        val nonce = ByteArray(12) { 7 }
        val password = "fictional legacy key"
        val spec = javax.crypto.spec.PBEKeySpec(password.toCharArray(), salt, 310_000, 256)
        val key = javax.crypto.SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        val encrypted = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding").run {
            init(javax.crypto.Cipher.ENCRYPT_MODE, javax.crypto.spec.SecretKeySpec(key, "AES"),
                javax.crypto.spec.GCMParameterSpec(128, nonce))
            updateAAD("PillLog/1".encodeToByteArray())
            doFinal(legacyPayload)
        }
        val encryptedHash = base64(java.security.MessageDigest.getInstance("SHA-256").digest(encrypted))
        val oldEncrypted = """{"format":"PillLog","version":1,"payload":"${base64(encrypted)}","sha256":"$encryptedHash","salt":"${base64(salt)}","nonce":"${base64(nonce)}"}"""
        assertTrue(Backup.requiresPassword(oldEncrypted.encodeToByteArray()))
        assertEquals(preferences, Backup.decode(oldEncrypted.encodeToByteArray(), password).preferences)
    }

    @Test fun protectedAndPlainBackupsRoundTripAndBadDataCannotOverwrite() = runBlocking {
        val (med, plan) = create()
        val event = plan.occurrences(day.toEpochDay()).first()
        repo.markEvents(listOf(event), MarkKind.TAKEN)
        repo.updatePreferences { it.copy(theme = ThemeMode.DARK, repeats = 3) }
        val original = repo.snapshot()
        suspend fun export(password: String?) = ByteArrayOutputStream().also { Backup.write(original, it, password) }.toByteArray()
        val plain = export(null)
        val protected = export("fictional-passphrase-42")
        assertFalse(Backup.requiresPassword(plain))
        assertTrue(Backup.requiresPassword(protected))
        assertEquals(original, Backup.decode(plain, null))
        assertTrue(runCatching { Backup.decode(protected, "wrong password") }.isFailure)
        assertTrue(runCatching { Backup.decode(plain.copyOf(plain.size / 2), null) }.isFailure)
        val corrupted = plain.decodeToString().replaceFirst(Regex("(?<=\"payload\":\")[A-Za-z0-9]"), "_")
        assertTrue(runCatching { Backup.decode(corrupted.encodeToByteArray(), null) }.isFailure)
        assertEquals(original, repo.snapshot())
        val invalid = original.copy(schedules = original.schedules + original.schedules)
        assertTrue(runCatching { repo.restore(invalid) }.isFailure)
        assertEquals(original, repo.snapshot())
        repo.changeStock(med.id, StockKind.ADD, 42_000)
        repo.restore(Backup.decode(protected, "fictional-passphrase-42"))
        assertEquals(original, repo.snapshot())
    }
    @Test fun pauseEditAndResumeKeepHistoryAndLeaveTheGapEmpty() = runBlocking {
        val (med, plan) = create()
        val date = day.toEpochDay()
        val event = plan.occurrences(date).first()
        repo.markEvents(listOf(event), MarkKind.TAKEN)

        repo.saveOptions(med.id) { it.copy(paused = true) }
        assertEquals(540, repo.nextEvents(now, remindersOnly = false).single().entry.event.minute)
        assertTrue(repo.nextEvents(now, remindersOnly = true).isEmpty())
        repo.setSchedulePaused(med.id, true)
        assertNull(repo.dao.currentSchedule(med.id))
        assertTrue(repo.nextEvents(now, remindersOnly = false).isEmpty())

        now += 24 * 60 * 60_000L
        repo.saveMedication(med.copy(name = "Fictional edited on pause"), plan.copy(minutes = listOf(510, 570)))
        repo.setArchived(med.id, true)
        repo.setArchived(med.id, false)
        val paused = requireNotNull(repo.dao.medication(med.id))
        assertTrue(paused.schedulePaused)
        assertTrue(paused.paused)
        assertNull(repo.dao.currentSchedule(med.id))
        assertEquals(listOf(510, 570), repo.dao.latestSchedule(med.id)?.minutes)
        val earlier = repo.days(day, day.plusDays(1)).first()
        assertEquals(event, earlier.getValue(date).single().event)
        assertEquals(MarkKind.TAKEN, earlier.getValue(date).single().mark?.kind)
        assertTrue(earlier.getValue(date + 1).isEmpty())

        val snapshot = repo.snapshot()
        val output = ByteArrayOutputStream()
        Backup.write(snapshot, output, null)
        assertEquals(snapshot, Backup.decode(output.toByteArray(), null))

        now += 24 * 60 * 60_000L + 31 * 60_000L
        repo.setSchedulePaused(med.id, false)
        assertEquals(listOf(570), repo.days(day.plusDays(2), day.plusDays(2)).first().getValue(date + 2).map { it.event.minute })
        assertTrue(repo.days(day.plusDays(1), day.plusDays(1)).first().getValue(date + 1).isEmpty())
        assertEquals(1_875_000L, repo.dao.medication(med.id)?.stock)
        assertEquals(event, repo.dao.mark(event.id)?.event)
    }

    @Test fun savedOrderControlsGroupsAndSurvivesReopenAndRestore() = runBlocking {
        val (first, _) = create("Fictional Alpha")
        val (second, _) = create("Fictional Beta")
        repo.saveMedicationOrder(listOf(second.id, first.id))
        val snapshot = repo.snapshot()
        val output = ByteArrayOutputStream()
        Backup.write(snapshot, output, null)
        db.close()
        open()
        val expected = listOf(second.id, first.id)
        assertEquals(expected, repo.medications.first().map { it.id })
        assertEquals(expected, repo.days(day, day).first().getValue(day.toEpochDay())
            .filter { it.event.minute == 480 }.map { it.event.medicationId })
        repo.saveMedicationOrder(expected.reversed())
        repo.restore(Backup.decode(output.toByteArray(), null))
        assertEquals(expected, repo.medications.first().map { it.id })
    }

    @Test fun futureEventsCannotBeMarked() = runBlocking {
        val (med, plan) = create()
        val future = plan.occurrences(day.toEpochDay()).last()
        assertTrue(repo.markEvents(listOf(future), MarkKind.TAKEN).isEmpty())
        assertTrue(repo.markEvents(listOf(future), MarkKind.SKIPPED).isEmpty())
        assertEquals(2_000_000L, repo.dao.medication(med.id)?.stock)
    }

    @Test fun earlyIntakeIsLimitedToTodayAndPreservesPlannedTimeAndStock() = runBlocking {
        val (med, plan) = create()
        val today = plan.occurrences(day.toEpochDay()).last()
        val tomorrow = plan.occurrences(day.plusDays(1).toEpochDay()).first()
        assertEquals(listOf(today.id),
            repo.markEvents(listOf(today, today, tomorrow), MarkKind.TAKEN, allowEarlyToday = true))

        val saved = requireNotNull(repo.dao.mark(today.id))
        assertEquals(today.timestamp(), saved.plannedAt)
        assertEquals(now, saved.actualAt)
        assertTrue(saved.actualAt!! < saved.plannedAt)
        assertEquals(1_875_000L, repo.dao.medication(med.id)?.stock)
        assertNull(repo.dao.mark(tomorrow.id))
        assertEquals(plan, repo.dao.currentSchedule(med.id))

        repo.undo(listOf(today.id))
        assertNull(repo.dao.mark(today.id))
        assertNull(repo.dao.delivery(today.id))
        assertEquals(2_000_000L, repo.dao.medication(med.id)?.stock)
        assertTrue(repo.markEvents(listOf(today), MarkKind.SKIPPED, allowEarlyToday = true).isEmpty())
    }

    @Test fun stockForecastCoversOnlyWholeDaysAndUsesExactQuantities() = runBlocking {
        val (med, plan) = create()
        val date = day.toEpochDay()
        now += 30 * 60_000
        val supply = med.copy(stock = 375_001)

        // The unresolved 08:00 event still belongs to today's schedule.
        assertEquals(StockForecast(1, day), stockForecast(supply, plan, now, emptyList()))
        val firstIntake = plan.occurrences(date).first()
        repo.markEvents(listOf(firstIntake), MarkKind.TAKEN)
        val confirmed = listOf(firstIntake.id)
        assertEquals(StockForecast(2, day.plusDays(1)), stockForecast(supply, plan, now, confirmed))
        assertEquals(StockForecast(0, null), stockForecast(supply.copy(stock = 249_999), plan, now, emptyList()))
        assertEquals(StockForecast(1, day), stockForecast(supply.copy(stock = 250_000), plan, now, emptyList()))
    }

    @Test fun stockForecastFollowsWeekdaysCourseEndAndPause() = runBlocking {
        val (med, plan) = create()
        val date = day.toEpochDay()
        val schedule = plan.copy(weekdays = 0b0000101, endDay = date + 4)
        val supply = med.copy(stock = 375_001)

        assertEquals(StockForecast(2, day.plusDays(1)), stockForecast(supply, schedule, now, emptyList()))
        val marked = schedule.occurrences(date + 1).first().id
        assertEquals(StockForecast(4, day.plusDays(3), coversCourse = true),
            stockForecast(supply, schedule, now, listOf(marked)))
        assertEquals(StockForecast(2, day.plusDays(1), coversCourse = true),
            stockForecast(supply, schedule.copy(endDay = date + 2), now, emptyList()))
        assertNull(stockForecast(supply.copy(schedulePaused = true), schedule, now, emptyList()))
        assertNull(stockForecast(supply, schedule.copy(endDay = date - 1), now, emptyList()))
        assertNull(stockForecast(supply, schedule.copy(endDay = date), now, emptyList()))
    }

    @Test fun historyExportsRetainStatusTimeAndEscapeSpreadsheetCells() = runBlocking {
        val (med, plan) = create("=Fictional formula", listOf(480, 510, 540))
        val first = plan.occurrences(day.toEpochDay()).first()
        repo.markEvents(listOf(first), MarkKind.TAKEN)
        now += 45 * 60_000
        val rows = historyExportRows(repo.snapshot(), day, day, setOf(med.id), now).toList()
        assertEquals(listOf(ExportStatus.TAKEN, ExportStatus.UNCONFIRMED, ExportStatus.SCHEDULED), rows.map { it.status })
        assertEquals(first.dateTime, rows.first().actual)
        assertNull(rows[1].actual)
        val columns = listOf("Name", "Planned", "Actual", "Status")
        val csv = ByteArrayOutputStream()
        writeHistoryCsv(csv, columns, rows.asSequence()) { it.name }
        assertTrue(csv.toString(Charsets.UTF_8.name()).contains("'=Fictional formula"))
        val pdf = ByteArrayOutputStream()
        writeHistoryPdf(pdf, "Fictional history", day.toString(), columns, rows.asSequence()) { it.name }
        assertTrue(pdf.toByteArray().take(5).toByteArray().decodeToString().startsWith("%PDF-"))
    }

    @Test fun adHocIntakesWithoutScheduleAreUniqueBackedUpAndUndone() = runBlocking {
        val med = Medication(UUID.randomUUID().toString(), "Fictional manual", Form.TABLET, 2,
            stockEnabled = true, defaultQuantity = 125_000)
        repo.saveMedication(med, null, 2_000_000)
        now = day.atTime(9, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val at = day.atTime(8, 15).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val first = requireNotNull(repo.recordAdHocIntake(med.id, 125_000, at))
        val second = requireNotNull(repo.recordAdHocIntake(med.id, 250_000, at))
        assertNotEquals(first, second)
        assertEquals(1_625_000L, repo.dao.medication(med.id)?.stock)
        val mark = requireNotNull(repo.dao.mark(first))
        assertTrue(mark.event.isAdHoc)
        assertEquals(mark.plannedAt, mark.actualAt)
        assertEquals(listOf(first, second).toSet(), repo.days(day, day).first().getValue(day.toEpochDay()).map { it.event.id }.toSet())
        assertNull(repo.dao.delivery(first))

        val snapshot = repo.snapshot()
        val output = ByteArrayOutputStream()
        Backup.write(snapshot, output, null)
        assertEquals(snapshot, Backup.decode(output.toByteArray(), null))

        val moved = day.minusDays(1).atTime(10, 30).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        repo.editActualTime(first, moved)
        assertEquals(moved, repo.dao.mark(first)?.actualAt)
        assertEquals(day.minusDays(1).toEpochDay(), repo.dao.mark(first)?.day)
        assertEquals(first, repo.dao.mark(first)?.id)

        repo.undo(listOf(first))
        assertNull(repo.dao.mark(first))
        assertEquals(1_750_000L, repo.dao.medication(med.id)?.stock)
        assertNull(repo.dao.delivery(first))
    }

    @Test fun intervalSchedulesKeepTheStartAnchorAndFindDistantNextEvents() = runBlocking {
        val (med, plan) = create()
        val date = day.toEpochDay()
        repo.saveMedication(med, plan.copy(intervalDays = 14, minutes = listOf(480)), openingStock = null)
        val current = requireNotNull(repo.dao.currentSchedule(med.id))
        assertEquals(14, current.intervalDays)
        assertEquals(date, current.startDay)
        assertTrue(current.occurrences(date + 13).isEmpty())
        assertEquals(480, current.occurrences(date + 14).single().minute)
        val next = repo.nextEvents(now, remindersOnly = true).single()
        assertEquals(date + 14, next.entry.event.day)
        assertEquals(480, next.entry.event.minute)
    }

    @Test fun perTimeQuantitiesDriveEventsStockAndBackup() = runBlocking {
        now = day.atTime(7, 30).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val (med, plan) = create()
        val date = day.toEpochDay()
        repo.saveMedication(med, plan.copy(quantities = mapOf(480 to 125_000, 540 to 250_000)), openingStock = null)
        now = day.atTime(9, 30).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val current = requireNotNull(repo.dao.currentSchedule(med.id))
        assertEquals(listOf(125_000L, 250_000L), current.occurrences(date).map { it.quantity })
        val last = current.occurrences(date).last()
        repo.markEvents(listOf(last), MarkKind.TAKEN)
        assertEquals(1_750_000L, repo.dao.medication(med.id)?.stock)
        assertEquals(StockForecast(2, day.plusDays(1)),
            stockForecast(med.copy(stock = 700_000), current, now, listOf(last.id)))
        val snapshot = repo.snapshot()
        val output = ByteArrayOutputStream()
        Backup.write(snapshot, output, null)
        assertEquals(snapshot, Backup.decode(output.toByteArray(), null))
        assertTrue(runCatching {
            Backup.decode(output.toByteArray(), null).let { data ->
                val invalid = data.copy(schedules = data.schedules.map { it.copy(quantities = mapOf(481 to 1L)) })
                val bytes = ByteArrayOutputStream()
                Backup.write(invalid, bytes, null)
                Backup.decode(bytes.toByteArray(), null)
            }
        }.isFailure)
    }

    @Test fun temporaryPauseKeepsPlanAndOnlySuppressesNotifications() = runBlocking {
        now = day.atTime(7, 30).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val (med, plan) = create()
        val date = day.toEpochDay()
        repo.pauseUntil(med.id, date + 2)
        val paused = requireNotNull(repo.dao.medication(med.id))
        assertEquals(date + 2, paused.pauseUntilDay)
        val current = requireNotNull(repo.dao.currentSchedule(med.id))
        assertEquals(date, current.effectiveFrom.div(1440))
        assertEquals(plan.minutes, current.minutes)
        assertEquals(2, repo.days(day, day).first().getValue(date).size)
        assertEquals(2, repo.days(day.plusDays(2), day.plusDays(2)).first().getValue(date + 2).size)
        assertNotNull(stockForecast(med.copy(stock = 375_001), current, now, emptyList()))
        assertEquals(date + 3, repo.nextEvents(now, remindersOnly = true).single().entry.event.day)

        now = day.plusDays(1).atTime(9, 30).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val planned = repo.days(day.plusDays(1), day.plusDays(1)).first().getValue(date + 1)
            .first { it.event.minute == 480 }.event
        repo.markEvents(listOf(planned), MarkKind.TAKEN)
        assertEquals(MarkKind.TAKEN, repo.dao.mark(planned.id)?.kind)
        assertEquals(1_875_000L, repo.dao.medication(med.id)?.stock)
        assertEquals(2, repo.days(day.plusDays(1), day.plusDays(1)).first().getValue(date + 1).size)

        repo.clearNotificationPause(med.id)
        assertNull(repo.dao.medication(med.id)?.pauseUntilDay)
        assertEquals(date + 2, repo.nextEvents(now, remindersOnly = true).single().entry.event.day)
        val snapshot = repo.snapshot()
        val output = ByteArrayOutputStream()
        Backup.write(snapshot, output, null)
        assertEquals(snapshot, Backup.decode(output.toByteArray(), null))
    }

    @Test fun legacyTemporaryPauseIsConvertedToNotificationOnlyPause() = runBlocking {
        now = day.atTime(7, 30).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val (med, _) = create()
        val date = day.toEpochDay()
        val current = requireNotNull(repo.dao.currentSchedule(med.id))
        repo.dao.closeSchedule(current.id, 451)
        repo.dao.insertSchedules(listOf(current.copy(
            id = UUID.randomUUID().toString(), effectiveFrom = wallMinute(date + 3, 0), effectiveUntil = null,
        )))
        repo.normalizeLegacyTemporaryPauses()
        assertEquals(date + 2, repo.dao.medication(med.id)?.pauseUntilDay)
        assertEquals(1, repo.dao.currentSchedules().count { it.medicationId == med.id })
        assertTrue(repo.days(day, day).first().getValue(date).isNotEmpty())
    }

    @Test fun pauseArchiveAndIndefinitePauseKeepBackupInvariants() = runBlocking {
        now = day.atTime(7, 30).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val (med, _) = create()
        val date = day.toEpochDay()
        repo.pauseUntil(med.id, date + 2)
        repo.setArchived(med.id, true)
        repo.setArchived(med.id, false)
        assertEquals(1, repo.dao.currentSchedules().count { it.medicationId == med.id })
        repo.setSchedulePaused(med.id, true)
        assertTrue(repo.dao.currentSchedules().none { it.medicationId == med.id })
        repo.setSchedulePaused(med.id, false)
        assertEquals(1, repo.dao.currentSchedules().count { it.medicationId == med.id })
        val snapshot = repo.snapshot()
        val output = ByteArrayOutputStream()
        Backup.write(snapshot, output, null)
        assertEquals(snapshot, Backup.decode(output.toByteArray(), null))
    }

    @Test fun pauseKeepsHistoryAndAllowsManualDiaryEntries() = runBlocking {
        val (med, plan) = create()
        val date = day.toEpochDay()
        val taken = plan.occurrences(date).first()
        repo.markEvents(listOf(taken), MarkKind.TAKEN)
        repo.pauseUntil(med.id, date + 2)
        assertEquals(MarkKind.TAKEN, repo.days(day, day).first().getValue(date)
            .firstOrNull { it.event.id == taken.id }?.mark?.kind)
        assertEquals(2, repo.days(day.plusDays(1), day.plusDays(1)).first().getValue(date + 1).size)

        now = day.plusDays(1).atTime(10, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val adHoc = requireNotNull(repo.recordAdHocIntake(med.id, 125_000, now))
        val duringPause = repo.days(day.plusDays(1), day.plusDays(1)).first().getValue(date + 1)
        assertEquals(3, duringPause.size)
        assertTrue(duringPause.any { it.event.id == adHoc })
        assertEquals(1_750_000L, repo.dao.medication(med.id)?.stock)
        val snapshot = repo.snapshot()
        val output = ByteArrayOutputStream()
        Backup.write(snapshot, output, null)
        assertEquals(snapshot, Backup.decode(output.toByteArray(), null))
    }

    @Test fun lowStockAlertTracksFractionalThresholdAcrossAdjustmentsAndUndo() = runBlocking {
        val (med, plan) = create()
        val event = plan.occurrences(day.toEpochDay()).first()
        repo.saveOptions(med.id) { it.copy(threshold = 1_875_000L) }
        val successfulPost: (Medication, Preferences) -> Boolean = { _, _ -> true }
        repo.markEvents(listOf(event), MarkKind.TAKEN)
        assertEquals(1_875_000L, repo.dao.medication(med.id)?.stock)
        // Existing installations opt in. A failed post never consumes the episode.
        assertFalse(repo.postLowStockAlert(med.id, successfulPost))
        repo.updatePreferences { it.copy(lowStockAlerts = true) }
        assertFalse(repo.postLowStockAlert(med.id) { _, _ -> false })
        assertEquals(1, (1..8).map { async { repo.postLowStockAlert(med.id, successfulPost) } }.awaitAll().count { it })
        assertFalse(repo.snapshot().medications.single().lowStockNotified)
        db.close()
        open()
        assertFalse(repo.postLowStockAlert(med.id, successfulPost))
        repo.undo(listOf(event.id))
        assertEquals(2_000_000L, repo.dao.medication(med.id)?.stock)
        assertFalse(repo.postLowStockAlert(med.id, successfulPost))
        repo.markEvents(listOf(event), MarkKind.TAKEN)
        assertTrue(repo.postLowStockAlert(med.id, successfulPost))

        repo.changeStock(med.id, StockKind.ADD, 62_500)
        assertFalse(repo.postLowStockAlert(med.id, successfulPost))
        repo.changeStock(med.id, StockKind.COUNT, 1_800_001)
        assertTrue(repo.postLowStockAlert(med.id, successfulPost))
        repo.saveOptions(med.id) { it.copy(threshold = 1_800_000) }
        assertFalse(repo.postLowStockAlert(med.id, successfulPost))
        repo.saveOptions(med.id) { it.copy(threshold = 1_800_001) }
        assertTrue(repo.postLowStockAlert(med.id, successfulPost))
        repo.saveOptions(med.id) { it.copy(threshold = 1_900_000) }
        assertFalse(repo.postLowStockAlert(med.id, successfulPost))
    }

    @Test fun cabinetItemsRoundTripThroughBackupAndCanBeRemoved() = runBlocking {
        val item = CabinetItem(
            id = UUID.randomUUID().toString(),
            name = "Fictional cabinet",
            form = Form.TABLET,
            color = 3,
            quantity = 12_500_000,
            expiresOn = day.plusDays(12).toEpochDay(),
            notes = "Fictional note",
            dosage = "500 mg",
            createdAt = now,
            expiryNotifiedOn = day.toEpochDay(),
        )
        repo.saveCabinetItem(item)
        assertEquals(item, repo.dao.cabinetItem(item.id))
        val snapshot = repo.snapshot()
        assertEquals(item.copy(expiryNotifiedOn = null), snapshot.cabinet.single())
        val output = ByteArrayOutputStream()
        Backup.write(snapshot, output, null)
        assertEquals(snapshot, Backup.decode(output.toByteArray(), null))

        repo.deleteCabinetItem(item.id)
        assertNull(repo.dao.cabinetItem(item.id))
        repo.restore(snapshot)
        assertEquals(item.copy(expiryNotifiedOn = null), repo.dao.cabinetItem(item.id))
    }

    @Test fun freeAppointmentsRoundTripThroughBackupWithoutADoctor() = runBlocking {
        val free = Appointment(UUID.randomUUID().toString(), null, day.toEpochDay(), 600,
            "Fictional note", title = "Fictional lab")
        repo.saveAppointment(free)
        assertEquals(free, repo.dao.appointment(free.id))
        val snapshot = repo.snapshot()
        assertEquals(free, snapshot.appointments.single())
        val output = ByteArrayOutputStream()
        Backup.write(snapshot, output, null)
        assertEquals(snapshot, Backup.decode(output.toByteArray(), null))
        val anonymous = snapshot.copy(appointments = listOf(free.copy(title = "")))
        val bad = ByteArrayOutputStream().also { Backup.write(anonymous, it, null) }.toByteArray()
        assertTrue(runCatching { Backup.decode(bad, null) }.isFailure)
        repo.deleteAppointment(free.id)
        assertNull(repo.dao.appointment(free.id))
        repo.restore(snapshot)
        assertEquals(free, repo.dao.appointment(free.id))
    }

    @Test fun doctorsAndAppointmentsRoundTripThroughBackupAndDeleteTogether() = runBlocking {
        val doctor = Doctor(
            id = UUID.randomUUID().toString(),
            name = "Fictional doctor",
            specialty = "Therapist",
            clinic = "Fictional clinic",
            phone = "+10000000000",
            address = "Fictional address",
            notes = "Fictional note",
        )
        repo.saveDoctor(doctor)
        assertEquals(doctor, repo.dao.doctor(doctor.id))
        val appointment = Appointment(
            id = UUID.randomUUID().toString(),
            doctorId = doctor.id,
            day = day.toEpochDay(),
            minute = 600,
            notes = "Fictional visit",
            dayNotifiedAt = now,
            soonNotifiedAt = now + 1,
            visitNotifiedAt = now + 2,
            dayNoticeMinute = 480,
            leadMinutes = 60,
        )
        repo.saveAppointment(appointment)
        assertEquals(appointment, repo.dao.appointment(appointment.id))
        assertEquals(listOf(appointment), repo.dao.appointmentsForDoctor(doctor.id))
        // A stale editor copy cannot erase a mark written by the reminder in the meantime.
        repo.saveAppointment(appointment.copy(dayNotifiedAt = null, soonNotifiedAt = null, visitNotifiedAt = null,
            notes = "Edited"))
        assertEquals("Edited", repo.dao.appointment(appointment.id)?.notes)
        assertEquals(appointment.dayNotifiedAt, repo.dao.appointment(appointment.id)?.dayNotifiedAt)
        assertEquals(appointment.soonNotifiedAt, repo.dao.appointment(appointment.id)?.soonNotifiedAt)
        assertEquals(appointment.visitNotifiedAt, repo.dao.appointment(appointment.id)?.visitNotifiedAt)
        // An explicit re-arm after a notice setting change clears them.
        repo.saveAppointment(appointment.copy(dayNotifiedAt = null, soonNotifiedAt = null, visitNotifiedAt = null),
            rearmNotices = true)
        assertNull(repo.dao.appointment(appointment.id)?.dayNotifiedAt)
        assertNull(repo.dao.appointment(appointment.id)?.soonNotifiedAt)
        assertNull(repo.dao.appointment(appointment.id)?.visitNotifiedAt)
        repo.saveAppointment(appointment)
        // Moving the visit re-arms all notices.
        repo.saveAppointment(appointment.copy(day = appointment.day + 1, notes = "Edited",
            dayNotifiedAt = null, soonNotifiedAt = null, visitNotifiedAt = null))
        assertNull(repo.dao.appointment(appointment.id)?.dayNotifiedAt)
        assertNull(repo.dao.appointment(appointment.id)?.soonNotifiedAt)
        assertNull(repo.dao.appointment(appointment.id)?.visitNotifiedAt)
        repo.saveAppointment(appointment)

        val snapshot = repo.snapshot()
        assertEquals(doctor, snapshot.doctors.single())
        assertEquals(appointment.copy(dayNotifiedAt = null, soonNotifiedAt = null, visitNotifiedAt = null),
            snapshot.appointments.single())
        val output = ByteArrayOutputStream()
        Backup.write(snapshot, output, null)
        assertEquals(snapshot, Backup.decode(output.toByteArray(), null))

        val orphan = snapshot.copy(appointments = listOf(appointment.copy(doctorId = UUID.randomUUID().toString())))
        val bad = ByteArrayOutputStream().also { Backup.write(orphan, it, null) }.toByteArray()
        assertTrue(runCatching { Backup.decode(bad, null) }.isFailure)

        repo.deleteDoctor(doctor.id)
        assertNull(repo.dao.doctor(doctor.id))
        assertNull(repo.dao.appointment(appointment.id))
        repo.restore(snapshot)
        assertEquals(doctor, repo.dao.doctor(doctor.id))
        assertEquals(appointment.copy(dayNotifiedAt = null, soonNotifiedAt = null, visitNotifiedAt = null),
            repo.dao.appointment(appointment.id))
    }

    @Test fun cabinetRecordsShareLimitsWithBackupAndKeepFractionalDrafts() = runBlocking {
        val base = CabinetItem(UUID.randomUUID().toString(), "Fictional cabinet", Form.TABLET, 2, 1_250_000,
            createdAt = now)
        repo.saveCabinetItem(base)
        val valid = repo.snapshot()
        val output = ByteArrayOutputStream()
        Backup.write(valid, output, null)
        assertEquals(valid, Backup.decode(output.toByteArray(), null))
        Backup.validate(valid)

        val oversizedName = base.copy(id = UUID.randomUUID().toString(), name = "x".repeat(MAX_NAME_LENGTH + 1))
        val oversizedDosage = base.copy(id = UUID.randomUUID().toString(), dosage = "x".repeat(MAX_DOSAGE_LENGTH + 1))
        val oversizedNotes = base.copy(id = UUID.randomUUID().toString(), notes = "x".repeat(MAX_NOTES_LENGTH + 1))
        for (bad in listOf(oversizedName, oversizedDosage, oversizedNotes)) {
            assertTrue(runCatching { repo.saveCabinetItem(bad) }.isFailure)
            assertTrue(runCatching { Backup.validate(valid.copy(cabinet = listOf(bad))) }.isFailure)
        }

        for (separator in listOf(".", ",")) {
            var draft = ""
            for (digit in "1${separator}5") {
                draft += digit
                assertTrue("Draft $draft is allowed", validQuantityInput(draft))
            }
            assertEquals(1_500_000L, parseQuantity(draft))
            assertTrue(validQuantityInput("1$separator"))
            assertNull(parseQuantity("1$separator"))
            assertTrue(validQuantityInput("0${separator}000001"))
            assertEquals(1L, parseQuantity("0${separator}000001"))
            assertFalse(validQuantityInput("1${separator}1234567"))
            assertFalse(validQuantityInput("1234567890$separator"))
        }
        assertFalse(validQuantityInput("1.2.3"))
    }

    @Test fun silentAppointmentSoundPersistsWhileUnsupportedUrisAreRejected() = runBlocking {
        repo.updatePreferences { it.copy(appointmentSoundUri = SILENT_SOUND) }
        val snapshot = repo.snapshot()
        assertEquals(SILENT_SOUND, snapshot.preferences.appointmentSoundUri)
        val output = ByteArrayOutputStream()
        Backup.write(snapshot, output, null)
        assertEquals(snapshot, Backup.decode(output.toByteArray(), null))
        assertTrue(runCatching {
            Backup.validate(snapshot.copy(preferences = snapshot.preferences.copy(appointmentSoundUri = "file:///bad")))
        }.isFailure)
        assertNull(Preferences().appointmentSoundUri)
    }

    @Test fun appointmentReminderMarksResetOnlyForTheirOwnChangeAndBackup() = runBlocking {
        val doctor = Doctor(UUID.randomUUID().toString(), "Fictional doctor")
        repo.saveDoctor(doctor)
        val base = Appointment(UUID.randomUUID().toString(), doctor.id, day.toEpochDay() + 5, 600,
            dayNoticeMinute = 540, leadMinutes = 120, visitNotice = true)
        repo.saveAppointment(base)
        repo.dao.saveAppointment(base.copy(dayNotifiedAt = 11L, soonNotifiedAt = 22L, visitNotifiedAt = 33L))

        repo.saveAppointment(base.copy(notes = "Edited"))
        val preserved = requireNotNull(repo.dao.appointment(base.id))
        assertEquals(11L, preserved.dayNotifiedAt)
        assertEquals(22L, preserved.soonNotifiedAt)
        assertEquals(33L, preserved.visitNotifiedAt)

        repo.saveAppointment(base.copy(visitNotice = false))
        val visitOff = requireNotNull(repo.dao.appointment(base.id))
        assertEquals(11L, visitOff.dayNotifiedAt)
        assertEquals(22L, visitOff.soonNotifiedAt)
        assertNull(visitOff.visitNotifiedAt)

        repo.dao.saveAppointment(visitOff.copy(visitNotifiedAt = 44L))
        repo.saveAppointment(base.copy(leadMinutes = 60, visitNotice = false))
        val leadChanged = requireNotNull(repo.dao.appointment(base.id))
        assertEquals(11L, leadChanged.dayNotifiedAt)
        assertNull(leadChanged.soonNotifiedAt)
        assertEquals(44L, leadChanged.visitNotifiedAt)

        repo.saveAppointment(base.copy(day = base.day + 1, leadMinutes = 60, visitNotice = false))
        val moved = requireNotNull(repo.dao.appointment(base.id))
        assertNull(moved.dayNotifiedAt)
        assertNull(moved.soonNotifiedAt)
        assertNull(moved.visitNotifiedAt)

        repo.dao.saveAppointment(moved.copy(dayNotifiedAt = 11L, soonNotifiedAt = 22L, visitNotifiedAt = 33L))
        val snapshot = repo.snapshot()
        val saved = snapshot.appointments.single()
        assertNull(saved.dayNotifiedAt)
        assertNull(saved.soonNotifiedAt)
        assertNull(saved.visitNotifiedAt)
        val output = ByteArrayOutputStream()
        Backup.write(snapshot, output, null)
        assertEquals(snapshot, Backup.decode(output.toByteArray(), null))

        repo.restore(snapshot.copy(appointments = snapshot.appointments.map {
            it.copy(dayNotifiedAt = 11L, soonNotifiedAt = 22L, visitNotifiedAt = 33L)
        }))
        val restored = requireNotNull(repo.dao.appointment(base.id))
        assertNull(restored.dayNotifiedAt)
        assertNull(restored.soonNotifiedAt)
        assertNull(restored.visitNotifiedAt)
    }

    @Test fun restoringLegacyTemporaryPauseNormalizesAndExportsCleanly() = runBlocking {
        now = day.atTime(7, 30).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val (med, _) = create()
        val date = day.toEpochDay()
        val current = requireNotNull(repo.dao.currentSchedule(med.id))
        repo.dao.closeSchedule(current.id, 451)
        repo.dao.insertSchedules(listOf(current.copy(
            id = UUID.randomUUID().toString(),
            effectiveFrom = wallMinute(date + 3, 0),
            effectiveUntil = null,
        )))
        val legacy = repo.snapshot()
        val bytes = ByteArrayOutputStream().also { Backup.write(legacy, it, null) }.toByteArray()
        val decoded = Backup.decode(bytes, null)
        repo.restore(decoded)

        assertEquals(date + 2, repo.dao.medication(med.id)?.pauseUntilDay)
        assertEquals(1, repo.dao.currentSchedules().count { it.medicationId == med.id })
        val restored = repo.snapshot()
        val revisions = restored.schedules.filter { it.medicationId == med.id }
            .sortedWith(compareBy({ it.effectiveFrom }, { it.effectiveUntil ?: Long.MAX_VALUE }))
        assertTrue(revisions.zipWithNext().all { (a, b) -> a.effectiveUntil?.let { it <= b.effectiveFrom } == true })
        assertTrue(revisions.last().effectiveUntil == null)
        val output = ByteArrayOutputStream()
        Backup.write(restored, output, null)
        assertEquals(restored, Backup.decode(output.toByteArray(), null))
    }

    @Test fun backupFormatVersionFourReadsOlderMedicationsWithoutNewFields() = runBlocking {
        fun base64(bytes: ByteArray) = android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP)
        val id = UUID.randomUUID().toString()
        val legacyPayload = """{"medications":[{"id":"$id","name":"Fictional legacy","form":"TABLET","color":1,"notes":"","archived":false,"paused":false,"stockEnabled":false,"stock":0,"threshold":null,"alertMode":"DEFAULT","repeats":null,"repeatMinutes":null,"iconShape":null,"lastPackageSize":null,"schedulePaused":false,"sortOrder":null,"defaultQuantity":null,"pauseUntilDay":null}],"schedules":[],"marks":[],"stock":[],"preferences":{"id":0}}""".encodeToByteArray()
        val hash = base64(java.security.MessageDigest.getInstance("SHA-256").digest(legacyPayload))
        val legacy = """{"format":"PillLog","version":3,"payload":"${base64(legacyPayload)}","sha256":"$hash"}"""
        val decoded = Backup.decode(legacy.encodeToByteArray(), null)
        val legacyMed = decoded.medications.single()
        assertEquals("", legacyMed.dosage)
        assertNull(legacyMed.expiresOn)
        val output = ByteArrayOutputStream()
        Backup.write(decoded, output, null)
        assertTrue(output.toString(Charsets.UTF_8.name()).contains("\"version\":4"))
    }

    @Test fun medicationDosageAndExpiryRoundTripAndRestoreLegacyDosage() = runBlocking {
        val med = Medication(UUID.randomUUID().toString(), "Fictional dosed", Form.TABLET, 1,
            notes = "Fictional note", stockEnabled = true, dosage = "500 mg",
            expiresOn = day.plusDays(30).toEpochDay(), defaultQuantity = 1_000_000)
        repo.saveMedication(med, null, 2_000_000)
        val saved = requireNotNull(repo.dao.medication(med.id))
        assertEquals("500 mg", saved.dosage)
        assertEquals(day.plusDays(30).toEpochDay(), saved.expiresOn)
        val snapshot = repo.snapshot()
        val output = ByteArrayOutputStream()
        Backup.write(snapshot, output, null)
        val decoded = Backup.decode(output.toByteArray(), null)
        assertEquals(snapshot, decoded)
        assertEquals("500 mg", decoded.medications.single().dosage)
        assertEquals(med.expiresOn, decoded.medications.single().expiresOn)
        assertTrue(runCatching {
            Backup.validate(snapshot.copy(medications = listOf(saved.copy(dosage = "x".repeat(MAX_DOSAGE_LENGTH + 1)))))
        }.isFailure)
        assertTrue(runCatching {
            Backup.validate(snapshot.copy(medications = listOf(saved.copy(expiresOn = Long.MAX_VALUE))))
        }.isFailure)
        assertTrue(runCatching {
            repo.saveMedication(saved.copy(dosage = "x".repeat(MAX_DOSAGE_LENGTH + 1)), null)
        }.isFailure)
        // A format 4 backup keeps an explicitly cleared medication dosage even when
        // older schedule revisions still contain their historical dosage.
        val (oldMed, oldPlan) = create("Fictional cleared dosage")
        val oldSnapshot = repo.snapshot()
        val cleared = oldSnapshot.copy(medications = oldSnapshot.medications.map {
            if (it.id == oldMed.id) it.copy(dosage = "") else it
        }, schedules = oldSnapshot.schedules.map {
            if (it.id == oldPlan.id) it.copy(dosage = "250 mg") else it
        })
        val clearedBytes = ByteArrayOutputStream().also { Backup.write(cleared, it, null) }.toByteArray()
        val decodedCleared = Backup.decode(clearedBytes, null)
        assertEquals("", decodedCleared.medications.first { it.id == oldMed.id }.dosage)
        repo.restore(decodedCleared)
        assertEquals("", requireNotNull(repo.dao.medication(oldMed.id)).dosage)
        assertEquals("250 mg", requireNotNull(repo.dao.latestSchedule(oldMed.id)).dosage)
    }

    @Test fun legacyVersionThreeBackupsRecoverMedicationDosageFromLatestSchedule() = runBlocking {
        val (med, plan) = create("Fictional v3 dosage")
        val data = repo.snapshot().let { snapshot ->
            snapshot.copy(
                medications = snapshot.medications.map { if (it.id == med.id) it.copy(dosage = "", expiresOn = null) else it },
                schedules = snapshot.schedules.map { if (it.id == plan.id) it.copy(dosage = "250 mg") else it },
            )
        }
        val output = ByteArrayOutputStream().also { Backup.write(data, it, null) }.toByteArray()
        fun base64(bytes: ByteArray) = android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP)
        val envelope = org.json.JSONObject(output.decodeToString())
        val payload = org.json.JSONObject(android.util.Base64.decode(envelope.getString("payload"), android.util.Base64.NO_WRAP).toString(Charsets.UTF_8))
        val meds = payload.getJSONArray("medications")
        for (i in 0 until meds.length()) {
            meds.getJSONObject(i).remove("dosage")
            meds.getJSONObject(i).remove("expiresOn")
        }
        val legacyPayload = payload.toString().encodeToByteArray()
        val hash = base64(java.security.MessageDigest.getInstance("SHA-256").digest(legacyPayload))
        val legacy = """{"format":"PillLog","version":3,"payload":"${base64(legacyPayload)}","sha256":"$hash"}"""
        val decoded = Backup.decode(legacy.encodeToByteArray(), null)
        assertEquals("250 mg", decoded.medications.single { it.id == med.id }.dosage)
        assertNull(decoded.medications.single { it.id == med.id }.expiresOn)
    }

    @Test fun promotingCabinetItemTransfersFieldsAndIsAtomic() = runBlocking {
        val expires = day.plusDays(45).toEpochDay()
        val item = CabinetItem(UUID.randomUUID().toString(), "Fictional cabinet", Form.TABLET, 3, 1_250_000,
            expires, "Fictional note", now, dosage = "500 mg")
        repo.saveCabinetItem(item)
        val medication = Medication(UUID.randomUUID().toString(), item.name, item.form, item.color,
            notes = item.notes, stockEnabled = true, stock = 0, dosage = item.dosage, expiresOn = item.expiresOn)
        assertTrue(repo.promoteCabinetItem(item.id, medication, item.quantity))
        assertNull(repo.dao.cabinetItem(item.id))
        val promoted = requireNotNull(repo.dao.medication(medication.id))
        assertEquals("500 mg", promoted.dosage)
        assertEquals(expires, promoted.expiresOn)
        assertEquals("Fictional note", promoted.notes)
        assertEquals(1_250_000L, promoted.stock)
        assertFalse(repo.promoteCabinetItem(item.id, medication.copy(id = UUID.randomUUID().toString()), item.quantity))

        val existingMedication = Medication(UUID.randomUUID().toString(), "Fictional existing", Form.TABLET, 4)
        repo.saveMedication(existingMedication, null)
        val second = item.copy(id = UUID.randomUUID().toString())
        repo.saveCabinetItem(second)
        assertFalse(repo.promoteCabinetItem(second.id, medication.copy(id = existingMedication.id), second.quantity))
        assertEquals("Fictional existing", requireNotNull(repo.dao.medication(existingMedication.id)).name)
        assertNotNull(repo.dao.cabinetItem(second.id))

        val secondItem = item.copy(id = UUID.randomUUID().toString())
        repo.saveCabinetItem(secondItem)
        val invalid = medication.copy(id = UUID.randomUUID().toString(), dosage = "x".repeat(MAX_DOSAGE_LENGTH + 1))
        assertTrue(runCatching { repo.promoteCabinetItem(secondItem.id, invalid, secondItem.quantity) }.isFailure)
        assertNotNull(repo.dao.cabinetItem(secondItem.id))
        assertNull(repo.dao.medication(invalid.id))
    }

    @Test fun closedScheduleIsHiddenExceptWhilePausedOrArchived() = runBlocking {
        val (disabled, _) = create("Fictional disabled")
        repo.saveMedication(disabled, null)
        val (paused, _) = create("Fictional paused")
        repo.setSchedulePaused(paused.id, true)
        assertEquals(listOf(paused.id), repo.schedules.first().map { it.medicationId })
    }

    @Test fun disabledScheduleStaysOffAfterArchiveAndCanBeReenabledWithSamePlan() = runBlocking {
        val (med, plan) = create("Fictional disabled archive")
        repo.saveMedication(med, null)
        assertNull(repo.dao.currentSchedule(med.id))
        assertFalse(requireNotNull(repo.dao.medication(med.id)).scheduleEnabled)
        repo.setSchedulePaused(med.id, true)
        assertFalse(requireNotNull(repo.dao.medication(med.id)).schedulePaused)
        repo.setArchived(med.id, true)
        repo.setArchived(med.id, false)
        assertNull(repo.dao.currentSchedule(med.id))
        assertTrue(repo.schedules.first().none { it.medicationId == med.id })
        repo.saveMedication(requireNotNull(repo.dao.medication(med.id)), plan)
        assertNotNull(repo.dao.currentSchedule(med.id))
        assertTrue(requireNotNull(repo.dao.medication(med.id)).scheduleEnabled)
        // A format 4 snapshot must not combine a disabled flag with an open schedule.
        val invalid = repo.snapshot().let { snapshot ->
            snapshot.copy(medications = snapshot.medications.map { if (it.id == med.id) it.copy(scheduleEnabled = false) else it })
        }
        assertTrue(runCatching { Backup.validate(invalid) }.isFailure)
    }

    @Test fun editingDosageKeepsScheduleHistoryAndSyncsCurrentRevision() = runBlocking {
        val (med, plan) = create("Fictional revision")
        repo.saveMedication(med.copy(dosage = "500 mg"), plan.copy(dosage = "500 mg"))
        assertEquals("500 mg", requireNotNull(repo.dao.medication(med.id)).dosage)
        assertEquals("500 mg", requireNotNull(repo.dao.currentSchedule(med.id)).dosage)
        val doses = repo.dao.schedules().filter { it.medicationId == med.id }.map { it.dosage }.toSet()
        assertEquals(setOf("Example only", "500 mg"), doses)
    }

    @Test fun appointmentTimestampResolvesDstGapLikeTheScheduler() {
        val zone = ZoneId.of("America/New_York")
        val start = LocalDate.of(2026, 3, 8).toEpochDay()
        val timestamp = appointmentTimestamp(start, 2 * 60 + 30, zone)
        val clock = java.time.LocalDateTime.of(2026, 3, 8, 3, 5).atZone(zone).toInstant().toEpochMilli()
        assertTrue(timestamp > clock)
        assertEquals(java.time.LocalDateTime.of(2026, 3, 8, 3, 30).atZone(zone).toInstant().toEpochMilli(), timestamp)
    }

}
