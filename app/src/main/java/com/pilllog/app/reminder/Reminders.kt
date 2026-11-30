package com.pilllog.app.reminder

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.media.AudioAttributes
import android.media.RingtoneManager
import java.security.MessageDigest
import java.time.LocalDate
import java.time.ZoneId
import android.os.Build
import androidx.room.withTransaction
import com.pilllog.app.MainActivity
import com.pilllog.app.PillLogApplication
import com.pilllog.app.R
import com.pilllog.app.data.AlertMode
import com.pilllog.app.data.DayEntry
import com.pilllog.app.data.Delivery
import com.pilllog.app.data.Event
import com.pilllog.app.data.Medication
import com.pilllog.app.data.PillRepository
import com.pilllog.app.data.Preferences
import com.pilllog.app.data.entries
import com.pilllog.app.data.localDateTime
import com.pilllog.app.data.UNLIMITED_REPEATS
import com.pilllog.app.data.SNOOZE_INTERVALS
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private const val ALARM = "com.pilllog.app.ALARM"
private const val DISMISSED = "com.pilllog.app.REMINDER_DISMISSED"
private const val SNOOZE = "com.pilllog.app.SNOOZE"
private const val MINUTE_MS = 60_000L
private const val GRACE_MS = 65 * MINUTE_MS
private const val REMINDER_ID = 17
private const val TEST_ID = 18

data class ReminderAccess(
    val notifications: Boolean,
    val exact: Boolean,
    val backgroundRestricted: Boolean,
    val blockedChannels: Boolean,
)

