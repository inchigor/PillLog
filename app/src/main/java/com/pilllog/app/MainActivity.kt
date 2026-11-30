package com.pilllog.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.pilllog.app.reminder.OPEN_REMINDER_GROUP
import com.pilllog.app.reminder.OPEN_STOCK
import com.pilllog.app.reminder.ReminderGroup
import com.pilllog.app.reminder.ReminderGroupRequest
import com.pilllog.app.ui.PillApp

class MainActivity : ComponentActivity() {
    private var stockRequest by mutableStateOf<String?>(null)

    private var reminderRequest by mutableStateOf<ReminderGroupRequest?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        readRequests(intent)
        enableEdgeToEdge()
        setContent {
            PillApp(application as PillLogApplication, reminderRequest = reminderRequest, stockRequest = stockRequest,
                onStockRequestHandled = {
                    stockRequest = null
                    if (intent.action == OPEN_STOCK) setIntent(Intent(this, MainActivity::class.java))
                },
                onReminderRequestHandled = {
                    if (reminderRequest === it) {
                        reminderRequest = null
                        if (intent.action == OPEN_REMINDER_GROUP) setIntent(Intent(this, MainActivity::class.java))
                    }
                },
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        readRequests(intent)
    }

    private fun readRequests(intent: Intent) {
        stockRequest = intent.stockRequest()
        val tag = intent.data?.takeIf {
            intent.action == OPEN_REMINDER_GROUP && it.scheme == "pilllog" && it.authority == "reminder"
        }?.pathSegments?.singleOrNull()
        reminderRequest = ReminderGroup.fromTag(tag)?.let(::ReminderGroupRequest)
    }

    private fun Intent.stockRequest(): String? =
        data?.takeIf { action == OPEN_STOCK && it.scheme == "pilllog" && it.authority == "stock" }
            ?.pathSegments?.singleOrNull()
}
