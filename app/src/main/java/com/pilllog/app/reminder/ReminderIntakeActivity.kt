package com.pilllog.app.reminder

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.pilllog.app.PillLogApplication
import com.pilllog.app.ui.PillApp

// A private entry point keeps exported launcher intents from acting as a notification action.
class ReminderIntakeActivity : ComponentActivity() {
    private var request by mutableStateOf<ReminderIntakeRequest?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) request = intakeRequest(intent)
        enableEdgeToEdge()
        setContent {
            PillApp(application as PillLogApplication, request) { handled ->
                if (request === handled) request = null
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        request = intakeRequest(intent)
    }

    private fun intakeRequest(intent: Intent): ReminderIntakeRequest? =
        intent.data?.lastPathSegment?.takeIf { intent.action == INTAKE }?.let(::ReminderIntakeRequest)

    companion object {
        private const val INTAKE = "com.pilllog.app.REMINDER_INTAKE"

        fun pendingIntent(context: Context, eventId: String): PendingIntent = PendingIntent.getActivity(
            context, 0, Intent(context, ReminderIntakeActivity::class.java).setAction(INTAKE)
                .setData(Uri.Builder().scheme("pilllog").authority("intake").appendPath(eventId).build()),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }
}

class ReminderIntakeRequest(val eventId: String)
