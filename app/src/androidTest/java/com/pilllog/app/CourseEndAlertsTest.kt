package com.pilllog.app

import android.app.NotificationManager
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.pilllog.app.data.Form
import com.pilllog.app.data.Medication
import com.pilllog.app.data.PillDatabase
import com.pilllog.app.data.PillRepository
import com.pilllog.app.data.Schedule
import com.pilllog.app.data.wallMinute
import com.pilllog.app.reminder.CourseEndAlerts
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class CourseEndAlertsTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val day = LocalDate.of(2026, 12, 4)
    private val dbName = "course-${UUID.randomUUID()}.db"
    private var clock = day.atTime(8, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    private lateinit var db: PillDatabase
    private lateinit var repo: PillRepository
    private lateinit var alerts: CourseEndAlerts

    @Before fun open() {
        db = Room.databaseBuilder(context, PillDatabase::class.java, dbName).build()
        repo = PillRepository(db) { clock }
        alerts = CourseEndAlerts(context, repo) { clock }
    }

    @After fun close() {
        db.close()
        context.deleteDatabase(dbName)
    }

    @Test fun lastDayNoticeIsSilentAndDeduplicatedAcrossScheduleEdits() = runBlocking {
        val notifications = context.getSystemService(NotificationManager::class.java)
        assumeTrue("Grant POST_NOTIFICATIONS before running this test", notifications.areNotificationsEnabled())
        val med = Medication(UUID.randomUUID().toString(), "Fictional course", Form.TABLET, 3)
        val plan = Schedule("", med.id, med.name, med.form, med.color, "",
            125_000, day.toEpochDay(), day.toEpochDay(), 127, listOf(480), 0)
        repo.saveMedication(med, plan)
        repo.updatePreferences { it.copy(courseEndAlerts = true) }
        assertEquals(day.atTime(9, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(),
            alerts.nextCheckAt())

        clock = day.atTime(9, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        alerts.refresh()
        assertEquals(listOf("${med.id}/${day.toEpochDay()}"), repo.dao.courseNotices().map { it.noticeKey })
        val posted = withTimeout(3_000) {
            while (true) {
                val current = notifications.activeNotifications
                    .firstOrNull { it.id == 32 && it.tag == med.id }?.notification
                if (current != null) return@withTimeout current
                delay(25)
            }
            error("Unreachable")
        }
        assertEquals(context.getString(R.string.course_end_title),
            posted.extras.getCharSequence("android.title")?.toString())
        assertEquals(context.getString(R.string.course_end_text), posted.extras.getCharSequence("android.text")?.toString())
        assertFalse(posted.extras.getCharSequence("android.bigText")?.toString().orEmpty().contains(med.name))
        assertNotEquals(context.getString(R.string.app_name),
            posted.extras.getCharSequence("android.title")?.toString())
        assertEquals(1, notifications.activeNotifications.count { it.id == 32 && it.tag == med.id })

        alerts.refresh()
        assertEquals(1, repo.dao.courseNotices().size)

        repo.saveMedication(med, plan.copy(minutes = listOf(540), effectiveFrom = wallMinute(day.toEpochDay(), 0)))
        alerts.refresh()
        assertEquals(1, repo.dao.courseNotices().size)
        assertEquals(1, notifications.activeNotifications.count { it.id == 32 && it.tag == med.id })
        notifications.cancel(med.id, 32)
        assertTrue(repo.dao.courseNotices().isNotEmpty())
    }

    @Test fun publicNoticeShowsMedicationNameAndNeutralExplanation() = runBlocking {
        val notifications = context.getSystemService(NotificationManager::class.java)
        assumeTrue("Grant POST_NOTIFICATIONS before running this test", notifications.areNotificationsEnabled())
        val med = Medication(UUID.randomUUID().toString(), "Fictional public course", Form.TABLET, 4)
        val plan = Schedule("", med.id, med.name, med.form, med.color, "",
            125_000, day.toEpochDay(), day.toEpochDay(), 127, listOf(480), 0)
        repo.saveMedication(med, plan)
        repo.updatePreferences { it.copy(courseEndAlerts = true, privateNotifications = false) }
        clock = day.atTime(9, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        alerts.refresh()
        val posted = withTimeout(3_000) {
            while (true) {
                val current = notifications.activeNotifications
                    .firstOrNull { it.id == 32 && it.tag == med.id }?.notification
                if (current != null) return@withTimeout current
                delay(25)
            }
            error("Unreachable")
        }
        assertEquals(context.getString(R.string.course_end_title),
            posted.extras.getCharSequence("android.title")?.toString())
        assertEquals(med.name, posted.extras.getCharSequence("android.text")?.toString())
        val bigText = posted.extras.getCharSequence("android.bigText")?.toString().orEmpty()
        assertTrue(bigText.contains(med.name))
        assertTrue(bigText.contains(context.getString(R.string.course_end_text)))
        notifications.cancel(med.id, 32)
    }

    @Test fun privacyChangeReconcilesExistingCourseEndCardAndDisablingCancelsIt() = runBlocking {
        val notifications = context.getSystemService(NotificationManager::class.java)
        assumeTrue("Grant POST_NOTIFICATIONS before running this test", notifications.areNotificationsEnabled())
        val med = Medication(UUID.randomUUID().toString(), "Fictional private course", Form.TABLET, 5)
        val plan = Schedule("", med.id, med.name, med.form, med.color, "",
            125_000, day.toEpochDay(), day.toEpochDay(), 127, listOf(480), 0)
        repo.saveMedication(med, plan)
        repo.updatePreferences { it.copy(courseEndAlerts = true, privateNotifications = false) }
        clock = day.atTime(9, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        alerts.refresh()
        suspend fun card(): android.service.notification.StatusBarNotification = withTimeout(3_000) {
            while (true) {
                val current = notifications.activeNotifications.firstOrNull { it.id == 32 && it.tag == med.id }
                if (current != null) return@withTimeout current
                delay(25)
            }
            error("Unreachable")
        }
        val publicCard = card()
        assertEquals(med.name, publicCard.notification.extras.getCharSequence("android.text")?.toString())

        repo.updatePreferences { it.copy(privateNotifications = true) }
        alerts.refresh()
        val privateCard = card()
        assertEquals(context.getString(R.string.course_end_text),
            privateCard.notification.extras.getCharSequence("android.text")?.toString())
        assertFalse(privateCard.notification.extras.getCharSequence("android.bigText")?.toString().orEmpty().contains(med.name))
        assertTrue(privateCard.notification.visibility == android.app.Notification.VISIBILITY_PRIVATE)

        repo.updatePreferences { it.copy(courseEndAlerts = false) }
        alerts.refresh()
        assertTrue(notifications.activeNotifications.none { it.id == 32 && it.tag == med.id })
    }
}
