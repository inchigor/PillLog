package com.pilllog.app.reminder

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.app.NotificationCompat
import com.pilllog.app.MainActivity
import com.pilllog.app.R
import com.pilllog.app.data.CourseNotice
import com.pilllog.app.data.Medication
import com.pilllog.app.data.PillRepository
import com.pilllog.app.data.Preferences
import com.pilllog.app.data.localDateTime
import com.pilllog.app.data.notificationsPausedOn
import com.pilllog.app.data.wallMinute
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

internal const val OPEN_MEDICATION = "com.pilllog.app.OPEN_MEDICATION"
private const val CHANNEL = "course_end"
private const val NOTIFICATION_ID = 32
private val NOTICE_TIME = LocalTime.of(9, 0)

class CourseEndAlerts(
    private val context: Context,
    private val repo: PillRepository,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val manager = context.getSystemService(NotificationManager::class.java)
    private val mutex = Mutex()

    private fun visibility(prefs: Preferences) =
        if (prefs.privateNotifications) NotificationCompat.VISIBILITY_PRIVATE else NotificationCompat.VISIBILITY_PUBLIC

    suspend fun refresh() = mutex.withLock {
        val prefs = repo.dao.preferences() ?: Preferences()
        val activeCards = manager.activeNotifications.filter { it.id == NOTIFICATION_ID }
        if (!prefs.courseEndAlerts || !manager.areNotificationsEnabled()) {
            activeCards.forEach { manager.cancel(it.tag, NOTIFICATION_ID) }
            return@withLock
        }
        activeCards.forEach { active ->
            val med = active.tag?.let { repo.dao.medication(it) }
            if (med == null || med.archived) {
                manager.cancel(active.tag, NOTIFICATION_ID)
            } else if (active.notification.visibility != visibility(prefs)) {
                if (!post(med, prefs)) manager.cancel(active.tag, NOTIFICATION_ID)
            }
        }
        val at = now()
        val today = localDateTime(at).toLocalDate().toEpochDay()
        val time = localDateTime(at).toLocalTime()
        val nowWall = localDateTime(at).wallMinute()
        val notices = repo.dao.courseNotices().map { it.noticeKey }.toHashSet()
        val meds = repo.dao.medications().associateBy { it.id }
        for (schedule in repo.dao.currentSchedules()) {
            val med = meds[schedule.medicationId] ?: continue
            val end = schedule.endDay ?: continue
            if (med.archived || med.schedulePaused || med.notificationsPausedOn(today) ||
                schedule.effectiveFrom > nowWall) continue
            val key = "${med.id}/$end"
            if (key in notices) continue
            when {
                end < today -> repo.dao.saveCourseNotice(CourseNotice(key, at))
                end > today || time < NOTICE_TIME -> Unit
                post(med, prefs) -> repo.dao.saveCourseNotice(CourseNotice(key, at))
            }
        }
    }

    suspend fun nextCheckAt(): Long? {
        val prefs = repo.dao.preferences() ?: Preferences()
        if (!prefs.courseEndAlerts) return null
        val at = now()
        val today = localDateTime(at).toLocalDate().toEpochDay()
        val nowWall = localDateTime(at).wallMinute()
        val notices = repo.dao.courseNotices().map { it.noticeKey }.toHashSet()
        val meds = repo.dao.medications().associateBy { it.id }
        return repo.dao.currentSchedules().asSequence().mapNotNull { schedule ->
            val med = meds[schedule.medicationId] ?: return@mapNotNull null
            val end = schedule.endDay ?: return@mapNotNull null
            if (med.archived || med.schedulePaused || med.notificationsPausedOn(today) ||
                schedule.effectiveFrom > nowWall) return@mapNotNull null
            if ("${med.id}/$end" in notices) return@mapNotNull null
            val dueDay = LocalDate.ofEpochDay(end)
            if (dueDay.toEpochDay() < today) return@mapNotNull null
            val due = dueDay.atTime(NOTICE_TIME).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
            due.takeIf { it > at }
        }.minOrNull()
    }

    private fun post(med: Medication, prefs: Preferences): Boolean {
        if (!manager.areNotificationsEnabled()) return false
        val channel = manager.getNotificationChannel(CHANNEL) ?: run {
            manager.createNotificationChannel(NotificationChannel(CHANNEL,
                context.getString(R.string.course_end_channel), NotificationManager.IMPORTANCE_LOW).apply {
                setSound(null, null)
                enableVibration(false)
            })
            manager.getNotificationChannel(CHANNEL)
        } ?: return false
        if (channel.importance == NotificationManager.IMPORTANCE_NONE || !manager.isGroupOpen(channel)) return false
        val open = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java)
            .setAction(OPEN_MEDICATION)
            .setData(Uri.Builder().scheme("pilllog").authority("medication").appendPath(med.id).build())
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val private = prefs.privateNotifications
        val title = context.getString(R.string.course_end_title)
        val public = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(context.getString(R.string.course_end_private))
            .setSilent(true)
            .build()
        return try {
            val builder = NotificationCompat.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(title)
                .setContentText(if (private) context.getString(R.string.course_end_text) else med.name)
                .setStyle(NotificationCompat.BigTextStyle().bigText(
                    if (private) context.getString(R.string.course_end_text)
                    else "${med.name}\n${context.getString(R.string.course_end_text)}"))
                .setCategory(NotificationCompat.CATEGORY_STATUS)
                .setVisibility(visibility(prefs))
                .setPublicVersion(public)
                .setContentIntent(open)
                .setAutoCancel(true)
                .setOnlyAlertOnce(true)
                .setSilent(true)
            manager.notify(med.id, NOTIFICATION_ID, builder.build())
            true
        } catch (_: SecurityException) {
            false
        }
    }
}
