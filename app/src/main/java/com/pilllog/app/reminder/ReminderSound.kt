package com.pilllog.app.reminder

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.os.Build
import com.pilllog.app.PillLogApplication
import com.pilllog.app.data.SOUND_PLAY_COUNTS
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The channel plays the first tone. This session adds only the remaining plays. */
internal class ReminderSound(private val context: Context, private val manager: NotificationManager) {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val scope = (context.applicationContext as PillLogApplication).background
    private var session: Job? = null
    private var activeTag: String? = null

    @Synchronized
    fun play(tag: String?, id: Int, channel: NotificationChannel, count: Int) {
        stopAll()
        val uri = channel.sound ?: return
        if (count !in SOUND_PLAY_COUNTS || count == 1 || !audible(channel.id)) return
        activeTag = tag
        session = scope.launch(Dispatchers.Main) {
            val source = runCatching {
                if (RingtoneManager.isDefault(uri))
                    RingtoneManager.getActualDefaultRingtoneUri(context, RingtoneManager.TYPE_NOTIFICATION) else uri
            }.getOrNull() ?: return@launch
            val player = runCatching { MediaPlayer() }.getOrNull() ?: return@launch
            try {
                player.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                player.setDataSource(context, source)
                suspendCancellableCoroutine { ready ->
                    player.setOnPreparedListener { if (ready.isActive) ready.resume(Unit) }
                    player.setOnErrorListener { _, _, _ ->
                        if (ready.isActive) ready.resumeWithException(IllegalStateException("Audio unavailable"))
                        true
                    }
                    player.prepareAsync()
                }
                val duration = player.duration.takeIf { it > 0 } ?: return@launch
                fun stillActive() = audible(channel.id) && manager.activeNotifications.any {
                    it.id == id && it.tag == tag && it.notification.channelId == channel.id
                }
                suspend fun waitWhileActive(milliseconds: Long): Boolean {
                    var left = milliseconds
                    while (left > 0) {
                        val step = minOf(left, 100)
                        delay(step)
                        if (!stillActive()) return false
                        left -= step
                    }
                    return true
                }
                repeat(count - 1) {
                    if (!waitWhileActive(duration + 250L)) return@launch
                    player.seekTo(0)
                    player.start()
                }
                waitWhileActive(duration.toLong())
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                // Some channel sounds are only readable by Android's notification service.
            } finally {
                player.release()
            }
        }
    }

    @Synchronized fun stop(tag: String?) {
        if (tag == activeTag) stopAll()
    }

    @Synchronized fun stopAll() {
        session?.cancel()
        session = null
        activeTag = null
    }

    private fun audible(channel: String): Boolean {
        val actual = manager.getNotificationChannel(channel) ?: return false
        return manager.areNotificationsEnabled() && manager.currentInterruptionFilter == NotificationManager.INTERRUPTION_FILTER_ALL &&
            audio.ringerMode == AudioManager.RINGER_MODE_NORMAL &&
            audio.getStreamVolume(AudioManager.STREAM_NOTIFICATION) > 0 &&
            actual.importance >= NotificationManager.IMPORTANCE_DEFAULT && actual.sound != null &&
            manager.isGroupOpen(actual)
    }
}

internal fun NotificationManager.isGroupOpen(channel: NotificationChannel): Boolean =
    Build.VERSION.SDK_INT < 28 || channel.group?.let { getNotificationChannelGroup(it)?.isBlocked != true } != false
