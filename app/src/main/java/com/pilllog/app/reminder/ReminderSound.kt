package com.pilllog.app.reminder

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Build
import android.os.PowerManager
import com.pilllog.app.PillLogApplication
import com.pilllog.app.data.SOUND_PLAY_COUNTS
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val SOUND_WAKE_TIMEOUT_MS = 30_000L

/** The channel plays the first tone. This session adds only the remaining plays. */
internal class ReminderSound(private val context: Context, private val manager: NotificationManager) {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val power = context.getSystemService(PowerManager::class.java)
    private val scope = (context.applicationContext as PillLogApplication).background
    private var session: Job? = null
    private var activeTag: String? = null
    @Synchronized
    fun play(tag: String?, id: Int, channel: NotificationChannel, count: Int, nativeReplay: Notification? = null) {
        val uri = channel.sound ?: return
        if (count !in SOUND_PLAY_COUNTS || count == 1 || !audible(channel.id)) return
        stopAll()
        activeTag = tag
        val wakeLock = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "PillLog:ReminderSound").apply {
            setReferenceCounted(false)
            acquire(SOUND_WAKE_TIMEOUT_MS)
        }
        session = scope.launch(Dispatchers.Main) {
            // Keep the symbolic default URI so MediaPlayer can use Android's cached copy.
            val player = runCatching { MediaPlayer() }.getOrNull() ?: return@launch
            try {
                player.setAudioAttributes(AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                player.setDataSource(context, uri)
                suspendCancellableCoroutine<Unit> { ready ->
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
                // The first play is owned by Android. Allow its full duration before starting our player.
                delay(duration.toLong() + 250)
                repeat(count - 1) {
                    // Android may start the channel tone later than notify() returns.
                    // Its active playback is visible through AudioManager without microphone access.
                    while (audio.activePlaybackConfigurations.any {
                        it.audioAttributes.usage == AudioAttributes.USAGE_NOTIFICATION ||
                            it.audioAttributes.usage == AudioAttributes.USAGE_NOTIFICATION_RINGTONE
                    }) {
                        if (!stillActive()) return@launch
                        delay(50)
                    }
                    if (!stillActive()) return@launch
                    if (nativeReplay != null) {
                        // Android 17 owns background notification audio. Re-alert the existing
                        // card without creating a new delivery or touching the reminder schedule.
                        manager.notify(tag, id, nativeReplay)
                        delay(duration.toLong() + 250)
                        return@repeat
                    }
                    coroutineScope {
                        val guard = launch {
                            while (stillActive()) delay(100)
                            this@coroutineScope.cancel()
                        }
                        try {
                            suspendCancellableCoroutine<Unit> { done ->
                                player.setOnCompletionListener { if (done.isActive) done.resume(Unit) }
                                player.setOnErrorListener { _, _, _ ->
                                    if (done.isActive) done.resumeWithException(IllegalStateException("Audio unavailable"))
                                    true
                                }
                                // PlaybackCompleted restarts from the beginning on start().
                                player.start()
                            }
                        } finally {
                            guard.cancel()
                        }
                    }
                    delay(250)
                }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                // Some channel sounds are only readable by Android's notification service.
            } finally {
                player.release()
            }
        }.apply {
            invokeOnCompletion { if (wakeLock.isHeld) wakeLock.release() }
        }
    }

    @Synchronized fun currentSession(): Job? = session

    fun beforeAlert(channel: NotificationChannel) {
        if (audible(channel.id)) stopAll()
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
