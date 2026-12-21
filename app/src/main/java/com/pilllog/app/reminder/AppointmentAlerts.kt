package com.pilllog.app.reminder

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.net.Uri
import android.text.format.DateFormat
import androidx.core.app.NotificationCompat
import androidx.room.withTransaction
import com.pilllog.app.MainActivity
import com.pilllog.app.R
import com.pilllog.app.data.AlertMode
import com.pilllog.app.data.Appointment
import com.pilllog.app.data.Doctor
import com.pilllog.app.data.PillRepository
import com.pilllog.app.data.Preferences
import com.pilllog.app.data.SILENT_SOUND
import com.pilllog.app.data.localDateTime
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.security.MessageDigest
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.Date

internal const val OPEN_DOCTORS = "com.pilllog.app.OPEN_DOCTORS"
private const val NOTICE_SLACK_MS = 5_000L
private const val CARD_GRACE_MS = 60 * 60 * 1000L

/** The three moments a visit can be announced at; ids keep the notices apart in the shade. */
private enum class Notice(val id: Int) { DAY(34), LEAD(35), VISIT(36) }

/** Day-before, lead-time and at-the-visit notices for planned doctor visits. */
class AppointmentAlerts(
    private val context: Context,
    private val repo: PillRepository,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val manager = context.getSystemService(NotificationManager::class.java)
    private val mutex = Mutex()

    private fun noticeAt(appointment: Appointment, notice: Notice): Long? = when (notice) {
        Notice.DAY -> appointment.dayNoticeMinute?.let { minute ->
            LocalDate.ofEpochDay(appointment.day).minusDays(1).atTime(LocalTime.ofSecondOfDay(minute * 60L))
                .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        }
        Notice.LEAD -> appointment.leadMinutes.takeIf { it > 0 }
            ?.let { appointment.timestamp() - it * 60_000L }
        Notice.VISIT -> appointment.timestamp().takeIf { appointment.visitNotice }
    }

    private fun notified(appointment: Appointment, notice: Notice): Long? = when (notice) {
        Notice.DAY -> appointment.dayNotifiedAt
        Notice.LEAD -> appointment.soonNotifiedAt
        Notice.VISIT -> appointment.visitNotifiedAt
    }

    private fun marked(appointment: Appointment, notice: Notice, at: Long): Appointment = when (notice) {
        Notice.DAY -> appointment.copy(dayNotifiedAt = appointment.dayNotifiedAt ?: at)
        Notice.LEAD -> appointment.copy(soonNotifiedAt = appointment.soonNotifiedAt ?: at)
        Notice.VISIT -> appointment.copy(visitNotifiedAt = appointment.visitNotifiedAt ?: at)
    }

    private fun cards() = manager.activeNotifications.filter { active ->
        Notice.entries.any { it.id == active.id }
    }

    private fun latestNotifiedAt(appointment: Appointment): Long? =
        Notice.entries.mapNotNull { notice ->
            if (notified(appointment, notice) == null) null else noticeAt(appointment, notice)
        }.maxOrNull()

    suspend fun refresh() = mutex.withLock {
        val prefs = repo.dao.preferences() ?: Preferences()
        val at = now()
        val doctors = repo.dao.doctors().associateBy { it.id }
        val appointments = repo.dao.appointments()
        val live = appointments.associateBy { it.id }
        // A card must always describe the saved visit as it is now: same time, same text,
        // same doctor, still planned and still wanted by today's notice settings.
        cards().forEach { active ->
            val notice = Notice.entries.firstOrNull { it.id == active.id } ?: return@forEach
            val appointment = active.tag?.let(live::get)
            val dueAt = appointment?.let { noticeAt(it, notice) }
            if (appointment == null || appointment.attended != null ||
                appointment.timestamp() + CARD_GRACE_MS < at || dueAt == null || dueAt > at
            ) {
                // Clock or timezone moved backward after this card was posted: re-arm it so
                // normal scheduling delivers it again at the recalculated time.
                if (appointment != null && appointment.attended == null &&
                    appointment.timestamp() + CARD_GRACE_MS >= at && dueAt != null && dueAt > at
                ) rearmFutureNotice(appointment.id, notice, at)
                manager.cancel(active.tag, active.id)
                return@forEach
            }
            val doctor = appointment.doctorId?.let(doctors::get)
            val expected = noticeText(appointment, doctor, prefs, at)
            val current = active.notification.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()
            val changed = active.notification.`when` != appointment.timestamp() || expected != current ||
                active.notification.visibility != visibility(prefs)
            if (changed && !post(appointment, doctor, prefs, notice, quiet = true)) {
                manager.cancel(active.tag, active.id)
            }
        }
        if (!prefs.appointmentAlerts || !manager.areNotificationsEnabled()) {
            cards().forEach { manager.cancel(it.tag, it.id) }
            return@withLock
        }
        for (appointment in appointments) {
            if (appointment.attended != null) continue
            if (appointment.timestamp() + CARD_GRACE_MS < at) continue
            val doctor = appointment.doctorId?.let(doctors::get)
            // The notice closest to now wins; the marks of everything earlier are set with it.
            val latestNotified = latestNotifiedAt(appointment)
            val due = Notice.entries.mapNotNull { notice ->
                val time = noticeAt(appointment, notice) ?: return@mapNotNull null
                if (notified(appointment, notice) != null || at < time) return@mapNotNull null
                // A changed earlier notice must not replace a notice already shown later.
                if (latestNotified != null && time <= latestNotified) return@mapNotNull null
                notice to time
            }.maxByOrNull { it.second } ?: continue
            if (post(appointment, doctor, prefs, due.first)) mark(appointment, at, due.first)
        }
    }

    suspend fun nextCheckAt(): Long? {
        val prefs = repo.dao.preferences() ?: Preferences()
        if (!prefs.appointmentAlerts || !manager.areNotificationsEnabled()) return null
        val at = now()
        return repo.dao.appointments().asSequence().mapNotNull { appointment ->
            if (appointment.attended != null) return@mapNotNull null
            // A notice due within the slack is still scheduled shortly ahead, so the alarm that
            // just fired posts it instead of losing it to the gap between refresh and this call.
            val latestNotified = latestNotifiedAt(appointment)
            Notice.entries.mapNotNull { notice ->
                noticeAt(appointment, notice)?.takeIf {
                    notified(appointment, notice) == null && it > at - NOTICE_SLACK_MS &&
                        (latestNotified == null || it > latestNotified)
                }
            }.minOrNull()?.let { maxOf(it, at + 2_000L) }
        }.minOrNull()
    }

    private suspend fun rearmFutureNotice(appointmentId: String, notice: Notice, at: Long) {
        repo.database.withTransaction {
            val current = repo.dao.appointment(appointmentId) ?: return@withTransaction
            if (noticeAt(current, notice)?.let { it > at } != true) return@withTransaction
            val updated = when (notice) {
                Notice.DAY -> current.copy(dayNotifiedAt = null)
                Notice.LEAD -> current.copy(soonNotifiedAt = null)
                Notice.VISIT -> current.copy(visitNotifiedAt = null)
            }
            if (updated != current) repo.dao.saveAppointment(updated)
        }
    }

    private suspend fun mark(appointment: Appointment, at: Long, notice: Notice) {
        repo.database.withTransaction {
            val current = repo.dao.appointment(appointment.id) ?: return@withTransaction
            // An edit between posting and marking leaves the notice for the next reconciliation.
            if (current.day != appointment.day || current.minute != appointment.minute ||
                current.dayNoticeMinute != appointment.dayNoticeMinute ||
                current.leadMinutes != appointment.leadMinutes || current.visitNotice != appointment.visitNotice
            ) return@withTransaction
            val posted = noticeAt(current, notice) ?: return@withTransaction
            val updated = Notice.entries.fold(current) { acc, other ->
                val time = noticeAt(current, other) ?: return@fold acc
                if (time <= posted) marked(acc, other, at) else acc
            }
            repo.dao.saveAppointment(updated)
        }
    }

    private fun visibility(prefs: Preferences) =
        if (prefs.privateNotifications) NotificationCompat.VISIBILITY_PRIVATE else NotificationCompat.VISIBILITY_PUBLIC

    private fun noticeText(appointment: Appointment, doctor: Doctor?, prefs: Preferences, at: Long): String {
        val timestamp = appointment.timestamp()
        val time = DateFormat.getTimeFormat(context).format(Date(timestamp))
        val date = LocalDate.ofEpochDay(appointment.day)
        // "Today" stays true until midnight; other days use the date, never "tomorrow",
        // because a card posted before midnight would silently become wrong.
        val whenText = if (date == localDateTime(at).toLocalDate()) {
            context.getString(R.string.appointment_reminder_today, time)
        } else context.getString(R.string.appointment_reminder_at,
            DateFormat.getMediumDateFormat(context).format(Date(timestamp)), time)
        val who = doctor?.name ?: appointment.title
        return if (prefs.privateNotifications || who.isBlank()) whenText
        else context.getString(R.string.appointment_reminder_doctor, whenText, who)
    }

    private fun ensureChannel(prefs: Preferences): NotificationChannel? {
        val mode = when {
            prefs.sound && prefs.vibration -> AlertMode.SOUND_VIBRATION
            prefs.sound -> AlertMode.SOUND
            prefs.vibration -> AlertMode.VIBRATION
            else -> AlertMode.SILENT
        }
        // "Default" in the UI means the system notification tone; "Silent" is stored separately.
        val audible = mode == AlertMode.SOUND || mode == AlertMode.SOUND_VIBRATION
        val explicit = prefs.appointmentSoundUri
        val silent = explicit == SILENT_SOUND
        val soundKey = when {
            !audible -> null
            silent -> SILENT_SOUND
            explicit != null -> explicit
            else -> RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)?.toString()
        }
        val sound = when {
            !audible || silent -> null
            explicit != null -> explicit
            else -> soundKey
        }
        val digest = soundKey?.let {
            MessageDigest.getInstance("SHA-256").digest(it.encodeToByteArray()).take(6)
                .joinToString("") { byte -> "%02x".format(byte) }
        }
        val id = "appointments_${mode.name.lowercase()}" + (digest?.let { "_$it" } ?: "")
        manager.getNotificationChannel(id)?.let { return it }
        val channel = NotificationChannel(id, context.getString(R.string.appointment_channel), if (mode == AlertMode.SILENT)
            NotificationManager.IMPORTANCE_LOW else NotificationManager.IMPORTANCE_DEFAULT)
        val actual = sound?.let(Uri::parse)
        if (actual == null) channel.setSound(null, null)
        else channel.setSound(actual, AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_NOTIFICATION).build())
        channel.enableVibration(mode == AlertMode.SOUND_VIBRATION || mode == AlertMode.VIBRATION)
        manager.createNotificationChannel(channel)
        return manager.getNotificationChannel(id)
    }

    fun isChannelAvailable(prefs: Preferences): Boolean {
        val channel = ensureChannel(prefs) ?: return false
        return channel.importance != NotificationManager.IMPORTANCE_NONE && manager.isGroupOpen(channel)
    }

    private fun post(appointment: Appointment, doctor: Doctor?, prefs: Preferences, notice: Notice, quiet: Boolean = false): Boolean {
        val channel = ensureChannel(prefs) ?: return false
        if (channel.importance == NotificationManager.IMPORTANCE_NONE || !manager.isGroupOpen(channel)) return false
        val at = now()
        val timestamp = appointment.timestamp()
        val open = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java)
            .setAction(OPEN_DOCTORS)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val text = noticeText(appointment, doctor, prefs, at)
        val title = context.getString(when (notice) {
            Notice.LEAD -> R.string.appointment_reminder_soon_title
            Notice.VISIT -> R.string.appointment_reminder_time_title
            Notice.DAY -> R.string.appointment_reminder_title
        })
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
            // Each notice has its own id so the next one really alerts; only the newest stays.
            Notice.entries.filter { it != notice }.forEach { manager.cancel(appointment.id, it.id) }
            manager.notify(appointment.id, notice.id, notification)
            true
        } catch (_: SecurityException) {
            false
        }
    }
}
