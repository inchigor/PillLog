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
import com.pilllog.app.reminder.Reminders
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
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

            reminders.refresh()
            val first = requireNotNull(repo.dao.delivery(event.id))
            assertEquals(1, first.sent)
            assertEquals(clock + 5 * 60_000L, first.nextAt)
            suspend fun awaitReminder(ongoing: Boolean): Notification = withTimeout(3_000) {
                while (true) {
                    val notification = notifications.activeNotifications.firstOrNull { it.tag == event.id }?.notification
                    if (notification != null && (notification.flags and Notification.FLAG_ONGOING_EVENT != 0) == ongoing) {
                        return@withTimeout notification
                    }
                    delay(25)
                }
                error("Unreachable")
            }
            suspend fun awaitRemoval() = withTimeout(3_000) {
                while (notifications.activeNotifications.any { it.tag == event.id }) delay(25)
            }

            val notification = awaitReminder(ongoing = true)
            assertEquals(context.getString(R.string.app_name), notification.extras.getString(Notification.EXTRA_TITLE))
            assertEquals(Notification.VISIBILITY_PRIVATE, notification.visibility)
            assertEquals(2, notification.actions.size)
            assertNull(notification.publicVersion.actions)
            if (Build.VERSION.SDK_INT >= 31) assertTrue(notification.actions.first().isAuthenticationRequired)
            assertEquals(event, reminders.pendingIntake(event.id))
            assertNull(repo.dao.mark(event.id))
            assertEquals(3_000_000L, repo.dao.medication(med.id)?.stock)

            val posted = notifications.activeNotifications.first { it.tag == event.id }
            assertNotNull(posted.notification.deleteIntent)
            notifications.cancel(posted.tag, posted.id)
            reminders.dismissed(event.id)
            awaitRemoval()
            reminders.refresh()
            assertEquals(first, repo.dao.delivery(event.id))
            assertNull(repo.dao.mark(event.id))
            assertFalse(notifications.activeNotifications.any { it.tag == event.id })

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
            assertNull(reminders.pendingIntake(event.id))
            assertEquals(2_000_000L, repo.dao.medication(med.id)?.stock)
            awaitRemoval()
            clock += 5 * 60_000L
            reminders.refresh()
            assertFalse(notifications.activeNotifications.any { it.tag == event.id })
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
                while (notifications.activeNotifications.any { it.tag == event.id }) delay(25)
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
