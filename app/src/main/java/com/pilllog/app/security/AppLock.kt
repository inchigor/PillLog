package com.pilllog.app.security

import android.app.Activity
import android.app.Application
import android.content.Context
import android.os.Bundle
import android.os.SystemClock
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.preferencesDataStore
import androidx.fragment.app.FragmentActivity
import com.pilllog.app.PillLogApplication
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

private val Context.securitySettings by preferencesDataStore("security")
private val enabledKey = booleanPreferencesKey("app_lock")

class AppLock(private val app: PillLogApplication) {
    private val _enabled = MutableStateFlow<Boolean?>(null)
    val enabled = _enabled.asStateFlow()
    private val _locked = MutableStateFlow(true)
    val locked = _locked.asStateFlow()

    private var started = 0
    private var backgroundAt = 0L

    init {
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityStarted(activity: Activity) {
                if (started == 0 && backgroundAt != 0L) {
                    if (SystemClock.elapsedRealtime() - backgroundAt >= 30_000L) lock()
                    backgroundAt = 0L
                }
                started++
            }

            override fun onActivityStopped(activity: Activity) {
                started = (started - 1).coerceAtLeast(0)
                if (started == 0 && !activity.isChangingConfigurations) {
                    backgroundAt = SystemClock.elapsedRealtime()
                }
            }

            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
            override fun onActivityResumed(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        })
        app.background.launch {
            app.securitySettings.data.collect { settings ->
                val value = settings[enabledKey] ?: false
                _enabled.value = value
                if (!value) _locked.value = false
            }
        }
    }

    suspend fun setEnabled(value: Boolean) {
        app.securitySettings.edit { it[enabledKey] = value }
        _enabled.value = value
        _locked.value = false
    }

    fun lock() {
        if (_enabled.value == true) _locked.value = true
    }

    fun unlock() {
        _locked.value = false
    }

    fun canAuthenticate(context: Context): Boolean =
        BiometricManager.from(context).canAuthenticate(authenticators()) == BiometricManager.BIOMETRIC_SUCCESS

    fun authenticate(
        activity: FragmentActivity,
        title: String,
        subtitle: String,
        onResult: (Boolean) -> Unit,
    ) {
        if (!canAuthenticate(activity)) {
            onResult(false)
            return
        }
        val prompt = BiometricPrompt(activity, ContextCompat.getMainExecutor(activity),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    onResult(true)
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    onResult(false)
                }

                override fun onAuthenticationFailed() {
                    // Keep the prompt open; the system allows another attempt.
                }
            })
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle(title)
            .setSubtitle(subtitle)
            .setAllowedAuthenticators(authenticators())
            .build()
        prompt.authenticate(info)
    }
}

// Weak biometrics plus device credential lets Android fall back to a PIN/pattern/password.
// This also prevents a lockout when no biometric is enrolled.
private fun authenticators(): Int =
    BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL
