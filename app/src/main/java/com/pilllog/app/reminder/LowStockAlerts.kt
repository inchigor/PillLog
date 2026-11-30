package com.pilllog.app.reminder

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.pilllog.app.MainActivity
import com.pilllog.app.R
import com.pilllog.app.data.Medication
import com.pilllog.app.data.PillRepository
import com.pilllog.app.data.Preferences
import com.pilllog.app.data.isLowStock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal const val OPEN_STOCK = "com.pilllog.app.OPEN_STOCK"
private const val CHANNEL = "stock_low"
private const val NOTIFICATION_ID = 31

class LowStockAlerts(private val context: Context, private val repo: PillRepository) {
    private val manager = context.getSystemService(NotificationManager::class.java)
    private val mutex = Mutex()

    fun observe(scope: CoroutineScope) {
        scope.launch {
            combine(repo.medications, repo.preferences) { _, _ -> Unit }.collect {
                try {
                    refresh()
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                    // The next database update or foreground resume retries.
                }
            }
        }
    }

    suspend fun refresh() = mutex.withLock {
        manager.getNotificationChannel(CHANNEL)?.let { channel ->
            val name = context.getString(R.string.low_stock_channel)
            if (channel.name.toString() != name) {
                channel.name = name
                manager.createNotificationChannel(channel)
            }
        }
        val prefs = repo.dao.preferences() ?: Preferences()
        val candidates = if (prefs.lowStockAlerts && manager.areNotificationsEnabled()) {
            repo.dao.medications().filter { !it.archived && it.isLowStock }.associateBy { it.id }
        } else emptyMap()
        manager.activeNotifications.filter { it.id == NOTIFICATION_ID }.forEach { active ->
            val med = candidates[active.tag]
            if (med == null) manager.cancel(active.tag, NOTIFICATION_ID)
            else if (active.notification.visibility != visibility(prefs)) {
                if (!post(med, prefs, quiet = true)) manager.cancel(active.tag, NOTIFICATION_ID)
            }
        }
        candidates.values.filterNot { it.lowStockNotified }.forEach { med ->
            repo.postLowStockAlert(med.id) { current, settings -> post(current, settings, quiet = false) }
        }
    }

    private fun visibility(prefs: Preferences) =
        if (prefs.privateNotifications) Notification.VISIBILITY_PRIVATE else Notification.VISIBILITY_PUBLIC

    private fun post(med: Medication, prefs: Preferences, quiet: Boolean): Boolean {
        if (!manager.areNotificationsEnabled()) return false
        if (manager.getNotificationChannel(CHANNEL) == null) {
            manager.createNotificationChannel(NotificationChannel(CHANNEL,
                context.getString(R.string.low_stock_channel), NotificationManager.IMPORTANCE_DEFAULT))
        }
        val channel = manager.getNotificationChannel(CHANNEL) ?: return false
        if (channel.importance == NotificationManager.IMPORTANCE_NONE || !manager.isGroupOpen(channel)) return false
        val intent = Intent(context, MainActivity::class.java).setAction(OPEN_STOCK)
            .setData(Uri.Builder().scheme("pilllog").authority("stock").appendPath(med.id).build())
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val open = PendingIntent.getActivity(context, 0, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val generic = context.getString(R.string.low_stock_public)
        val title = context.getString(R.string.low_stock_channel)
        val publicNotification = Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(context.getString(R.string.app_name))
            .setContentText(generic)
            .build()
        return try {
            manager.notify(med.id, NOTIFICATION_ID, Notification.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_notification)
                .setCategory(Notification.CATEGORY_STATUS)
                .setContentTitle(if (prefs.privateNotifications) context.getString(R.string.app_name) else title)
                .setContentText(if (prefs.privateNotifications) generic else med.name)
                .setVisibility(visibility(prefs))
                .setPublicVersion(publicNotification)
                .setContentIntent(open)
                .setAutoCancel(true)
                .setOnlyAlertOnce(quiet)
                .build())
            true
        } catch (_: SecurityException) {
            false
        }
    }
}
