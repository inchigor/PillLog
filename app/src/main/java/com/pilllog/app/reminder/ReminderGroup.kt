package com.pilllog.app.reminder

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.pilllog.app.MainActivity
import com.pilllog.app.data.Event
import java.time.LocalDate
import java.time.ZoneId

const val OPEN_REMINDER_GROUP = "com.pilllog.app.OPEN_REMINDER_GROUP"

data class ReminderGroup(val day: Long, val minute: Int) {
    val tag: String get() = "group:$day:$minute"
    val time get() = LocalDate.ofEpochDay(day).atStartOfDay().plusMinutes(minute.toLong())
    fun timestamp(): Long = time.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    fun uri(authority: String): Uri = Uri.Builder().scheme("pilllog").authority(authority).appendPath(tag).build()

    fun openIntent(context: Context): PendingIntent = PendingIntent.getActivity(
        context, 0, Intent(context, MainActivity::class.java).setAction(OPEN_REMINDER_GROUP)
            .setData(uri("reminder"))
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    companion object {
        private val days = LocalDate.of(1900, 1, 1).toEpochDay()..LocalDate.of(9999, 12, 31).toEpochDay()

        fun fromTag(tag: String?): ReminderGroup? {
            // Older notifications used the full event ID as their tag.
            val parts = tag?.split(if (tag.startsWith("group:")) ':' else '/') ?: return null
            if (parts.size != 3) return null
            val day = parts[1].toLongOrNull()?.takeIf { it in days } ?: return null
            val minute = parts[2].toIntOrNull()?.takeIf { it in 0..1439 } ?: return null
            return ReminderGroup(day, minute)
        }
    }
}

internal val Event.reminderGroup get() = ReminderGroup(day, minute)

class ReminderGroupRequest(val group: ReminderGroup)