class Reminders(
    private val context: Context,
    private val repo: PillRepository,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val alarm = context.getSystemService(AlarmManager::class.java)
    private val notifications = context.getSystemService(NotificationManager::class.java)
    private val dao = repo.dao
    private val mutex = Mutex()
    private val sound = ReminderSound(context, notifications)
    private val nextAlarm = MutableStateFlow<Long?>(null)
    val nextScheduled = nextAlarm.asStateFlow()

    fun access(): ReminderAccess {
        val manager = context.getSystemService(android.app.ActivityManager::class.java)
        return ReminderAccess(
            mayNotify(),
            Build.VERSION.SDK_INT < 31 || alarm.canScheduleExactAlarms(),
            Build.VERSION.SDK_INT >= 28 && manager.isBackgroundRestricted,
            notifications.notificationChannels.any { it.id.startsWith("reminders_") && it.importance == NotificationManager.IMPORTANCE_NONE },
        )
    }

    private fun mayNotify() = notifications.areNotificationsEnabled() &&
        (Build.VERSION.SDK_INT < 33 ||
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED)

    suspend fun refresh() = mutex.withLock { reconcile() }

    suspend fun resetAfterRestore() = mutex.withLock {
        sound.stopAll()
        cancelReminders()
        reconcile()
    }

    suspend fun snooze(id: String, minutes: Int? = null, dismissed: Boolean = false): Boolean = mutex.withLock {
        if (minutes != null && minutes !in SNOOZE_INTERVALS) return@withLock false
        val now = now()
        val saved = repo.database.withTransaction {
            val prefs = dao.preferences() ?: Preferences()
            val row = pendingRow(id)
            val delivery = dao.delivery(id)
            if (!prefs.reminders || row == null || delivery == null ||
                (dismissed && (!prefs.snoozeOnDismiss || delivery.snoozed))) return@withTransaction false
            dao.saveDelivery(delivery.copy(nextAt = now + (minutes ?: prefs.snoozeMinutes) * MINUTE_MS, snoozed = true))
            true
        }
        if (saved) {
            sound.stop(id)
            notifications.cancel(id, REMINDER_ID)
            reconcile()
        }
        saved
    }

    private suspend fun pendingRow(id: String): DayEntry? {
        val delivery = dao.delivery(id) ?: return null
        return dayEntries(delivery.day).firstOrNull {
            it.event.id == id && it.eligible() && it.event.timestamp() <= now()
        }
    }

    suspend fun pendingIntake(id: String): Event? = repo.database.withTransaction {
        if (dao.preferences()?.reminders == false) return@withTransaction null
        pendingRow(id)?.event
    }

    fun test(prefs: Preferences): Boolean {
        val mode = mode(prefs, null)
        val channel = ensureChannel(mode, prefs)
        if (!mayNotify() || !isChannelEnabled(channel)) return false
        return try {
            notifications.notify(TEST_ID, builder(prefs, mode)
                .setContentTitle(context.getString(R.string.test_notification))
                .setContentText(context.getString(R.string.test_notification_body))
                .setDeleteIntent(dismissIntent(null))
                .build())
            runCatching { sound.play(null, TEST_ID, channel, prefs.soundPlays) }
            true
        } catch (_: SecurityException) {
            false
        }
    }

    private fun cancelReminders() {
        notifications.activeNotifications.filter { it.id == REMINDER_ID || it.id == TEST_ID }
            .forEach { notifications.cancel(it.tag, it.id) }
    }

    private suspend fun reconcile() {
        val pending = PendingIntent.getBroadcast(
            context, 0, Intent(context, ReminderReceiver::class.java).setAction(ALARM),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val fallback = PendingIntent.getBroadcast(
            context, 1, Intent(context, ReminderReceiver::class.java).setAction(ALARM),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val prefs = dao.preferences() ?: Preferences()
        if (!prefs.reminders || !mayNotify()) {
            alarm.cancel(pending)
            alarm.cancel(fallback)
            nextAlarm.value = null
            sound.stopAll()
            cancelReminders()
            return
        }
        val now = now()
        val today = localDateTime(now).toLocalDate().toEpochDay()
        val (retryAt, reminderRetryAt) = repo.database.withTransaction {
            dao.pruneDeliveries(today - 1)
            val yesterday = dayEntries(today - 1)
            val entries = (yesterday + dayEntries(today)).associateBy { it.event.id }
            val futureRetries = mutableListOf<Long>()
            val reminderRetries = mutableListOf<Long>()
            val deliveries = dao.deliveries().associateBy { it.eventId }
            notifications.activeNotifications.forEach { active ->
                active.tag?.let { id ->
                    val row = entries[id]
                    val ongoing = active.notification.flags and Notification.FLAG_ONGOING_EVENT != 0
                    if (row == null || !row.eligible() ||
                        (row.event.day < today && (row.medication?.repeats ?: prefs.repeats) == UNLIMITED_REPEATS)) {
                        sound.stop(id)
                        notifications.cancel(id, REMINDER_ID)
                    } else if (active.notification.visibility != visibility(prefs) || ongoing != prefs.ongoingReminders ||
                        active.notification.channelId != channelId(mode(prefs, row.medication), prefs)) {
                        if (!post(row, prefs, quiet = true)) notifications.cancel(id, REMINDER_ID)
                    }
                }
            }
            entries.values.forEach { row ->
                val event = row.event
                val delivery = deliveries[event.id]
                if (!row.eligible()) {
                    if (delivery != null) dao.deleteDelivery(event.id)
                    return@forEach
                }
                val med = requireNotNull(row.medication)
                val repeats = med.repeats ?: prefs.repeats
                val unlimited = repeats == UNLIMITED_REPEATS
                if (unlimited && event.day < today && delivery?.snoozed != true) {
                    if (delivery?.nextAt != null) dao.saveDelivery(delivery.copy(nextAt = null))
                    return@forEach
                }
                if (delivery != null && !delivery.snoozed && !unlimited && delivery.sent > repeats) {
                    if (delivery.nextAt != null) dao.saveDelivery(delivery.copy(nextAt = null))
                    return@forEach
                }
                val at = delivery?.nextAt ?: if (delivery == null) event.timestamp() else return@forEach
                val midnight = if (unlimited && event.day == today)
                    LocalDate.ofEpochDay(today + 1).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli() else null
                if (at > now) {
                    if (delivery != null) {
                        futureRetries.add(if (delivery.snoozed || midnight == null) at else minOf(at, midnight))
                        if (delivery.snoozed || midnight == null || at < midnight) reminderRetries.add(at)
                    }
                    return@forEach
                }
                if (now - at > GRACE_MS) {
                    if (delivery != null) dao.saveDelivery(delivery.copy(nextAt = null))
                    return@forEach
                }
                val sent = (delivery?.sent ?: 0) + if (delivery?.snoozed == true) 0 else 1
                val next = when {
                    unlimited -> midnight?.let { minOf(it, now + (med.repeatMinutes ?: prefs.repeatMinutes) * MINUTE_MS) }
                    sent <= repeats -> now + (med.repeatMinutes ?: prefs.repeatMinutes) * MINUTE_MS
                    else -> null
                }
                if (post(row, prefs)) {
                    dao.saveDelivery(Delivery(event.id, event.day, sent, next))
                    if (next != null) {
                        futureRetries.add(next)
                        if (midnight == null || next < midnight) reminderRetries.add(next)
                    }
                }
            }
            futureRetries.minOrNull() to reminderRetries.minOrNull()
        }
        val initialAt = repo.nextEvents(now, remindersOnly = true).minOfOrNull { it.at }
        val next = listOfNotNull(initialAt, retryAt).minOrNull()
        if (next == null) {
            nextAlarm.value = null
            alarm.cancel(pending)
            alarm.cancel(fallback)
            return
        }
        val exact = access().exact
        // Android can remove the exact alarm when access is revoked without notifying the app.
        // An independently identified inexact alarm can wake reconciliation as a fallback.
        alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next + if (exact) 2 * MINUTE_MS else 0L, fallback)
        try {
            if (exact) alarm.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, pending)
            else alarm.cancel(pending)
        } catch (_: SecurityException) {
            alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, fallback)
        }
        nextAlarm.value = listOfNotNull(initialAt, reminderRetryAt).minOrNull()
    }

    private fun DayEntry.eligible() = mark == null && medication?.archived == false && !medication.paused && !medication.schedulePaused

    private suspend fun dayEntries(day: Long) =
        entries(day, dao.schedules(day, day), dao.marks(day, day), dao.medications().associateBy { it.id })

    private fun post(row: DayEntry, prefs: Preferences, quiet: Boolean = false): Boolean {
        val event = row.event
        val mode = mode(prefs, row.medication)
        val channel = ensureChannel(mode, prefs)
        if (!isChannelEnabled(channel)) return false
        val snooze = Notification.Action.Builder(
            null, context.getString(R.string.snooze_choose), SnoozeReminderActivity.pendingIntent(context, event.id),
        ).apply {
            if (Build.VERSION.SDK_INT >= 31) setAuthenticationRequired(true)
        }.build()
        val intake = Notification.Action.Builder(
            null, context.getString(R.string.reminder_intake_action), ReminderIntakeActivity.pendingIntent(context, event.id),
        ).apply {
            if (Build.VERSION.SDK_INT >= 31) setAuthenticationRequired(true)
        }.build()
        return try {
            notifications.notify(event.id, REMINDER_ID, builder(prefs, mode)
                .setContentTitle(if (prefs.privateNotifications) context.getString(R.string.app_name) else event.name)
                .setContentText(context.getString(R.string.private_reminder))
                .setOngoing(prefs.ongoingReminders)
                .setAutoCancel(!prefs.ongoingReminders)
                .setOnlyAlertOnce(quiet)
                .setDeleteIntent(dismissIntent(event.id))
                .setWhen(event.timestamp())
                .setShowWhen(true)
                .setTimeoutAfter(24 * 60 * MINUTE_MS)
                .addAction(intake)
                .addAction(snooze)
                .build())
            if (!quiet) runCatching { sound.play(event.id, REMINDER_ID, channel, prefs.soundPlays) }
            true
        } catch (_: SecurityException) {
            false
        }
    }

    private fun dismissIntent(tag: String?): PendingIntent = PendingIntent.getBroadcast(
        context, 0, Intent(context, ReminderReceiver::class.java).setAction(DISMISSED)
            .setData(Uri.Builder().scheme("pilllog").authority("dismiss").apply {
                if (tag != null) appendPath(tag)
            }.build()),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    suspend fun dismissed(tag: String?) {
        sound.stop(tag)
        if (tag != null) snooze(tag, dismissed = true)
    }

    private fun visibility(prefs: Preferences) =
        if (prefs.privateNotifications) Notification.VISIBILITY_PRIVATE else Notification.VISIBILITY_PUBLIC

    private fun builder(prefs: Preferences, mode: AlertMode): Notification.Builder {
        val open = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val redacted = Notification.Builder(context, channelId(mode, prefs))
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(context.getString(R.string.app_name))
            .setContentText(context.getString(R.string.private_reminder))
            .build()
        return Notification.Builder(context, channelId(mode, prefs))
            .setSmallIcon(R.drawable.ic_notification)
            .setContentIntent(open)
            .setAutoCancel(true)
            .setCategory(Notification.CATEGORY_REMINDER)
            .setVisibility(visibility(prefs))
            .setPublicVersion(redacted)
    }

    private fun mode(prefs: Preferences, medication: Medication?) = when (val selected = medication?.alertMode) {
        null, AlertMode.DEFAULT -> when {
            prefs.sound && prefs.vibration -> AlertMode.SOUND_VIBRATION
            prefs.sound -> AlertMode.SOUND
            prefs.vibration -> AlertMode.VIBRATION
            else -> AlertMode.SILENT
        }
        else -> selected
    }

    fun isChannelEnabled(channel: NotificationChannel): Boolean =
        channel.importance > NotificationManager.IMPORTANCE_NONE &&
            notifications.isGroupOpen(channel)

    fun globalChannel(prefs: Preferences): NotificationChannel = ensureChannel(mode(prefs, null), prefs)

    fun soundTitle(channel: NotificationChannel): String {
        if (channel.importance < NotificationManager.IMPORTANCE_DEFAULT)
            return context.getString(R.string.alert_silent)
        val sound = channel.sound ?: return context.getString(R.string.alert_silent)
        val actual = if (RingtoneManager.isDefault(sound))
            RingtoneManager.getActualDefaultRingtoneUri(context, RingtoneManager.TYPE_NOTIFICATION) else sound
        return if (actual == null) context.getString(R.string.alert_silent)
        else runCatching { RingtoneManager.getRingtone(context, actual)?.getTitle(context) }.getOrNull()
            ?: context.getString(R.string.sound_unavailable)
    }

    private fun usesSound(mode: AlertMode) = mode == AlertMode.SOUND || mode == AlertMode.SOUND_VIBRATION

    private fun channelId(mode: AlertMode, prefs: Preferences): String {
        val prefix = "reminders_${if (prefs.popupReminders) "popup_" else ""}${mode.name.lowercase()}"
        val sound = prefs.reminderSoundUri?.takeIf { usesSound(mode) } ?: return prefix
        val digest = MessageDigest.getInstance("SHA-256").digest(sound.encodeToByteArray())
        return prefix + "_" + digest.take(12).joinToString("") { "%02x".format(it) }
    }

    private fun ensureChannel(mode: AlertMode, prefs: Preferences): NotificationChannel {
        val id = channelId(mode, prefs)
        val existing = notifications.getNotificationChannel(id)
        val label = when (mode) {
            AlertMode.SOUND_VIBRATION -> R.string.alert_both
            AlertMode.SOUND -> R.string.alert_sound
            AlertMode.VIBRATION -> R.string.alert_vibration
            else -> R.string.alert_silent
        }
        val name = context.getString(label).let { if (prefs.popupReminders) context.getString(R.string.popup_channel_name, it) else it }
        val sound = prefs.reminderSoundUri?.takeIf { usesSound(mode) }?.let(Uri::parse)
        val title = if (sound == null) name else {
            val tone = runCatching { RingtoneManager.getRingtone(context, sound)?.getTitle(context) }.getOrNull()
            if (tone.isNullOrBlank()) name else "$name · $tone"
        }
        if (existing != null) {
            if (existing.name.toString() != title) {
                existing.name = title
                notifications.createNotificationChannel(existing)
            }
            return existing
        }
        val channel = NotificationChannel(id, title, when {
            prefs.popupReminders -> NotificationManager.IMPORTANCE_HIGH
            mode == AlertMode.SILENT -> NotificationManager.IMPORTANCE_LOW
            else -> NotificationManager.IMPORTANCE_DEFAULT
        })
        if (!usesSound(mode)) channel.setSound(null, null)
        else if (sound != null) channel.setSound(sound,
            AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION).build())
        channel.enableVibration(mode == AlertMode.SOUND_VIBRATION || mode == AlertMode.VIBRATION)
        notifications.createNotificationChannel(channel)
        return notifications.getNotificationChannel(id) ?: channel
    }

}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as PillLogApplication
        val result = goAsync()
        app.background.launch {
            try {
                when (intent.action) {
                    SNOOZE -> intent.data?.lastPathSegment?.let { app.reminders.snooze(it) }
                    DISMISSED -> app.reminders.dismissed(intent.data?.lastPathSegment)
                    else -> app.reminders.refresh()
                }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                // The next app resume or system scheduling broadcast retries without logging private data.
            } finally {
                result.finish()
            }
        }
    }
}
