package com.pilllog.app

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.media.RingtoneManager
import android.os.Build
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.pilllog.app.data.*
import com.pilllog.app.reminder.ReminderGroup
import com.pilllog.app.reminder.Reminders
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID
import java.time.ZoneId

@RunWith(AndroidJUnit4::class)
class RemindersTest {
    @Test fun dismissRepeatSnoozeAndMarkUseTheSameDelivery() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val notifications = context.getSystemService(NotificationManager::class.java)
        val database = Room.inMemoryDatabaseBuilder(context, PillDatabase::class.java).build()
        var clock = System.currentTimeMillis()
        val repo = PillRepository(database) { clock }
        val reminders = Reminders(context, repo) { clock }
        try {
            assertTrue("Grant POST_NOTIFICATIONS on the test emulator before running this test", reminders.access().notifications)
            val standard = reminders.globalChannel(Preferences())
            val popup = reminders.globalChannel(Preferences(popupReminders = true))
            assertNotEquals(standard.id, popup.id)
            assertEquals(NotificationManager.IMPORTANCE_DEFAULT, standard.importance)
            assertEquals(NotificationManager.IMPORTANCE_HIGH, popup.importance)
            assertEquals(standard.id, reminders.globalChannel(Preferences()).id)
            val systemSound = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            val selected = Preferences(reminderSoundUri = systemSound.toString())
            val selectedChannel = reminders.globalChannel(selected)
            assertNotEquals(standard.id, selectedChannel.id)
            assertEquals(systemSound, selectedChannel.sound)
            assertEquals(selectedChannel.id, reminders.globalChannel(selected).id)
            assertNull(reminders.globalChannel(selected.copy(sound = false)).sound)
            assertTrue(reminders.test(Preferences()))
            repo.updatePreferences {
                it.copy(ongoingReminders = true, repeats = 2, repeatMinutes = 5, snoozeMinutes = 15)
            }
            val now = localDateTime(clock)
            val day = now.toLocalDate().toEpochDay()
            val minute = now.hour * 60 + now.minute
            val med = Medication(UUID.randomUUID().toString(), "Fictional alert", Form.OTHER, 0, stockEnabled = true)
            repo.saveMedication(med, Schedule("", med.id, med.name, med.form, med.color, "Fictional text",
                1_000_000, day, day, 127, listOf(minute), 0), openingStock = 3_000_000)
            val event = requireNotNull(repo.dao.currentSchedule(med.id)).occurrences(day).single()
            val group = ReminderGroup(event.day, event.minute)

            reminders.refresh()
            val first = requireNotNull(repo.dao.delivery(event.id))
            assertEquals(1, first.sent)
            assertEquals(clock + 5 * 60_000L, first.nextAt)
            suspend fun awaitReminder(ongoing: Boolean): Notification = withTimeout(3_000) {
                while (true) {
                    val notification = notifications.activeNotifications.firstOrNull { it.tag == group.tag }?.notification
                    if (notification != null && (notification.flags and Notification.FLAG_ONGOING_EVENT != 0) == ongoing) {
                        return@withTimeout notification
                    }
                    delay(25)
                }
                error("Unreachable")
            }
            suspend fun awaitRemoval() = withTimeout(3_000) {
                while (notifications.activeNotifications.any { it.tag == group.tag }) delay(25)
            }

            val notification = awaitReminder(ongoing = true)
            assertEquals(1, notification.number)
            assertFalse(notification.extras.toString().contains(med.name))
            assertEquals(Notification.VISIBILITY_PRIVATE, notification.visibility)
            assertEquals(2, notification.actions.size)
            assertNull(notification.publicVersion.actions)
            if (Build.VERSION.SDK_INT >= 31) assertTrue(notification.actions.first().isAuthenticationRequired)
            assertEquals(listOf(event), reminders.pendingIntakes(group))
            assertNull(repo.dao.mark(event.id))
            assertEquals(3_000_000L, repo.dao.medication(med.id)?.stock)

            val posted = notifications.activeNotifications.first { it.tag == group.tag }
            assertNotNull(posted.notification.deleteIntent)
            notifications.cancel(posted.tag, posted.id)
            reminders.dismissed(event.id)
            awaitRemoval()
            reminders.refresh()
            assertEquals(first, repo.dao.delivery(event.id))
            assertNull(repo.dao.mark(event.id))
            assertFalse(notifications.activeNotifications.any { it.tag == group.tag })

            clock = requireNotNull(first.nextAt)
            reminders.refresh()
            awaitReminder(ongoing = true)
            val repeat = requireNotNull(repo.dao.delivery(event.id))
            assertEquals(2, repeat.sent)
            assertEquals(clock + 5 * 60_000L, repeat.nextAt)

            repo.updatePreferences { it.copy(ongoingReminders = false) }
            reminders.refresh()
            awaitReminder(ongoing = false)
            assertEquals(repeat, repo.dao.delivery(event.id))

            repo.updatePreferences { it.copy(snoozeOnDismiss = true, soundPlays = 5) }
            reminders.dismissed(event.id)
            val dismissed = requireNotNull(repo.dao.delivery(event.id))
            assertEquals(repeat.sent, dismissed.sent)
            assertTrue(dismissed.snoozed)
            assertEquals(clock + 15 * 60_000L, dismissed.nextAt)
            assertEquals(dismissed.nextAt, reminders.nextScheduled.value)
            reminders.dismissed(event.id)
            assertEquals(dismissed, repo.dao.delivery(event.id))
            assertNull(repo.dao.mark(event.id))
            assertEquals(3_000_000L, repo.dao.medication(med.id)?.stock)
            assertFalse(reminders.snooze(event.id, 7))
            assertEquals(dismissed, repo.dao.delivery(event.id))
            assertTrue(reminders.snooze(event.id, 45))
            val held = requireNotNull(repo.dao.delivery(event.id))
            assertTrue(held.snoozed)
            assertEquals(clock + 45 * 60_000L, held.nextAt)
            awaitRemoval()
            assertNull(repo.dao.mark(event.id))
            clock = requireNotNull(held.nextAt)
            reminders.refresh()
            awaitReminder(ongoing = false)
            val resumed = requireNotNull(repo.dao.delivery(event.id))
            assertFalse(resumed.snoozed)
            assertEquals(2, resumed.sent)
            clock = requireNotNull(resumed.nextAt)
            reminders.refresh()
            val finalDelivery = requireNotNull(repo.dao.delivery(event.id))
            assertEquals(3, finalDelivery.sent)
            assertNull(finalDelivery.nextAt)
            reminders.refresh()
            assertEquals(finalDelivery, repo.dao.delivery(event.id))

            repo.markEvents(listOf(event), MarkKind.TAKEN)
            reminders.refresh()
            assertNull(repo.dao.delivery(event.id))
            assertTrue(reminders.pendingIntakes(group).isEmpty())
            assertEquals(2_000_000L, repo.dao.medication(med.id)?.stock)
            awaitRemoval()
            clock += 5 * 60_000L
            reminders.refresh()
            assertFalse(notifications.activeNotifications.any { it.tag == group.tag })
        } finally {
            try {
                repo.updatePreferences { it.copy(reminders = false) }
                reminders.refresh()
            } finally {
                database.close()
            }
        }
    }

    @Test fun groupedDeliveryKeepsIndividualRepeatsAndRefreshesAfterPartialConfirmation() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val manager = context.getSystemService(NotificationManager::class.java)
        val database = Room.inMemoryDatabaseBuilder(context, PillDatabase::class.java).build()
        val date = localDateTime(System.currentTimeMillis()).toLocalDate().plusDays(1)
        var clock = date.atTime(10, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val repo = PillRepository(database) { clock }
        val reminders = Reminders(context, repo) { clock }
        val group = ReminderGroup(date.toEpochDay(), 600)
        try {
            repo.updatePreferences { it.copy(sound = false, vibration = false, privateNotifications = false) }
            val events = listOf(5, 10).mapIndexed { index, interval ->
                val med = Medication(UUID.randomUUID().toString(), "Sample medication ${index + 1}",
                    Form.TABLET, index, stockEnabled = true, repeats = 2, repeatMinutes = interval)
                repo.saveMedication(med, Schedule("", med.id, med.name, med.form, med.color, "",
                    1_000_000, group.day, group.day, 127, listOf(group.minute), 0), openingStock = 3_000_000)
                requireNotNull(repo.dao.currentSchedule(med.id)).occurrences(group.day).single()
            }
            val (first, second) = events
            suspend fun awaitCount(count: Int): Notification = withTimeout(3_000) {
                while (true) {
                    val posted = manager.activeNotifications.filter { it.id == 17 }
                    val notification = posted.singleOrNull { it.tag == group.tag && it.notification.number == count }
                    if (notification != null) {
                        assertEquals(1, posted.size)
                        return@withTimeout notification.notification
                    }
                    delay(25)
                }
                error("Unreachable")
            }
            reminders.refresh()
            val initial = awaitCount(2)
            assertEquals(group.tag, initial.group)
            val names = initial.extras.getCharSequence(Notification.EXTRA_BIG_TEXT).toString()
            assertTrue(events.all { names.contains(it.name) })
            assertNull(initial.publicVersion.actions)
            assertEquals(clock + 5 * 60_000L, reminders.nextScheduled.value)
            clock += 5 * 60_000L
            reminders.refresh()
            assertEquals(2, repo.dao.delivery(first.id)?.sent)
            assertEquals(1, repo.dao.delivery(second.id)?.sent)
            assertEquals(2, awaitCount(2).number)
            val repeatsAfterPartial = repo.dao.delivery(second.id)

            assertEquals(listOf(first.id), reminders.confirm(group, setOf(first.id, "stale-selection")))
            assertTrue(reminders.confirm(group, setOf(first.id)).isEmpty())
            assertEquals(2_000_000L, repo.dao.medication(first.medicationId)?.stock)
            assertEquals(listOf(second), reminders.pendingIntakes(group))
            assertEquals(repeatsAfterPartial, repo.dao.delivery(second.id))
            assertEquals(second.name, awaitCount(1).extras.getCharSequence(Notification.EXTRA_BIG_TEXT).toString())
            val restored = repo.undo(listOf(first.id))
            assertEquals(listOf(first.id), restored)
            reminders.refresh(restored)
            assertEquals(3_000_000L, repo.dao.medication(first.medicationId)?.stock)
            awaitCount(2)

            repo.updatePreferences { it.copy(privateNotifications = true) }
            reminders.refresh()
            val privateNotification = withTimeout(3_000) {
                while (true) {
                    val current = awaitCount(2)
                    if (current.visibility == Notification.VISIBILITY_PRIVATE) return@withTimeout current
                    delay(25)
                }
                error("Unreachable")
            }
            assertNull(privateNotification.extras.getCharSequence(Notification.EXTRA_BIG_TEXT))
            assertTrue(reminders.snooze(group.tag, 10))
            assertTrue(reminders.pendingIntakes(group).isEmpty())
            assertEquals(clock + 10 * 60_000L, reminders.nextScheduled.value)
            events.forEach { assertTrue(requireNotNull(repo.dao.delivery(it.id)).snoozed) }
            clock += 10 * 60_000L
            reminders.refresh()
            awaitCount(2)
            assertEquals(2, repo.dao.delivery(first.id)?.sent)
            assertEquals(1, repo.dao.delivery(second.id)?.sent)
            assertEquals(2, reminders.confirm(group, events.map { it.id }.toSet()).size)
            assertNull(reminders.nextScheduled.value)
            withTimeout(3_000) {
                while (manager.activeNotifications.any { it.tag == group.tag }) delay(25)
            }
        } finally {
            try {
                repo.updatePreferences { it.copy(reminders = false) }
                reminders.refresh()
            } finally {
                database.close()
            }
        }
    }

    @Test fun archivingAndDeletingUpdateGroupWithoutAffectingOtherMedication() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val manager = context.getSystemService(NotificationManager::class.java)
        val database = Room.inMemoryDatabaseBuilder(context, PillDatabase::class.java).build()
        val date = localDateTime(System.currentTimeMillis()).toLocalDate().plusDays(1)
        val group = ReminderGroup(date.toEpochDay(), 600)
        var clock = group.timestamp() - 3_600_000L
        val repo = PillRepository(database) { clock }
        val reminders = Reminders(context, repo) { clock }
        try {
            repo.updatePreferences { it.copy(sound = false, vibration = false, privateNotifications = false) }
            val (first, second, survivor) = (1..3).map { index ->
                val med = Medication(UUID.randomUUID().toString(), "Fictional medication $index",
                    Form.TABLET, index, stockEnabled = true, repeats = 2, repeatMinutes = 5)
                repo.saveMedication(med, Schedule("", med.id, med.name, med.form, med.color, "",
                    1_000_000, group.day, null, 127,
                    if (index == 3) listOf(570, group.minute) else listOf(570, group.minute, 660), 0),
                    openingStock = 3_000_000)
                requireNotNull(repo.dao.currentSchedule(med.id)).occurrences(group.day)
            }
            clock = group.timestamp()
            val past = listOf(first.first(), second.first(), survivor.first())
            assertEquals(3, repo.markEvents(past, MarkKind.TAKEN).size)
            reminders.refresh()
            suspend fun awaitMembers(count: Int): Notification = withTimeout(3_000) {
                while (true) {
                    val active = manager.activeNotifications.singleOrNull { it.tag == group.tag }
                    if (active?.notification?.number == count) return@withTimeout active.notification
                    delay(25)
                }
                error("Unreachable")
            }
            awaitMembers(3)
            val survivorDelivery = repo.dao.delivery(survivor[1].id)
            val before = repo.snapshot()
            repo.setArchived(first[0].medicationId, true)
            reminders.refresh()
            awaitMembers(2)
            assertNull(repo.dao.delivery(first[1].id))
            assertNull(repo.dao.mark(first[2].id))
            val archived = requireNotNull(repo.dao.latestSchedule(first[0].medicationId))
            assertEquals(listOf(570, group.minute), archived.occurrences(group.day).map { it.minute })
            assertTrue(archived.occurrences(group.day + 1).isEmpty())
            assertTrue(repo.nextEvents(clock, remindersOnly = true).none { it.entry.event.medicationId == first[0].medicationId })
            assertEquals(before.marks.first { it.id == first[0].id }, repo.dao.mark(first[0].id))

            assertTrue(reminders.snooze(group.tag, 10))
            clock += 10 * 60_000L
            reminders.refresh()
            awaitMembers(2)
            val removed = second[0].medicationId
            val unaffected = survivor[0].medicationId
            val remainingDelivery = repo.dao.delivery(survivor[1].id)
            repo.deleteMedication(removed)
            reminders.refresh()
            val card = awaitMembers(1)
            assertEquals(survivor[1].name, card.extras.getCharSequence(Notification.EXTRA_BIG_TEXT).toString())
            assertNotNull(survivorDelivery)
            assertEquals(remainingDelivery, repo.dao.delivery(survivor[1].id))
            assertTrue(second.none { repo.dao.delivery(it.id) != null })
            assertEquals(clock + 5 * 60_000L, reminders.nextScheduled.value)
            val after = repo.snapshot()
            assertTrue(after.medications.none { it.id == removed })
            assertTrue(after.schedules.none { it.medicationId == removed })
            assertTrue(after.stock.none { it.medicationId == removed })
            assertTrue(after.marks.none { it.medicationId == removed })
            assertEquals(before.medications.first { it.id == unaffected }, after.medications.first { it.id == unaffected })
            assertEquals(before.stock.filter { it.medicationId == unaffected }, after.stock.filter { it.medicationId == unaffected })
            assertEquals(before.marks.filter { it.medicationId == unaffected }, after.marks.filter { it.medicationId == unaffected })
        } finally {
            try {
                repo.updatePreferences { it.copy(reminders = false) }
                reminders.refresh()
            } finally {
                database.close()
            }
        }
    }

    @Test fun firstGroupedRefreshRestoresRecentLegacyDeliveriesWithoutSpendingRepeats() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val manager = context.getSystemService(NotificationManager::class.java)
        val database = Room.inMemoryDatabaseBuilder(context, PillDatabase::class.java).build()
        val date = localDateTime(System.currentTimeMillis()).toLocalDate().plusDays(1)
        val group = ReminderGroup(date.toEpochDay(), 600)
        val now = group.timestamp() + 60_000
        val repo = PillRepository(database) { group.timestamp() }
        val reminders = Reminders(context, repo) { now }
        val state = context.getSharedPreferences("reminder_delivery", Context.MODE_PRIVATE)
        try {
            repo.updatePreferences { it.copy(sound = false, vibration = false) }
            val oldRows = (1..2).map { index ->
                val med = Medication(UUID.randomUUID().toString(), "Legacy sample $index", Form.TABLET, index)
                repo.saveMedication(med, Schedule("", med.id, med.name, med.form, med.color, "",
                    1_000_000, group.day, group.day, 127, listOf(group.minute), 0))
                val event = requireNotNull(repo.dao.currentSchedule(med.id)).occurrences(group.day).single()
                Delivery(event.id, group.day, 1, now + 300_000).also { repo.dao.saveDelivery(it) }
            }
            state.edit().remove("grouped_notifications").commit()
            reminders.refresh()
            withTimeout(3_000) {
                while (manager.activeNotifications.none { it.tag == group.tag && it.notification.number == 2 }) delay(25)
            }
            assertEquals(oldRows.toSet(), repo.dao.deliveries().toSet())
            assertEquals(now + 300_000, reminders.nextScheduled.value)
        } finally {
            try {
                repo.updatePreferences { it.copy(reminders = false) }
                reminders.refresh()
            } finally {
                database.close()
            }
        }
    }

    @Test fun earlyGroupConfirmationRemovesAlarmsAndUndoRestoresInitialDeliveryAndRepeats() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = Room.inMemoryDatabaseBuilder(context, PillDatabase::class.java).build()
        val date = localDateTime(System.currentTimeMillis()).toLocalDate().plusDays(1)
        var clock = date.atTime(8, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val repo = PillRepository(database) { clock }
        val reminders = Reminders(context, repo) { clock }
        try {
            repo.updatePreferences { it.copy(repeats = 2, repeatMinutes = 5, sound = false) }
            val day = date.toEpochDay()
            val events = (1..2).map { number ->
                val med = Medication(UUID.randomUUID().toString(), "Fictional early intake $number", Form.TABLET, 0)
                repo.saveMedication(med, Schedule("", med.id, med.name, med.form, med.color, "",
                    1_000_000, day, day, 127, listOf(540), 0))
                requireNotNull(repo.dao.currentSchedule(med.id)).occurrences(day).single()
            }
            val ids = events.map { it.id }
            val planned = events.first().timestamp()
            reminders.refresh()
            assertEquals(planned, reminders.nextScheduled.value)
            assertEquals(ids, repo.markEvents(events, MarkKind.TAKEN, allowEarlyToday = true))
            reminders.refresh()
            assertNull(reminders.nextScheduled.value)
            ids.forEach { assertNull(repo.dao.delivery(it)) }

            repo.undo(listOf(ids.first()))
            reminders.refresh()
            assertEquals(planned, reminders.nextScheduled.value)

            clock = planned
            reminders.refresh()
            assertEquals(1, repo.dao.delivery(ids.first())?.sent)
            assertNull(repo.dao.delivery(ids.last()))
            repo.undo(listOf(ids.last()))
            reminders.refresh()
            val repeat = planned + 5 * 60_000L
            ids.forEach { id ->
                val delivery = requireNotNull(repo.dao.delivery(id))
                assertEquals(1, delivery.sent)
                assertEquals(repeat, delivery.nextAt)
            }
            assertEquals(repeat, reminders.nextScheduled.value)
        } finally {
            try {
                repo.updatePreferences { it.copy(reminders = false) }
                reminders.refresh()
            } finally {
                database.close()
            }
        }
    }

    @Test fun temporaryPauseSuppressesNotificationsAndResumesNextDay() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val notifications = context.getSystemService(NotificationManager::class.java)
        val database = Room.inMemoryDatabaseBuilder(context, PillDatabase::class.java).build()
        val date = localDateTime(System.currentTimeMillis()).toLocalDate().plusDays(1)
        var clock = date.atTime(7, 30).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val repo = PillRepository(database) { clock }
        val reminders = Reminders(context, repo) { clock }
        try {
            assumeTrue("Grant POST_NOTIFICATIONS before running this test", reminders.access().notifications)
            val day = date.toEpochDay()
            val med = Medication(UUID.randomUUID().toString(), "Fictional paused alert", Form.OTHER, 0)
            repo.saveMedication(med, Schedule("", med.id, med.name, med.form, med.color, "",
                1_000_000, day, null, 127, listOf(480), 0))
            repo.pauseUntil(med.id, day)
            val current = requireNotNull(repo.dao.currentSchedule(med.id))
            val pausedEvent = current.occurrences(day).single()
            val pausedGroup = ReminderGroup(pausedEvent.day, pausedEvent.minute)
            notifications.cancelAll()
            reminders.refresh()
            assertNull(repo.dao.delivery(pausedEvent.id))
            assertTrue(reminders.pendingIntakes(pausedGroup).isEmpty())
            val expected = date.plusDays(1).atTime(8, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
            assertEquals(expected, reminders.nextScheduled.value)

            clock = expected
            reminders.refresh()
            val resumeEvent = current.occurrences(day + 1).single()
            val resumeGroup = ReminderGroup(resumeEvent.day, resumeEvent.minute)
            withTimeout(3_000) {
                while (notifications.activeNotifications.none { it.tag == resumeGroup.tag }) delay(25)
            }
            assertEquals(listOf(resumeEvent), reminders.pendingIntakes(resumeGroup))
            assertEquals(1, repo.dao.delivery(resumeEvent.id)?.sent)
        } finally {
            try {
                repo.updatePreferences { it.copy(reminders = false) }
                reminders.refresh()
            } finally {
                database.close()
            }
        }
    }

    @Test fun unlimitedRepeatsStopAtLocalMidnight() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val notifications = context.getSystemService(NotificationManager::class.java)
        val database = Room.inMemoryDatabaseBuilder(context, PillDatabase::class.java).build()
        val date = localDateTime(System.currentTimeMillis()).toLocalDate()
        val midnight = date.plusDays(1).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        var clock = midnight - 7 * 60_000L
        val repo = PillRepository(database) { clock }
        val reminders = Reminders(context, repo) { clock }
        try {
            repo.updatePreferences { it.copy(repeats = UNLIMITED_REPEATS, repeatMinutes = 5, ongoingReminders = true) }
            val day = date.toEpochDay()
            val med = Medication(UUID.randomUUID().toString(), "Fictional midnight alert", Form.OTHER, 0)
            repo.saveMedication(med, Schedule("", med.id, med.name, med.form, med.color, "",
                1_000_000, day, day, 127, listOf(23 * 60 + 53), 0))
            val event = requireNotNull(repo.dao.currentSchedule(med.id)).occurrences(day).single()
            val group = ReminderGroup(event.day, event.minute)
            reminders.refresh()
            val first = requireNotNull(repo.dao.delivery(event.id))
            assertEquals(1, first.sent)
            clock = requireNotNull(first.nextAt)
            reminders.refresh()
            val last = requireNotNull(repo.dao.delivery(event.id))
            assertEquals(2, last.sent)
            assertEquals(midnight, last.nextAt)
            reminders.refresh()
            assertEquals(last, repo.dao.delivery(event.id))
            clock = midnight
            reminders.refresh()
            assertEquals(last.copy(nextAt = null), repo.dao.delivery(event.id))
            assertNull(repo.dao.mark(event.id))
            withTimeout(3_000) {
                while (notifications.activeNotifications.any { it.tag == group.tag }) delay(25)
            }
        } finally {
            try {
                repo.updatePreferences { it.copy(reminders = false) }
                reminders.refresh()
            } finally {
                database.close()
            }
        }
    }
}
