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
import android.text.format.DateFormat
import android.media.AudioAttributes
import android.media.RingtoneManager
import java.security.MessageDigest
import java.time.LocalDate
import java.time.ZoneId
import android.os.Build
import android.os.Bundle
import androidx.core.app.NotificationCompat
import androidx.room.withTransaction
import com.pilllog.app.MainActivity
import com.pilllog.app.PillLogApplication
import com.pilllog.app.R
import com.pilllog.app.data.AlertMode
import com.pilllog.app.data.Delivery
import com.pilllog.app.data.Event
import com.pilllog.app.data.MarkKind
import com.pilllog.app.data.Medication
import com.pilllog.app.data.PillRepository
import com.pilllog.app.data.Preferences
import com.pilllog.app.data.eligibleForReminder
import com.pilllog.app.data.localDateTime
import com.pilllog.app.data.UNLIMITED_REPEATS
import com.pilllog.app.data.SNOOZE_INTERVALS
import com.pilllog.app.widget.IntakeWidget
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

private const val ALARM = "com.pilllog.app.ALARM"
private const val DISMISSED = "com.pilllog.app.REMINDER_DISMISSED"
private const val SNOOZE = "com.pilllog.app.SNOOZE"
private const val MINUTE_MS = 60_000L
private const val GRACE_MS = 65 * MINUTE_MS
private const val REMINDER_ID = 17
private const val TEST_ID = 18
private const val ALARM_PLAYBACK_HANDOFF_MS = 12_000L
private const val MEMBER_IDS = "com.pilllog.app.REMINDER_MEMBER_IDS"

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
    private val courseAlerts = CourseEndAlerts(context, repo, now)
    private val cabinetAlerts = CabinetExpiryAlerts(context, repo, now)
    private val appointmentAlerts = AppointmentAlerts(context, repo, now)
    private val nextAlarm = MutableStateFlow<Long?>(null)
    val nextScheduled = nextAlarm.asStateFlow()

    fun access(): ReminderAccess {
        val manager = context.getSystemService(android.app.ActivityManager::class.java)
        return ReminderAccess(
            mayNotify(),
            Build.VERSION.SDK_INT < 31 || alarm.canScheduleExactAlarms(),
            Build.VERSION.SDK_INT >= 28 && manager.isBackgroundRestricted,
            notifications.notificationChannels.any { channel ->
                channel.importance == NotificationManager.IMPORTANCE_NONE && (
                    channel.id.startsWith("reminders_") || channel.id.startsWith("appointments_") ||
                        channel.id in setOf("course_end", "cabinet_expiry", "stock_low")
                    )
            },
        )
    }

    private fun mayNotify() = notifications.areNotificationsEnabled() &&
        (Build.VERSION.SDK_INT < 33 ||
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED)

    suspend fun refresh(restored: List<String> = emptyList(), fromAlarm: Boolean = false) {
        courseAlerts.refresh()
        cabinetAlerts.refresh()
        val playback = mutex.withLock {
            val previous = sound.currentSession()
            val republish = restored.mapNotNull(ReminderGroup::fromTag).toMutableSet()
            val migration = context.getSharedPreferences("reminder_delivery", Context.MODE_PRIVATE)
            val regroup = !migration.getBoolean("grouped_notifications", false)
            if (regroup) {
                // Package replacement can remove the old notification cards while their repeat timers survive.
                val at = now()
                dao.deliveries().asSequence().filter { it.sent > 0 && !it.snoozed }
                    .mapNotNull { ReminderGroup.fromTag(it.eventId) }
                    .filter { at - it.timestamp() in 0..GRACE_MS }
                    .forEach { republish.add(it) }
            }
            reconcile(republish, systemReplay = fromAlarm && Build.VERSION.SDK_INT >= 37)
            if (regroup) migration.edit().putBoolean("grouped_notifications", true).apply()
            sound.currentSession()?.takeIf { fromAlarm && it !== previous }
        }
        // Keep the background broadcast active through brief playback so the OS does not
        // immediately treat the receiver as cached. Never hold the scheduling mutex here.
        if (playback != null) withTimeoutOrNull(ALARM_PLAYBACK_HANDOFF_MS) { playback.join() }
    }

    suspend fun resetAfterRestore() = mutex.withLock {
        sound.stopAll()
        cancelReminders()
        reconcile()
    }

    suspend fun snooze(id: String, minutes: Int? = null, dismissed: Boolean = false): Boolean = mutex.withLock {
        val group = ReminderGroup.fromTag(id) ?: return@withLock false
        if (minutes != null && minutes !in SNOOZE_INTERVALS) return@withLock false
        val saved = repo.database.withTransaction {
            val prefs = dao.preferences() ?: Preferences()
            if (!prefs.reminders || (dismissed && !prefs.snoozeOnDismiss)) return@withTransaction false
            val deliveries = pendingMembers(group, prefs).mapNotNull { dao.delivery(it.id) }
                .filterNot { dismissed && it.snoozed }
            if (deliveries.isEmpty()) return@withTransaction false
            val nextAt = now() + (minutes ?: prefs.snoozeMinutes) * MINUTE_MS
            deliveries.forEach { dao.saveDelivery(it.copy(nextAt = nextAt, snoozed = true)) }
            true
        }
        if (saved) {
            sound.stop(group.tag)
            notifications.cancel(group.tag, REMINDER_ID)
            reconcile()
        }
        saved
    }

    private suspend fun pendingMembers(group: ReminderGroup, prefs: Preferences): List<Event> {
        val at = now()
        val today = localDateTime(at).toLocalDate().toEpochDay()
        if (!prefs.reminders || group.day !in (today - 1)..today || group.timestamp() > at) {
            return emptyList()
        }
        return repo.dayEntries(group.day).filter {
            it.event.minute == group.minute && it.eligibleForReminder() &&
                isChannelEnabled(ensureChannel(mode(prefs, it.medication), prefs))
        }.map { it.event }.filter { (dao.delivery(it.id)?.sent ?: 0) > 0 }
    }

    suspend fun pendingIntakes(group: ReminderGroup): List<Event> = repo.database.withTransaction {
        pendingMembers(group, dao.preferences() ?: Preferences()).filter { dao.delivery(it.id)?.snoozed != true }
    }

    suspend fun canSnooze(group: ReminderGroup): Boolean = repo.database.withTransaction {
        pendingMembers(group, dao.preferences() ?: Preferences()).isNotEmpty()
    }

    suspend fun confirm(group: ReminderGroup, selected: Set<String>): List<String> = mutex.withLock {
        val saved = repo.database.withTransaction {
            val events = pendingMembers(group, dao.preferences() ?: Preferences())
                .filter { it.id in selected && dao.delivery(it.id)?.snoozed != true }
            repo.markEvents(events, MarkKind.TAKEN, preserveDelivery = true)
        }
        if (saved.isNotEmpty()) {
            sound.stop(group.tag)
            // Marks are committed already. A failed system update can be retried on resume.
            try {
                reconcile(setOf(group))
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                // No private data is logged.
            }
        }
        saved
    }

    fun test(prefs: Preferences): Boolean {
        val mode = mode(prefs, null)
        val channel = ensureChannel(mode, prefs)
        if (!mayNotify() || !isChannelEnabled(channel)) return false
        return try {
            sound.beforeAlert(channel)
            notifications.notify(TEST_ID, builder(prefs, channel.id)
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

    private suspend fun reconcile(republish: Set<ReminderGroup> = emptySet(), systemReplay: Boolean = false) {
        // Every path that reschedules alarms also settles due visit notices first.
        appointmentAlerts.refresh()
        val pending = PendingIntent.getBroadcast(
            context, 0, Intent(context, ReminderReceiver::class.java).setAction(ALARM),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val fallback = PendingIntent.getBroadcast(
            context, 1, Intent(context, ReminderReceiver::class.java).setAction(ALARM),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val prefs = dao.preferences() ?: Preferences()
        if (!mayNotify()) {
            alarm.cancel(pending)
            alarm.cancel(fallback)
            nextAlarm.value = null
            sound.stopAll()
            cancelReminders()
            return
        }
        val courseAt = courseAlerts.nextCheckAt()
        val cabinetAt = cabinetAlerts.nextCheckAt()
        val appointmentAt = appointmentAlerts.nextCheckAt()
        if (!prefs.reminders) {
            alarm.cancel(pending)
            alarm.cancel(fallback)
            sound.stopAll()
            cancelReminders()
            val next = listOfNotNull(courseAt, cabinetAt, appointmentAt).minOrNull()
            nextAlarm.value = next
            if (next != null) scheduleAlarm(next, pending, fallback)
            return
        }
        val now = now()
        val today = localDateTime(now).toLocalDate().toEpochDay()
        val (retryAt, reminderRetryAt) = repo.database.withTransaction {
            dao.pruneDeliveries(today - 1)
            val entries = (repo.dayEntries(today - 1) + repo.dayEntries(today)).groupBy { it.event.reminderGroup }
            val deliveries = dao.deliveries().associateBy { it.eventId }
            val futureRetries = mutableListOf<Long>()
            val reminderRetries = mutableListOf<Long>()
            val channels = mutableMapOf<AlertMode, NotificationChannel>()
            val active = notifications.activeNotifications.filter { it.id == REMINDER_ID && it.tag != null }
                .groupBy { ReminderGroup.fromTag(it.tag) }
            for (group in entries.keys + active.keys.filterNotNull()) {
                val previous = active[group].orEmpty()
                val members = entries[group].orEmpty().mapNotNull { row ->
                    val delivery = deliveries[row.event.id]
                    if (!row.eligibleForReminder()) {
                        // A confirmed member keeps its delivery until undo or pruning.
                        if (delivery != null && row.mark == null) dao.deleteDelivery(row.event.id)
                        return@mapNotNull null
                    }
                    if (row.event.timestamp() > now) return@mapNotNull null
                    val mode = mode(prefs, row.medication)
                    val channel = channels.getOrPut(mode) { ensureChannel(mode, prefs) }
                    if (!isChannelEnabled(channel)) return@mapNotNull null
                    val repeats = row.medication?.repeats ?: prefs.repeats
                    val unlimited = repeats == UNLIMITED_REPEATS
                    if (unlimited && group.day < today && delivery?.snoozed != true) {
                        if (delivery?.nextAt != null) dao.saveDelivery(delivery.copy(nextAt = null))
                        return@mapNotNull null
                    }
                    val deadline = delivery?.nextAt ?: row.event.timestamp().takeIf { delivery == null }
                    val eligibleAt = deadline?.takeUnless {
                        delivery != null && !delivery.snoozed && !unlimited && delivery.sent > repeats
                    }
                    val midnight = if (unlimited && group.day == today) {
                        LocalDate.ofEpochDay(today + 1).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
                    } else null
                    val snoozed = delivery?.snoozed == true
                    fun track(at: Long) {
                        futureRetries.add(if (snoozed || midnight == null) at else minOf(at, midnight))
                        if (snoozed || midnight == null || at < midnight) reminderRetries.add(at)
                    }
                    if (eligibleAt != null && eligibleAt > now) track(eligibleAt)
                    if (delivery?.nextAt != null && (eligibleAt == null || now - eligibleAt > GRACE_MS)) {
                        dao.saveDelivery(delivery.copy(nextAt = null))
                    }
                    val due = eligibleAt != null && eligibleAt <= now && now - eligibleAt <= GRACE_MS
                    val next = if (due) {
                        val sent = (delivery?.sent ?: 0) + if (snoozed) 0 else 1
                        val repeatAt = now + (row.medication?.repeatMinutes ?: prefs.repeatMinutes) * MINUTE_MS
                        val nextAt = when {
                            unlimited -> midnight?.let { minOf(it, repeatAt) }
                            sent <= repeats -> repeatAt
                            else -> null
                        }
                        Delivery(row.event.id, group.day, sent, nextAt)
                    } else null
                    val visible = due || (!snoozed && (delivery?.sent ?: 0) > 0)
                    if (visible) GroupMember(row.event, channel, next, midnight) else null
                }
                val due = members.filter { it.next != null }
                val current = previous.firstOrNull { it.tag == group.tag }?.notification
                val legacy = previous.filter { it.tag != group.tag }
                if (members.isEmpty()) {
                    sound.stop(group.tag)
                    previous.forEach { notifications.cancel(it.tag, REMINDER_ID) }
                    continue
                }
                if (due.isEmpty() && previous.isEmpty() && group !in republish) continue
                val quiet = due.isEmpty()
                val channel = if (quiet) {
                    members.firstOrNull { it.channel.id == current?.channelId }?.channel
                        ?: groupChannel(members, prefs)
                } else groupChannel(due, prefs)
                if (quiet && legacy.isEmpty() && matches(current, group, members, prefs, channel)) continue
                val memberIds = members.map { it.event.id }.toSet()
                if (current?.extras?.getStringArrayList(MEMBER_IDS)?.any { it !in memberIds } == true) {
                    sound.stop(group.tag)
                }
                if (post(group, members, prefs, channel, quiet, systemReplay)) {
                    legacy.forEach { notifications.cancel(it.tag, REMINDER_ID) }
                    due.forEach { member ->
                        val next = checkNotNull(member.next)
                        dao.saveDelivery(next)
                        next.nextAt?.let {
                            futureRetries.add(it)
                            if (member.midnight == null || it < member.midnight) reminderRetries.add(it)
                        }
                    }
                } else if (due.isNotEmpty()) {
                    // Retry without consuming anyone's repeat budget.
                    futureRetries.add(now + MINUTE_MS)
                }
            }
            active[null].orEmpty().forEach { notifications.cancel(it.tag, REMINDER_ID) }
            futureRetries.minOrNull() to reminderRetries.minOrNull()
        }
        val initialAt = repo.nextEvents(now, remindersOnly = true).minOfOrNull { it.at }
        val next = listOfNotNull(initialAt, retryAt, courseAt, cabinetAt, appointmentAt).minOrNull()
        if (next == null) {
            nextAlarm.value = null
            alarm.cancel(pending)
            alarm.cancel(fallback)
            return
        }
        scheduleAlarm(next, pending, fallback)
        nextAlarm.value = next
    }

    private fun scheduleAlarm(next: Long, pending: PendingIntent, fallback: PendingIntent) {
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
    }

    private data class GroupMember(
        val event: Event, val channel: NotificationChannel, val next: Delivery?, val midnight: Long?,
    )

    private fun groupChannel(members: List<GroupMember>, prefs: Preferences): NotificationChannel {
        val channels = members.map { it.channel }
        fun audible(channel: NotificationChannel) =
            channel.importance >= NotificationManager.IMPORTANCE_DEFAULT && channel.sound != null
        fun vibrates(channel: NotificationChannel) =
            channel.importance >= NotificationManager.IMPORTANCE_DEFAULT && channel.shouldVibrate()
        val sound = channels.any(::audible)
        val vibration = channels.any(::vibrates)
        if (sound && vibration && channels.none { audible(it) && vibrates(it) }) {
            val combined = ensureChannel(AlertMode.SOUND_VIBRATION, prefs)
            if (isChannelEnabled(combined) && audible(combined) && vibrates(combined) &&
                channels.filter(::audible).all { it.sound == combined.sound } &&
                channels.filter(::vibrates).all { it.vibrationPattern.contentEquals(combined.vibrationPattern) }) return combined
        }
        return channels.maxWith(compareBy<NotificationChannel>(
            { if (audible(it)) 2 else 0 }, { if (vibrates(it)) 1 else 0 }, { it.importance }, { it.id },
        ))
    }

    private fun groupTitle(group: ReminderGroup): String = context.getString(
        R.string.reminder_group_title, DateFormat.getTimeFormat(context).format(java.util.Date(group.timestamp())),
    )

    private fun groupCount(size: Int): String =
        context.resources.getQuantityString(R.plurals.reminder_group_count, size, size)

    private fun details(members: List<GroupMember>, prefs: Preferences): String? =
        if (prefs.privateNotifications) null else members.joinToString("\n") { it.event.name }

    private fun matches(
        current: Notification?, group: ReminderGroup, members: List<GroupMember>,
        prefs: Preferences, channel: NotificationChannel,
    ): Boolean = current != null &&
        current.visibility == visibility(prefs) &&
        (current.flags and Notification.FLAG_ONGOING_EVENT != 0) == prefs.ongoingReminders &&
        current.channelId == channel.id &&
        current.extras.getStringArrayList(MEMBER_IDS) == members.map { it.event.id } &&
        current.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString() == groupTitle(group) &&
        current.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString() == groupCount(members.size) &&
        current.extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString() == details(members, prefs)

    private fun post(
        group: ReminderGroup, members: List<GroupMember>, prefs: Preferences,
        channel: NotificationChannel, quiet: Boolean, systemReplay: Boolean,
    ): Boolean {
        val count = groupCount(members.size)
        val snooze = NotificationCompat.Action.Builder(
            0, context.getString(R.string.reminder_group_snooze), SnoozeReminderActivity.pendingIntent(context, group.tag),
        ).setAuthenticationRequired(true).build()
        val intake = NotificationCompat.Action.Builder(
            0, context.getString(R.string.reminder_group_mark), ReminderIntakeActivity.pendingIntent(context, group.tag),
        ).setAuthenticationRequired(true).build()
        return try {
            val notification = builder(prefs, channel.id)
                .setContentTitle(groupTitle(group))
                .setContentText(count)
                .setNumber(members.size)
                .addExtras(Bundle().apply { putStringArrayList(MEMBER_IDS, ArrayList(members.map { it.event.id })) })
                .setContentIntent(group.openIntent(context))
                .setOngoing(prefs.ongoingReminders)
                .setAutoCancel(false)
                // Quiet reposts must not share AndroidX's default silent group across scheduled times.
                .setGroup(group.tag)
                .setSilent(quiet)
                .setOnlyAlertOnce(quiet)
                .setDeleteIntent(dismissIntent(group.tag))
                .setWhen(group.timestamp())
                .setShowWhen(false)
                .setTimeoutAfter(24 * 60 * MINUTE_MS)
                .addAction(intake)
                .addAction(snooze)
            details(members, prefs)?.let { notification.setStyle(NotificationCompat.BigTextStyle().bigText(it).setSummaryText(count)) }
            if (!quiet) sound.beforeAlert(channel)
            val card = notification.build()
            notifications.notify(group.tag, REMINDER_ID, card)
            if (!quiet) runCatching {
                sound.play(group.tag, REMINDER_ID, channel, prefs.soundPlays, card.takeIf { systemReplay })
            }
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
        sound.stop(ReminderGroup.fromTag(tag)?.tag)
        if (tag != null) snooze(tag, dismissed = true)
    }

    private fun visibility(prefs: Preferences) =
        if (prefs.privateNotifications) Notification.VISIBILITY_PRIVATE else Notification.VISIBILITY_PUBLIC

    private fun builder(prefs: Preferences, channelId: String): NotificationCompat.Builder {
        val open = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val redacted = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(context.getString(R.string.app_name))
            .setContentText(context.getString(R.string.private_reminder))
            .build()
        return NotificationCompat.Builder(context, channelId)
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

    fun appointmentChannelAvailable(prefs: Preferences): Boolean = appointmentAlerts.isChannelAvailable(prefs)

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
                if (intent.action != SNOOZE && intent.action != DISMISSED) IntakeWidget.refresh(app)
                when (intent.action) {
                    SNOOZE -> intent.data?.lastPathSegment?.let { app.reminders.snooze(it) }
                    DISMISSED -> app.reminders.dismissed(intent.data?.lastPathSegment)
                    ALARM -> app.reminders.refresh(fromAlarm = true)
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
