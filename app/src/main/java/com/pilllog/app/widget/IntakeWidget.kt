package com.pilllog.app.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import androidx.core.net.toUri
import androidx.room.withTransaction
import com.pilllog.app.MainActivity
import com.pilllog.app.PillLogApplication
import com.pilllog.app.R
import com.pilllog.app.TodayRequest
import com.pilllog.app.data.Event
import com.pilllog.app.data.Form
import com.pilllog.app.data.MarkKind
import com.pilllog.app.data.PillRepository
import com.pilllog.app.data.localDateTime
import com.pilllog.app.ui.formLabel
import com.pilllog.app.ui.localTime
import com.pilllog.app.ui.stockAmount
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import java.security.MessageDigest
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Base64

private const val CONFIRM = "com.pilllog.app.WIDGET_CONFIRM"

// A cached button must never apply to the next event or to a changed quantity.
// Keep medication details out of the PendingIntent URI.
internal fun Event.widgetToken(): String = Base64.getUrlEncoder().withoutPadding().encodeToString(
    MessageDigest.getInstance("SHA-256").digest(Json.encodeToString(this).toByteArray()),
)

internal suspend fun PillRepository.confirmWidgetIntake(token: String, lockEnabled: () -> Boolean?): Boolean =
    database.withTransaction {
        val event = nextIntake() ?: return@withTransaction false
        if (event.widgetToken() != token || lockEnabled() != false) return@withTransaction false
        // markEvents rechecks the time with early confirmation disabled.
        markEvents(listOf(event), MarkKind.TAKEN).isNotEmpty()
    }

class IntakeWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        updateAsync(context, null)
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == CONFIRM) updateAsync(context, intent.data?.lastPathSegment)
        else super.onReceive(context, intent)
    }

    private fun updateAsync(context: Context, token: String?) {
        val app = context.applicationContext as PillLogApplication
        val result = goAsync()
        app.background.launch {
            try {
                val marked = token != null && app.lockEnabled() == false &&
                    app.repository.confirmWidgetIntake(token) { app.appLock.enabled.value }
                refresh(app)
                if (marked) app.reminders.refresh()
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                // Retry on the next update without logging any event details.
            } finally {
                result.finish()
            }
        }
    }

    companion object {
        private val mutex = Mutex()

        fun observe(app: PillLogApplication) {
            app.background.launch {
                val changes = app.repository.database.invalidationTracker.createFlow("Medication", "Schedule", "EventMark")
                combine(changes, app.appLock.enabled.filterNotNull()) { _, _ -> Unit }
                    .collect { refresh(app) }
            }
        }

        private suspend fun PillLogApplication.lockEnabled() =
            withTimeoutOrNull(2_000L) { appLock.enabled.filterNotNull().first() } ?: true

        suspend fun refresh(app: PillLogApplication) {
            try {
                mutex.withLock {
                    val manager = AppWidgetManager.getInstance(app)
                    val ids = manager.getAppWidgetIds(ComponentName(app, IntakeWidget::class.java))
                    if (ids.isEmpty()) return
                    val next = app.repository.nextIntake()
                    manager.updateAppWidget(ids, views(app, next, app.lockEnabled(), System.currentTimeMillis()))
                }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                // A widget host failure must not prevent reminder delivery.
            }
        }

        internal fun views(context: Context, event: Event?, locked: Boolean, now: Long): RemoteViews {
            val open = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java)
                .setAction(TodayRequest.TODAY.action)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE)
            return RemoteViews(context.packageName, R.layout.intake_widget).apply {
                setOnClickPendingIntent(R.id.widget_root, open)
                // Hosts can reapply these actions to the old view hierarchy.
                setViewVisibility(R.id.widget_action, View.GONE)
                setOnClickPendingIntent(R.id.widget_action, open)
                setContentDescription(R.id.widget_action, context.getString(R.string.widget_open_today))
                if (event == null) {
                    setTextViewText(R.id.widget_time, context.getString(R.string.app_name))
                    setTextViewText(R.id.widget_name, context.getString(R.string.widget_empty))
                    setTextViewText(R.id.widget_amount, "")
                    setContentDescription(R.id.widget_root, context.getString(R.string.widget_empty_description))
                    return@apply
                }

                val locale = context.resources.configuration.locales[0]
                val time = localTime(context, event.dateTime.toLocalTime(), locale)
                val today = localDateTime(now).toLocalDate()
                val date = event.dateTime.toLocalDate()
                val whenText = if (date == today) time else context.getString(R.string.widget_date_time,
                    date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.SHORT).withLocale(locale)), time)
                val name = if (locked) context.getString(R.string.widget_title) else event.name
                val amount = if (locked) "" else {
                    val value = context.resources.stockAmount(event.form, event.quantity)
                    when (event.form) {
                        Form.SPRAY, Form.INJECTION, Form.OTHER -> context.getString(
                            R.string.widget_form_amount, context.getString(formLabel(event.form)), value)
                        else -> value
                    }
                }
                setTextViewText(R.id.widget_time, whenText)
                setTextViewText(R.id.widget_name, name)
                setTextViewText(R.id.widget_amount, amount)
                setContentDescription(R.id.widget_root, if (locked) context.getString(R.string.widget_locked_description, whenText)
                    else context.getString(R.string.widget_description, whenText, name, amount))
                if (locked || event.canConfirmAt(now)) {
                    val action = if (locked) open else PendingIntent.getBroadcast(context, 0,
                        Intent(context, IntakeWidget::class.java).setAction(CONFIRM)
                            .setData("pilllog://widget/${event.widgetToken()}".toUri()),
                        PendingIntent.FLAG_IMMUTABLE)
                    setViewVisibility(R.id.widget_action, View.VISIBLE)
                    setImageViewResource(R.id.widget_action, if (locked) R.drawable.ic_widget_open else R.drawable.ic_widget_check)
                    setContentDescription(R.id.widget_action, if (locked) context.getString(R.string.widget_open)
                        else context.getString(R.string.confirm_named, event.name))
                    setOnClickPendingIntent(R.id.widget_action, action)
                }
            }
        }
    }
}
