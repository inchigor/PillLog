package com.pilllog.app.reminder

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.room.withTransaction
import com.pilllog.app.MainActivity
import com.pilllog.app.R
import com.pilllog.app.data.PillRepository
import com.pilllog.app.data.Preferences
import com.pilllog.app.data.localDateTime
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

internal const val OPEN_CABINET = "com.pilllog.app.OPEN_CABINET"
private const val CHANNEL = "cabinet_expiry"
private const val NOTIFICATION_ID = 33
private const val WARN_DAYS = 30L
private const val REPEAT_DAYS = 7L
private val NOTICE_TIME = LocalTime.of(9, 0)

class CabinetExpiryAlerts(
    private val context: Context,
    private val repo: PillRepository,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val manager = context.getSystemService(NotificationManager::class.java)
    private val mutex = Mutex()

    suspend fun refresh() = mutex.withLock {
        val prefs = repo.dao.preferences() ?: Preferences()
        if (!prefs.cabinetExpiryAlerts || !manager.areNotificationsEnabled()) return@withLock
        val at = now()
        if (localDateTime(at).toLocalTime() < NOTICE_TIME) return@withLock
        val today = localDateTime(at).toLocalDate().toEpochDay()
        val due = repo.dao.cabinetItems().filter { item ->
            val expires = item.expiresOn ?: return@filter false
            expires <= today + WARN_DAYS &&
                (item.expiryNotifiedOn == null || today - item.expiryNotifiedOn >= REPEAT_DAYS)
        }
        if (due.isEmpty() || !post()) return@withLock
        repo.database.withTransaction {
            repo.dao.markCabinetNotified(due.map { it.id }, today)
        }
    }

    suspend fun nextCheckAt(): Long? {
        val prefs = repo.dao.preferences() ?: Preferences()
        if (!prefs.cabinetExpiryAlerts || !manager.areNotificationsEnabled()) return null
        val at = now()
        val today = localDateTime(at).toLocalDate()
        val items = repo.dao.cabinetItems().filter { it.expiresOn != null }
        if (items.isEmpty()) return null
        val todayEpoch = today.toEpochDay()
        val due = items.filter { it.expiresOn!! <= todayEpoch + WARN_DAYS }
        val nextDay = if (due.any { item ->
                val notified = item.expiryNotifiedOn ?: return@any true
                todayEpoch - notified >= REPEAT_DAYS
            }) {
            if (localDateTime(at).toLocalTime() < NOTICE_TIME) today else today.plusDays(1)
        } else if (due.isNotEmpty()) {
            val nextAllowed = due.mapNotNull { it.expiryNotifiedOn?.plus(REPEAT_DAYS) }.minOrNull()
            LocalDate.ofEpochDay(nextAllowed ?: today.plusDays(1).toEpochDay())
        } else {
            LocalDate.ofEpochDay(items.minOf { it.expiresOn!! } - WARN_DAYS)
        }
        return nextDay.atTime(NOTICE_TIME).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    }

    private fun post(): Boolean {
        val channel = manager.getNotificationChannel(CHANNEL) ?: run {
            manager.createNotificationChannel(NotificationChannel(CHANNEL,
                context.getString(R.string.cabinet_expiry_channel), NotificationManager.IMPORTANCE_LOW).apply {
                setSound(null, null)
                enableVibration(false)
            })
            manager.getNotificationChannel(CHANNEL)
        } ?: return false
        if (channel.importance == NotificationManager.IMPORTANCE_NONE) return false
        val open = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java)
            .setAction(OPEN_CABINET)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val text = context.getString(R.string.cabinet_expiry_notification_text)
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(context.getString(R.string.cabinet_expiry_notification_title))
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setContentIntent(open)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .build()
        return try {
            manager.notify(NOTIFICATION_ID, notification)
            true
        } catch (_: SecurityException) {
            false
        }
    }
}
