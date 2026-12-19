package com.pilllog.app

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.pilllog.app.data.Appointment
import com.pilllog.app.data.Doctor
import com.pilllog.app.data.PillDatabase
import com.pilllog.app.data.PillRepository
import com.pilllog.app.reminder.AppointmentAlerts
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class AppointmentAlertsTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val day = LocalDate.of(2026, 12, 4)
    private val dbName = "appointments-${UUID.randomUUID()}.db"
    private var clock = day.atTime(8, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    private lateinit var db: PillDatabase
    private lateinit var repo: PillRepository
    private lateinit var alerts: AppointmentAlerts
    private lateinit var notifications: NotificationManager

    @Before fun open() {
        db = Room.databaseBuilder(context, PillDatabase::class.java, dbName).build()
        repo = PillRepository(db) { clock }
        alerts = AppointmentAlerts(context, repo, now = { clock })
        notifications = context.getSystemService(NotificationManager::class.java)
        notifications.cancelAll()
    }

    @After fun close() {
        notifications.cancelAll()
        db.close()
        context.deleteDatabase(dbName)
    }

    private suspend fun create(hour: Int = 10, minute: Int = 30): Pair<Doctor, Appointment> {
        val doctor = Doctor(UUID.randomUUID().toString(), "Fictional doctor", "Therapist", "Fictional clinic")
        repo.saveDoctor(doctor)
        val appointment = Appointment(UUID.randomUUID().toString(), doctor.id,
            day.plusDays(3).toEpochDay(), hour * 60 + minute)
        repo.saveAppointment(appointment)
        return doctor to appointment
    }

    private fun at(local: java.time.LocalDateTime) = local.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    private suspend fun posted(appointment: Appointment): Notification = withTimeout(3_000) {
        while (true) {
            val current = notifications.activeNotifications
                .firstOrNull { it.id in setOf(34, 35, 36) && it.tag == appointment.id }?.notification
            if (current != null) return@withTimeout current
            delay(25)
        }
        error("Unreachable")
    }

    @Test fun dayBeforeAndTwoHoursNoticesAreScheduledPostedAndDeduplicated() = runBlocking {
        assumeTrue("Grant POST_NOTIFICATIONS before running this test", notifications.areNotificationsEnabled())
        repo.updatePreferences { it.copy(appointmentAlerts = true, privateNotifications = true) }
        val (_, appointment) = create()
        val timestamp = appointment.timestamp()

        assertEquals(at(day.plusDays(2).atTime(9, 0)), alerts.nextCheckAt())
        clock = at(day.plusDays(2).atTime(9, 0))
        alerts.refresh()
        val saved = requireNotNull(repo.dao.appointment(appointment.id))
        assertEquals(clock, saved.dayNotifiedAt)
        assertNull(saved.soonNotifiedAt)
        assertEquals(context.getString(R.string.appointment_reminder_title),
            posted(appointment).extras.getCharSequence(Notification.EXTRA_TITLE)?.toString())
        assertFalse(posted(appointment).extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()
            .orEmpty().contains("Fictional doctor"))
        assertEquals(timestamp - 2 * 60 * 60 * 1000L, alerts.nextCheckAt())

        alerts.refresh()
        assertEquals(1, notifications.activeNotifications.count { it.id == 34 && it.tag == appointment.id })

        clock = timestamp - 2 * 60 * 60 * 1000L
        alerts.refresh()
        val soon = requireNotNull(repo.dao.appointment(appointment.id))
        assertEquals(clock, soon.soonNotifiedAt)
        assertEquals(context.getString(R.string.appointment_reminder_soon_title),
            posted(appointment).extras.getCharSequence(Notification.EXTRA_TITLE)?.toString())
        // The two-hours card replaces the day-before card instead of silently updating it.
        assertEquals(listOf(35), notifications.activeNotifications.filter { it.tag == appointment.id }.map { it.id })
        // The visit itself is still announced at its time.
        assertEquals(timestamp, alerts.nextCheckAt())

        repo.saveAppointment(soon.copy(attended = true))
        assertNull(alerts.nextCheckAt())
    }

    @Test fun chosenDayNoticeTimeAndLeadDriveTheSchedule() = runBlocking {
        assumeTrue("Grant POST_NOTIFICATIONS before running this test", notifications.areNotificationsEnabled())
        repo.updatePreferences { it.copy(appointmentAlerts = true) }
        val (_, base) = create()
        val appointment = base.copy(dayNoticeMinute = 480, leadMinutes = 60)
        repo.saveAppointment(appointment)
        val timestamp = appointment.timestamp()

        assertEquals(at(day.plusDays(2).atTime(8, 0)), alerts.nextCheckAt())
        clock = at(day.plusDays(2).atTime(8, 0))
        alerts.refresh()
        assertEquals(clock, repo.dao.appointment(appointment.id)?.dayNotifiedAt)
        assertEquals(timestamp - 60 * 60_000L, alerts.nextCheckAt())

        clock = timestamp - 60 * 60_000L
        alerts.refresh()
        assertEquals(clock, repo.dao.appointment(appointment.id)?.soonNotifiedAt)
        assertEquals(context.getString(R.string.appointment_reminder_soon_title),
            posted(appointment).extras.getCharSequence(Notification.EXTRA_TITLE)?.toString())
        assertEquals(timestamp, alerts.nextCheckAt())
    }

    @Test fun leadNoticeDoesNotRetireALaterDayNotice() = runBlocking {
        assumeTrue("Grant POST_NOTIFICATIONS before running this test", notifications.areNotificationsEnabled())
        repo.updatePreferences { it.copy(appointmentAlerts = true) }
        val (_, base) = create(hour = 8, minute = 0)
        // The day-before notice at 22:00 is later than the 12-hour lead at 20:00.
        val appointment = base.copy(dayNoticeMinute = 22 * 60, leadMinutes = 720)
        repo.saveAppointment(appointment, rearmNotices = true)

        clock = at(day.plusDays(2).atTime(20, 0))
        alerts.refresh()
        val afterLead = requireNotNull(repo.dao.appointment(appointment.id))
        assertEquals(clock, afterLead.soonNotifiedAt)
        assertNull(afterLead.dayNotifiedAt)

        clock = at(day.plusDays(2).atTime(22, 0))
        alerts.refresh()
        assertEquals(clock, repo.dao.appointment(appointment.id)?.dayNotifiedAt)
        assertEquals(context.getString(R.string.appointment_reminder_title),
            posted(appointment).extras.getCharSequence(Notification.EXTRA_TITLE)?.toString())

        // Turning both notices off removes the card.
        repo.saveAppointment(appointment.copy(dayNoticeMinute = null, leadMinutes = 0), rearmNotices = true)
        alerts.refresh()
        assertTrue(notifications.activeNotifications.none { it.tag == appointment.id })
    }

    @Test fun visitTimeNoticeIsPostedAtTheVisit() = runBlocking {
        assumeTrue("Grant POST_NOTIFICATIONS before running this test", notifications.areNotificationsEnabled())
        repo.updatePreferences { it.copy(appointmentAlerts = true) }
        val (_, base) = create()
        val appointment = base.copy(dayNoticeMinute = null, leadMinutes = 0)
        repo.saveAppointment(appointment, rearmNotices = true)
        val timestamp = appointment.timestamp()
        assertEquals(timestamp, alerts.nextCheckAt())
        clock = timestamp
        alerts.refresh()
        assertEquals(clock, repo.dao.appointment(appointment.id)?.visitNotifiedAt)
        assertEquals(context.getString(R.string.appointment_reminder_time_title),
            posted(appointment).extras.getCharSequence(Notification.EXTRA_TITLE)?.toString())
        assertNull(alerts.nextCheckAt())
    }

    @Test fun freeAppointmentIsRemindedByItsTitle() = runBlocking {
        assumeTrue("Grant POST_NOTIFICATIONS before running this test", notifications.areNotificationsEnabled())
        repo.updatePreferences { it.copy(appointmentAlerts = true, privateNotifications = false) }
        val free = Appointment(UUID.randomUUID().toString(), null, day.plusDays(3).toEpochDay(), 600,
            title = "Fictional lab")
        repo.saveAppointment(free)
        clock = at(day.plusDays(2).atTime(9, 0))
        alerts.refresh()
        val text = posted(free).extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString().orEmpty()
        assertTrue(text.contains("Fictional lab"))
        assertEquals(clock, repo.dao.appointment(free.id)?.dayNotifiedAt)
    }

    @Test fun publicNoticeNamesTheDoctorAndAttendedVisitsAreNotScheduled() = runBlocking {
        assumeTrue("Grant POST_NOTIFICATIONS before running this test", notifications.areNotificationsEnabled())
        repo.updatePreferences { it.copy(appointmentAlerts = true, privateNotifications = false) }
        val (_, appointment) = create()
        clock = at(day.plusDays(2).atTime(9, 0))
        alerts.refresh()
        val text = posted(appointment).extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString().orEmpty()
        assertTrue(text.contains("Fictional doctor"))

        val attended = requireNotNull(repo.dao.appointment(appointment.id)).copy(attended = true)
        repo.saveAppointment(attended)
        assertNull(alerts.nextCheckAt())
    }
}
