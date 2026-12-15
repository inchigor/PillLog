package com.pilllog.app.ui

import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pilllog.app.PillLogApplication
import com.pilllog.app.R

@Composable
fun AppLockGate(app: PillLogApplication, content: @Composable () -> Unit) {
    val enabled by app.appLock.enabled.collectAsStateWithLifecycle(null)
    val locked by app.appLock.locked.collectAsStateWithLifecycle(true)
    val activity = LocalActivity.current

    DisposableEffect(activity, enabled) {
        if (activity != null && enabled != null) {
            if (Build.VERSION.SDK_INT >= 33) {
                activity.setRecentsScreenshotEnabled(!enabled!!)
            } else if (enabled == true) {
                activity.window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
            } else {
                activity.window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            }
        }
        onDispose {
            if (activity != null && Build.VERSION.SDK_INT < 33) {
                activity.window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            }
        }
    }

    when {
        enabled == null -> PillTheme(isSystemInDarkTheme()) {
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center) {
                    Text(stringResource(R.string.app_name), style = MaterialTheme.typography.titleLarge)
                    Spacer(Modifier.height(18.dp))
                    CircularProgressIndicator(Modifier.size(28.dp))
                }
            }
        }
        enabled == false || !locked -> content()
        else -> PillTheme(isSystemInDarkTheme()) {
            LockScreen(app, activity as? FragmentActivity)
        }
    }
}

@Composable
private fun LockScreen(app: PillLogApplication, activity: FragmentActivity?) {
    var prompting by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val title = stringResource(R.string.app_lock_auth_title)
    val subtitle = stringResource(R.string.app_lock_auth_subtitle)

    fun prompt() {
        val host = activity ?: return
        if (prompting) return
        prompting = true
        failed = false
        app.appLock.authenticate(host, title, subtitle) { success ->
            prompting = false
            if (success) app.appLock.unlock() else failed = true
        }
    }

    LaunchedEffect(Unit) { prompt() }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            Modifier.fillMaxSize().then(
                if (LocalForest.current.paper) Modifier.safeDrawingPadding().verticalScroll(rememberScrollState())
                else Modifier
            ).padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Surface(Modifier.size(72.dp), shape = CircleShape, color = MaterialTheme.colorScheme.primaryContainer) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.Lock, null, Modifier.size(32.dp),
                        tint = MaterialTheme.colorScheme.onPrimaryContainer)
                }
            }
            Spacer(Modifier.height(20.dp))
            Text(stringResource(R.string.app_lock_locked), style = MaterialTheme.typography.headlineSmall,
                textAlign = TextAlign.Center)
            Spacer(Modifier.height(7.dp))
            Text(stringResource(R.string.app_lock_body), style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
            if (failed) {
                Spacer(Modifier.height(8.dp))
                Text(stringResource(R.string.app_lock_failed), color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall)
            }
            Spacer(Modifier.height(22.dp))
            MainAction(onClick = ::prompt, enabled = !prompting) { Text(stringResource(R.string.app_lock_unlock)) }
            if (activity != null && !app.appLock.canAuthenticate(activity)) {
                TextButton(onClick = { activity.startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS)) }) {
                    Text(stringResource(R.string.app_lock_open_settings))
                }
            }
        }
    }
}
