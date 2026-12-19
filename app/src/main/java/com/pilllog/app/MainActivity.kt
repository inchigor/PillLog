package com.pilllog.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.fragment.app.FragmentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.pilllog.app.reminder.OPEN_CABINET
import com.pilllog.app.reminder.OPEN_DOCTORS
import com.pilllog.app.reminder.OPEN_MEDICATION
import com.pilllog.app.reminder.OPEN_REMINDER_GROUP
import com.pilllog.app.reminder.OPEN_STOCK
import com.pilllog.app.reminder.ReminderGroup
import com.pilllog.app.reminder.ReminderGroupRequest
import com.pilllog.app.ui.AppLockGate
import com.pilllog.app.ui.PillApp

enum class TodayRequest(val action: String) {
    TODAY("com.pilllog.app.OPEN_TODAY"),
    AD_HOC("com.pilllog.app.OPEN_AD_HOC"),
}

class MainActivity : FragmentActivity() {
    private var todayRequest by mutableStateOf<TodayRequest?>(null)

    private var stockRequest by mutableStateOf<String?>(null)

    private var reminderRequest by mutableStateOf<ReminderGroupRequest?>(null)

    private var medicationRequest by mutableStateOf<String?>(null)

    private var cabinetRequest by mutableStateOf(false)

    private var doctorsRequest by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        readRequests(intent)
        enableEdgeToEdge()
        setContent {
            AppLockGate(application as PillLogApplication) {
                PillApp(application as PillLogApplication, reminderRequest = reminderRequest, stockRequest = stockRequest,
                    medicationRequest = medicationRequest, cabinetRequest = cabinetRequest, doctorsRequest = doctorsRequest,
                    todayRequest = todayRequest,
                    onTodayRequestHandled = { request ->
                        if (todayRequest == request) {
                            todayRequest = null
                            if (intent.action == request.action) setIntent(Intent(this, MainActivity::class.java))
                        }
                    },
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
                    onMedicationRequestHandled = {
                        medicationRequest = null
                        if (intent.action == OPEN_MEDICATION) setIntent(Intent(this, MainActivity::class.java))
                    },
                    onCabinetRequestHandled = {
                        cabinetRequest = false
                        if (intent.action == OPEN_CABINET) setIntent(Intent(this, MainActivity::class.java))
                    },
                    onDoctorsRequestHandled = {
                        doctorsRequest = false
                        if (intent.action == OPEN_DOCTORS) setIntent(Intent(this, MainActivity::class.java))
                    },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        readRequests(intent)
    }

    private fun readRequests(intent: Intent) {
        todayRequest = TodayRequest.entries.firstOrNull { it.action == intent.action }
        stockRequest = intent.stockRequest()
        cabinetRequest = intent.action == OPEN_CABINET
        doctorsRequest = intent.action == OPEN_DOCTORS
        medicationRequest = intent.data?.takeIf {
            intent.action == OPEN_MEDICATION && it.scheme == "pilllog" && it.authority == "medication"
        }?.pathSegments?.singleOrNull()
        val tag = intent.data?.takeIf {
            intent.action == OPEN_REMINDER_GROUP && it.scheme == "pilllog" && it.authority == "reminder"
        }?.pathSegments?.singleOrNull()
        reminderRequest = ReminderGroup.fromTag(tag)?.let(::ReminderGroupRequest)
    }

    private fun Intent.stockRequest(): String? =
        data?.takeIf { action == OPEN_STOCK && it.scheme == "pilllog" && it.authority == "stock" }
            ?.pathSegments?.singleOrNull()
}
