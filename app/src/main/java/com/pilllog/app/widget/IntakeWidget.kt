package com.pilllog.app.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.os.Bundle
import android.util.TypedValue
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

private const val MAX_INTAKES = 3
private const val CONFIRM = "com.pilllog.app.WIDGET_CONFIRM"

// A cached button must never apply to the next event or to a changed quantity.
// Keep medication details out of the PendingIntent URI.
internal fun Event.widgetToken(): String = Base64.getUrlEncoder().withoutPadding().encodeToString(
    MessageDigest.getInstance("SHA-256").digest(Json.encodeToString(this).toByteArray()),
)

internal suspend fun PillRepository.confirmWidgetIntake(token: String, lockEnabled: () -> Boolean?): Boolean =
    database.withTransaction {
        val event = upcomingIntakes(MAX_INTAKES).firstOrNull { it.widgetToken() == token }
            ?: return@withTransaction false
        if (lockEnabled() != false) return@withTransaction false
        // The button is an explicit tap for today's intake, like Today.
        markEvents(listOf(event), MarkKind.TAKEN, allowEarlyToday = true).isNotEmpty()
    }

class IntakeWidgetCompact : IntakeWidget()

open class IntakeWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        updateAsync(context, null)
    }

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) {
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
                combine(changes, app.appLock.enabled.filterNotNull(), app.widgetSettings) { _, _, _ -> Unit }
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
                    val compactIds = manager.getAppWidgetIds(ComponentName(app, IntakeWidgetCompact::class.java))
                    if (ids.isEmpty() && compactIds.isEmpty()) return
                    val settings = app.widgetSettings.first()
                    val events = app.repository.upcomingIntakes(if (ids.isEmpty()) 1 else MAX_INTAKES)
                    val locked = app.lockEnabled()
                    val now = System.currentTimeMillis()
                    for (id in ids) {
                        val options = manager.getAppWidgetOptions(id)
                        val height = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 110)
                        val width = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 180)
                        manager.updateAppWidget(id, views(app, events, locked, now, settings, height, width))
                    }
                    if (compactIds.isNotEmpty()) manager.updateAppWidget(compactIds,
                        compactViews(app, events.firstOrNull(), locked, now, settings))
                }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                // A widget host failure must not prevent reminder delivery.
            }
        }

        internal fun views(
            context: Context, events: List<Event>, locked: Boolean, now: Long, settings: WidgetSettings = WidgetSettings(),
            heightDp: Int = 110, widthDp: Int = 180,
        ): RemoteViews {
            val palette = settings.palette(context)
            val open = openToday(context)
            val event = events.firstOrNull()
            return RemoteViews(context.packageName, R.layout.intake_widget).apply {
                configureRoot(open, palette)
                if (event != null) {
                    bindEvent(context, event, locked, now, palette, open, compact = false)
                    if (heightDp >= 180) {
                        setTextViewTextSize(R.id.widget_time, TypedValue.COMPLEX_UNIT_SP, 30f)
                        setTextViewTextSize(R.id.widget_name, TypedValue.COMPLEX_UNIT_SP, 22f)
                        setTextViewTextSize(R.id.widget_day, TypedValue.COMPLEX_UNIT_SP, 15f)
                        setTextViewTextSize(R.id.widget_amount, TypedValue.COMPLEX_UNIT_SP, 17f)
                        setTextViewTextSize(R.id.widget_next, TypedValue.COMPLEX_UNIT_SP, 14f)
                        setTextViewTextSize(R.id.widget_action, TypedValue.COMPLEX_UNIT_SP, 17f)
                    }
                    applyTextScale(settings, compact = false, spacious = heightDp >= 180)
                    val next = events.getOrNull(1)
                    if (!locked && next != null && heightDp >= 140) {
                        val locale = context.resources.configuration.locales[0]
                        val today = localDateTime(now).toLocalDate()
                        val nextTime = localTime(context, next.dateTime.toLocalTime(), locale)
                        val nextDay = dayLabel(context, next.dateTime.toLocalDate(), today)
                        val nextText = if (next.dateTime.toLocalDate() == today) nextTime else "$nextDay $nextTime"
                        setTextViewText(R.id.widget_next, context.getString(R.string.widget_next, nextText))
                        setTextColor(R.id.widget_next, palette.text)
                        setViewVisibility(R.id.widget_next, View.VISIBLE)
                    } else {
                        setViewVisibility(R.id.widget_next, View.GONE)
                    }
                } else {
                    setTextViewText(R.id.widget_day, "")
                    setTextViewText(R.id.widget_time, "")
                    setTextViewText(R.id.widget_name, context.getString(R.string.widget_empty))
                    setTextColor(R.id.widget_name, palette.text)
                    setTextViewText(R.id.widget_amount, "")
                    setViewVisibility(R.id.widget_amount, View.GONE)
                    setViewVisibility(R.id.widget_next, View.GONE)
                    setViewVisibility(R.id.widget_action, View.GONE)
                    setContentDescription(R.id.widget_root, context.getString(R.string.widget_empty_description))
                }
            }
        }

        internal fun compactViews(
            context: Context, event: Event?, locked: Boolean, now: Long, settings: WidgetSettings = WidgetSettings(),
        ): RemoteViews {
            val palette = settings.palette(context)
            val open = openToday(context)
            return RemoteViews(context.packageName, R.layout.intake_widget_compact).apply {
                configureRoot(open, palette)
                if (event != null) {
                    bindEvent(context, event, locked, now, palette, open, compact = true)
                    applyTextScale(settings, compact = true, spacious = false)
                } else {
                    setTextColor(R.id.widget_time, palette.primary)
                    setTextColor(R.id.widget_name, palette.text)
                    setTextViewText(R.id.widget_time, context.getString(R.string.app_name))
                    setTextViewText(R.id.widget_name, context.getString(R.string.widget_empty))
                    setTextViewText(R.id.widget_amount, "")
                    setViewVisibility(R.id.widget_amount, View.GONE)
                    setContentDescription(R.id.widget_root, context.getString(R.string.widget_empty_description))
                    setViewVisibility(R.id.widget_action, View.GONE)
                    setOnClickPendingIntent(R.id.widget_action, open)
                    setContentDescription(R.id.widget_action, context.getString(R.string.widget_open_today))
                }
            }
        }

        private fun openToday(context: Context) =
            PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java)
                .setAction(TodayRequest.TODAY.action)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE)

        private fun WidgetSettings.palette(context: Context): WidgetPalette {
            val night = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
            return widgetPalette(style, night == Configuration.UI_MODE_NIGHT_YES, opacityPercent)
        }

        private fun RemoteViews.applyTextScale(settings: WidgetSettings, compact: Boolean, spacious: Boolean) {
            val scale = settings.textSize.scale
            if (scale == 1f) return
            if (compact) {
                setTextViewTextSize(R.id.widget_time, TypedValue.COMPLEX_UNIT_SP, 15f * scale)
                setTextViewTextSize(R.id.widget_name, TypedValue.COMPLEX_UNIT_SP, 15f * scale)
                setTextViewTextSize(R.id.widget_amount, TypedValue.COMPLEX_UNIT_SP, 13f * scale)
                setTextViewTextSize(R.id.widget_action, TypedValue.COMPLEX_UNIT_SP, 14f * scale)
            } else {
                setTextViewTextSize(R.id.widget_day, TypedValue.COMPLEX_UNIT_SP, (if (spacious) 15f else 13f) * scale)
                setTextViewTextSize(R.id.widget_time, TypedValue.COMPLEX_UNIT_SP, (if (spacious) 30f else 24f) * scale)
                setTextViewTextSize(R.id.widget_name, TypedValue.COMPLEX_UNIT_SP, (if (spacious) 22f else 19f) * scale)
                setTextViewTextSize(R.id.widget_amount, TypedValue.COMPLEX_UNIT_SP, (if (spacious) 17f else 15f) * scale)
                setTextViewTextSize(R.id.widget_next, TypedValue.COMPLEX_UNIT_SP, (if (spacious) 14f else 13f) * scale)
                setTextViewTextSize(R.id.widget_action, TypedValue.COMPLEX_UNIT_SP, (if (spacious) 17f else 16f) * scale)
            }
        }

        private fun RemoteViews.configureRoot(open: PendingIntent, palette: WidgetPalette) {
            setOnClickPendingIntent(R.id.widget_root, open)
            // Tint the rounded drawable separately so opacity never affects text or controls.
            setInt(R.id.widget_background, "setColorFilter", palette.background or Color.BLACK)
            setInt(R.id.widget_background, "setImageAlpha", Color.alpha(palette.background))
        }

        private fun dayLabel(context: Context, date: java.time.LocalDate, today: java.time.LocalDate): String {
            val locale = context.resources.configuration.locales[0]
            return when (date) {
                today -> context.getString(R.string.today)
                today.plusDays(1) -> context.getString(R.string.widget_tomorrow)
                else -> date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.SHORT).withLocale(locale))
            }
        }

        private fun RemoteViews.bindEvent(
            context: Context, event: Event, locked: Boolean, now: Long, palette: WidgetPalette,
            open: PendingIntent, compact: Boolean,
        ) {
            val locale = context.resources.configuration.locales[0]
            val time = localTime(context, event.dateTime.toLocalTime(), locale)
            val today = localDateTime(now).toLocalDate()
            val date = event.dateTime.toLocalDate()
            val day = dayLabel(context, date, today)
            val whenText = context.getString(R.string.widget_date_time, day, time)
            val name = if (locked) "" else event.name
            val amount = if (locked) "" else {
                val value = context.resources.stockAmount(event.form, event.quantity)
                when (event.form) {
                    Form.SPRAY, Form.INJECTION, Form.OTHER -> context.getString(
                        R.string.widget_form_amount, context.getString(formLabel(event.form)), value)
                    else -> value
                }
            }
            if (!compact) {
                setTextViewText(R.id.widget_day, day)
                setTextColor(R.id.widget_day, palette.text)
            }
            setTextViewText(R.id.widget_time, if (compact && date != today) whenText else time)
            setTextViewText(R.id.widget_name, name)
            setTextViewText(R.id.widget_amount, amount)
            setViewVisibility(R.id.widget_amount, if (locked) View.GONE else View.VISIBLE)
            setTextColor(R.id.widget_time, palette.primary)
            setTextColor(R.id.widget_name, palette.text)
            setTextColor(R.id.widget_amount, palette.text)
            setContentDescription(R.id.widget_root,
                if (locked) context.getString(R.string.widget_locked_description, whenText)
                else context.getString(R.string.widget_description, whenText, name, amount))

            val confirm = !locked && !date.isAfter(today)
            setInt(R.id.widget_action, "setBackgroundResource",
                if (palette.primary == 0xFFA9CDB1.toInt()) R.drawable.widget_action_background_dark
                else R.drawable.widget_action_background)
            setTextColor(R.id.widget_action, palette.onPrimary)
            if (confirm) {
                setViewVisibility(R.id.widget_action, View.VISIBLE)
                setTextViewText(R.id.widget_action, context.getString(R.string.widget_take))
                setContentDescription(R.id.widget_action, context.getString(R.string.confirm_named, name))
                setOnClickPendingIntent(R.id.widget_action, PendingIntent.getBroadcast(context, 0,
                    Intent(context, if (compact) IntakeWidgetCompact::class.java else IntakeWidget::class.java)
                        .setAction(CONFIRM).setData("pilllog://widget/${event.widgetToken()}".toUri()),
                    PendingIntent.FLAG_IMMUTABLE))
            } else {
                setViewVisibility(R.id.widget_action, View.VISIBLE)
                setTextViewText(R.id.widget_action, context.getString(R.string.widget_open_short))
                setContentDescription(R.id.widget_action, context.getString(R.string.widget_open))
                setOnClickPendingIntent(R.id.widget_action, open)
            }
        }
    }
}
