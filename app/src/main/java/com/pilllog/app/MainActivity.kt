package com.pilllog.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.pilllog.app.reminder.OPEN_STOCK
import com.pilllog.app.ui.PillApp

class MainActivity : ComponentActivity() {
    private var stockRequest by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        stockRequest = intent.stockRequest()
        enableEdgeToEdge()
        setContent {
            PillApp(application as PillLogApplication, stockRequest = stockRequest, onStockRequestHandled = {
                stockRequest = null
                if (intent.action == OPEN_STOCK) setIntent(Intent(this, MainActivity::class.java))
            })
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        stockRequest = intent.stockRequest()
    }

    private fun Intent.stockRequest(): String? =
        data?.takeIf { action == OPEN_STOCK && it.scheme == "pilllog" && it.authority == "stock" }
            ?.pathSegments?.singleOrNull()
}
