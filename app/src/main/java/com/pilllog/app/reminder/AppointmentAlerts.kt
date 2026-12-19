package com.pilllog.app.reminder

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.text.format.DateFormat
import androidx.core.app.NotificationCompat
import androidx.room.withTransaction
import com.pilllog.app.MainActivity
import com.pilllog.app.R
import com.pilllog.app.data.Appointment
import com.pilllog.app.data.Doctor
import com.pilllog.app.data.PillRepository
import com.pilllog.app.data.Preferences
import com.pilllog.app.data.localDateTime
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.Date

internal const val OPEN_DOCTORS = "com.pilllog.app.OPEN_DOCTORS"
private const val CHANNEL = "appointments"
private const val DAY_ID = 34
private const val SOON_ID = 35
private const val NOTICE_SLACK_MS = 5_000L
private const val CARD_GRACE_MS = 60 * 60 * 1000L

/** Day-before and lead-time notices for planned doctor visits. */
class AppointmentAlerts(
    private val context: Context,
    private val repo: PillRepository,
    private val now: () -> Long = System::currentTimeMillis,
    channel: ((Preferences) -> NotificationChannel?)? = null,
) {
    private val manager = context.getSystemService(NotificationManager::class.java)
    private val mutex = Mutex()
    private val channel: (Preferences) -> NotificationChannel? = channel ?: { defaultChannel() }

    private fun dayNoticeAt(appointment: Appointment): Long? =
        appointment.dayNoticeMinute?.let { minute ->
            LocalDate.ofEpochDay(appointment.day).minusDays(1).atTime(LocalTime.ofSecondOfDay(minute * 60L))
                .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        }

    private fun leadNoticeAt(appointment: Appointment): Long? =
        appointment.leadMinutes.takeIf { it > 0 }?.let { appointment.timestamp() - it * 60_000L }

    private fun appointmentCards() = manager.activeNotifications.filter { it.id == DAY_ID || it.id == SOON_ID }

    suspend fun refresh() = mutex.withLock {
        val prefs = repo.dao.preferences() ?: Preferences()
        val at = now()
        val doctors = repo.dao.doctors().associateBy { it.id }
        val appointments = repo.dao.appointments()
        val live = appointments.associateBy { it.id }
        // A card must always describe the saved visit as it is now: same time, same text,
        // same doctor, still planned and still wanted by today's notice settings.
        appointmentCards().forEach { active ->
            val appointment = active.tag?.let(live::get)
            val doctor = appointment?.let { doctors[it.doctorId] }
            if (appointment == null || doctor == null || appointment.attended != null ||
                appointment.timestamp() <= at ||
                (appointment.dayNoticeMinute == null && appointment.leadMinutes == 0)
            ) {
                manager.cancel(active.tag, active.id)
                return@forEach
            }
            val expected = noticeText(appointment, doctor, prefs, at)
            val current = active.notification.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()
            val changed = active.notification.`when` != appointment.timestamp() || expected != current ||
                active.notification.visibility != visibility(prefs)
            if (changed && !post(appointment, doctor, prefs, active.id == SOON_ID, quiet = true)) {
                manager.cancel(active.tag, active.id)
            }
        }
        if (!prefs.appointmentAlerts || !manager.areNotificationsEnabled()) {
            appointmentCards().forEach { manager.cancel(it.tag, it.id) }
            return@withLock
        }
        for (appointment in appointments) {
            if (appointment.attended != null) continue
            val doctor = doctors[appointment.doctorId] ?: continue
            val timestamp = appointment.timestamp()
            if (timestamp <= at) continue
            val leadAt = leadNoticeAt(appointment)
            val dayAt = dayNoticeAt(appointment)
            when {
                leadAt != null && appointment.soonNotifiedAt == null && at >= leadAt ->
                    if (post(appointment, doctor, prefs, soon = true)) mark(appointment, at, soon = true)
                dayAt != null && appointment.dayNotifiedAt == null && at >= dayAt ->
                    if (post(appointment, doctor, prefs, soon = false)) mark(appointment, at, soon = false)
            }
        }
    }

    suspend fun nextCheckAt(): Long? {
        val prefs = repo.dao.preferences() ?: Preferences()
        if (!prefs.appointmentAlerts || !manager.areNotificationsEnabled()) return null
        val at = now()
        return repo.dao.appointments().asSequence().mapNotNull { appointment ->
            if (appointment.attended != null) return@mapNotNull null
            val timestamp = appointment.timestamp()
            if (timestamp <= at) return@mapNotNull null
            // A notice due within the slack is still scheduled shortly ahead, so the alarm that
            // just fired posts it instead of losing it to the gap between refresh and this call.
            listOfNotNull(
                dayNoticeAt(appointment)?.takeIf { appointment.dayNotifiedAt == null && it > at - NOTICE_SLACK_MS },
                leadNoticeAt(appointment)?.takeIf { appointment.soonNotifiedAt == null && it > at - NOTICE_SLACK_MS },
            ).minOrNull()?.let { maxOf(it, at + 2_000L) }
        }.minOrNull()
    }

    private suspend fun mark(appointment: Appointment, at: Long, soon: Boolean) {
        repo.database.withTransaction {
            val current = repo.dao.appointment(appointment.id) ?: return@withTransaction
            // An edit between posting and marking leaves the notice for the next reconciliation.
            if (current.day != appointment.day || current.minute != appointment.minute ||
                current.dayNoticeMinute != appointment.dayNoticeMinute || current.leadMinutes != appointment.leadMinutes
            ) return@withTransaction
            val dayAt = dayNoticeAt(current)
            repo.dao.saveAppointment(if (soon) current.copy(
                // A day-before notice still ahead keeps its own alarm.
                dayNotifiedAt = current.dayNotifiedAt ?: at.takeIf { dayAt == null || dayAt <= at },
                soonNotifiedAt = at,
            ) else current.copy(dayNotifiedAt = at))
        }
    }

    private fun defaultChannel(): NotificationChannel? {
        manager.getNotificationChannel(CHANNEL)?.let { return it }
        manager.createNotificationChannel(NotificationChannel(CHANNEL,
            context.getString(R.string.appointment_channel), NotificationManager.IMPORTANCE_DEFAULT))
        return manager.getNotificationChannel(CHANNEL)
    }

    private fun visibility(prefs: Preferences) =
        if (prefs.privateNotifications) NotificationCompat.VISIBILITY_PRIVATE else NotificationCompat.VISIBILITY_PUBLIC

    private fun noticeText(appointment: Appointment, doctor: Doctor, prefs: Preferences, at: Long): String {
        val timestamp = appointment.timestamp()
        val time = DateFormat.getTimeFormat(context).format(Date(timestamp))
        val date = LocalDate.ofEpochDay(appointment.day)
        // "Today" stays true until midnight; other days use the date, never "tomorrow",
        // because a card posted before midnight would silently become wrong.
        val whenText = if (date == localDateTime(at).toLocalDate()) {
            context.getString(R.string.appointment_reminder_today, time)
        } else context.getString(R.string.appointment_reminder_at,
            DateFormat.getMediumDateFormat(context).format(Date(timestamp)), time)
        return if (prefs.privateNotifications) whenText
        else context.getString(R.string.appointment_reminder_doctor, whenText, doctor.name)
    }

    private fun post(appointment: Appointment, doctor: Doctor, prefs: Preferences, soon: Boolean, quiet: Boolean = false): Boolean {
        val channel = channel(prefs) ?: return false
        if (channel.importance == NotificationManager.IMPORTANCE_NONE || !manager.isGroupOpen(channel)) return false
        val at = now()
        val timestamp = appointment.timestamp()
        val open = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java)
            .setAction(OPEN_DOCTORS)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val text = noticeText(appointment, doctor, prefs, at)
        val title = context.getString(
            if (soon) R.string.appointment_reminder_soon_title else R.string.appointment_reminder_title)
        val public = NotificationCompat.Builder(context, channel.id)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(context.getString(R.string.appointment_reminder_title))
            .setContentText(context.getString(R.string.private_reminder))
            .setSilent(true)
            .build()
        val notification = NotificationCompat.Builder(context, channel.id)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setVisibility(visibility(prefs))
            .setPublicVersion(public)
            .setContentIntent(open)
            .setAutoCancel(true)
            .setOnlyAlertOnce(quiet)
            .setSilent(quiet)
            .setWhen(timestamp)
            .setShowWhen(false)
            // The card outlives its usefulness no longer than the visit itself.
            .setTimeoutAfter(maxOf(timestamp - at, 0L) + CARD_GRACE_MS)
            .build()
        return try {
            // The two notices never share an id: an update of the same card would not alert again.
            // Only the newest notice stays, whichever of the two it is.
            manager.cancel(appointment.id, if (soon) DAY_ID else SOON_ID)
            manager.notify(appointment.id, if (soon) SOON_ID else DAY_ID, notification)
            true
        } catch (_: SecurityException) {
            false
        }
    }
}
