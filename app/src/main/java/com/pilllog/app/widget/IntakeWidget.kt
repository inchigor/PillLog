package com.pilllog.app.widget

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.os.Bundle
import android.os.Build
import android.text.SpannableString
import android.text.Spanned
import android.text.style.TypefaceSpan
import android.util.SizeF
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import android.widget.Toast
import androidx.core.graphics.createBitmap
import androidx.core.graphics.withClip
import androidx.core.net.toUri
import androidx.room.withTransaction
import com.pilllog.app.MainActivity
import com.pilllog.app.PillLogApplication
import com.pilllog.app.R
import com.pilllog.app.Readability
import com.pilllog.app.TodayRequest
import com.pilllog.app.data.Event
import com.pilllog.app.data.EventMark
import com.pilllog.app.data.DayEntry
import com.pilllog.app.data.Form
import com.pilllog.app.data.MarkKind
import com.pilllog.app.data.PillRepository
import com.pilllog.app.data.localDateTime
import com.pilllog.app.ui.formLabel
import com.pilllog.app.ui.localTime
import com.pilllog.app.ui.progressSegments
import com.pilllog.app.ui.stockAmount
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import java.security.MessageDigest
import kotlin.math.sqrt
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Base64

// Family-name spans survive RemoteViews parceling and allow mixed fonts in the next intake row.
private fun String.widgetFont(paper: Boolean, family: String = "serif"): CharSequence {
    if (!paper || isEmpty()) return this
    return SpannableString(this).apply {
        setSpan(TypefaceSpan(family), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }
}

private const val MAX_INTAKES = 3
private const val LARGE_HEIGHT = 240
private const val CONFIRM = "com.pilllog.app.WIDGET_CONFIRM"
private const val UNDO = "com.pilllog.app.WIDGET_UNDO"
private const val CONFIRMATION_REFRESH = "com.pilllog.app.WIDGET_TAKEN_REFRESH"
private const val CONFIRMATION_ALARM_REQUEST = 4711

// A cached button must never apply to the next event or to a changed quantity.
// Keep medication details out of the PendingIntent URI.
private fun digest(value: String): String = Base64.getUrlEncoder().withoutPadding().encodeToString(
    MessageDigest.getInstance("SHA-256").digest(value.toByteArray()),
)

internal fun Event.widgetToken() = digest(Json.encodeToString(this))
internal fun EventMark.undoToken() = digest(Json.encodeToString(this))

internal data class WidgetProgress(val taken: Int, val skipped: Int, val total: Int)

internal fun widgetProgress(rows: List<DayEntry>) = WidgetProgress(
    rows.count { it.mark?.kind == MarkKind.TAKEN },
    rows.count { it.mark?.kind == MarkKind.SKIPPED },
    rows.size,
)

// A small, density-independent strip keeps even responsive RemoteViews well below host limits.
private fun WidgetProgress.strip(widthDp: Int, color: Int): Bitmap {
    val count = progressSegments(total)
    val progress = taken.toFloat() / total * count
    val strip = createBitmap((widthDp.coerceIn(130, 660) - 32) * 2, 12)
    val canvas = Canvas(strip)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
    val gap = minOf(8f, strip.width / (count * 3f))
    val step = (strip.width + gap) / count
    repeat(count) { i ->
        val left = i * step
        val right = left + step - gap
        val fraction = (progress - i).coerceIn(0f, 1f)
        paint.alpha = if (fraction == 1f) 255 else 46
        canvas.drawRoundRect(left, 0f, right, 12f, 6f, 6f, paint)
        if (fraction > 0f && fraction < 1f) {
            canvas.withClip(left, 0f, left + fraction * (right - left), 12f) {
                paint.alpha = 255
                drawRoundRect(left, 0f, right, 12f, 6f, 6f, paint)
            }
        }
    }
    return strip
}

internal suspend fun PillRepository.confirmWidgetIntake(token: String, lockEnabled: () -> Boolean?): EventMark? =
    database.withTransaction {
        val event = upcomingIntakes(MAX_INTAKES).firstOrNull { it.widgetToken() == token }
            ?: return@withTransaction null
        if (lockEnabled() != false) return@withTransaction null
        // The button is an explicit tap for today's intake, like Today.
        if (markEvents(listOf(event), MarkKind.TAKEN, allowEarlyToday = true).isEmpty()) null else dao.mark(event.id)
    }

internal suspend fun PillRepository.undoWidgetIntake(
    taken: WidgetTakenConfirmation, token: String, now: () -> Long = System::currentTimeMillis,
    lockEnabled: () -> Boolean?,
): Boolean = database.withTransaction {
    if (token.isEmpty() || token != taken.undoToken) return@withTransaction false
    val mark = dao.mark(taken.eventId) ?: return@withTransaction false
    // A later re-mark has the same event id. Match the entire persisted mark, including its debit.
    if (mark.kind != MarkKind.TAKEN || mark.undoToken() != token || mark.recordedAt != taken.markedAtMillis ||
        !taken.isFresh(now()) || lockEnabled() != false) return@withTransaction false
    // undo returns delivery ids for reconciliation, not the deleted marks.
    undo(listOf(mark.id))
    true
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
        else if (intent.action == UNDO) updateAsync(context, intent.data?.lastPathSegment, undo = true)
        else if (intent.action == CONFIRMATION_REFRESH) updateAsync(context, null)
        else super.onReceive(context, intent)
    }

    private fun updateAsync(context: Context, token: String?, undo: Boolean = false) {
        val app = context.applicationContext as PillLogApplication
        val result = goAsync()
        app.background.launch {
            try {
                var changed = false
                if (token != null && !app.lockEnabled()) mutex.withLock {
                    val previous = app.widgetSettings.first().lastTaken
                    if (undo && previous != null) {
                        changed = app.repository.undoWidgetIntake(previous, token) { app.appLock.enabled.value }
                        if (changed) app.setWidgetTakenConfirmation(null, token)
                    } else if (!undo && previous?.isFresh(System.currentTimeMillis()) != true) {
                        val mark = app.repository.confirmWidgetIntake(token) { app.appLock.enabled.value }
                        if (mark != null) {
                            changed = true
                            app.setWidgetTakenConfirmation(WidgetTakenConfirmation(
                                mark.event.name, amountText(app, mark.event), mark.plannedAt,
                                mark.recordedAt, mark.id, mark.undoToken(),
                            ))
                            scheduleTakenRefresh(app)
                            if (app.appLock.enabled.value == false) showTakenToast(app, mark.event)
                        }
                    }
                }
                refresh(app)
                if (changed) app.reminders.refresh()
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                // Retry on the next update without logging any event details.
            } finally {
                result.finish()
            }
        }
    }

    private fun scheduleTakenRefresh(app: PillLogApplication) {
        // Primary path: revert as soon as the confirmation window ends.
        app.background.launch {
            delay(WIDGET_TAKEN_WINDOW_MS)
            refresh(app)
        }
        // Backstop if the process is killed before the delayed refresh runs.
        try {
            val alarm = app.getSystemService(AlarmManager::class.java) ?: return
            val pending = PendingIntent.getBroadcast(
                app, CONFIRMATION_ALARM_REQUEST,
                Intent(app, IntakeWidget::class.java).setAction(CONFIRMATION_REFRESH),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            alarm.set(
                AlarmManager.RTC_WAKEUP,
                System.currentTimeMillis() + WIDGET_TAKEN_WINDOW_MS + 1_000L,
                pending,
            )
        } catch (_: Exception) {
            // The delayed refresh above is the primary path.
        }
    }

    private suspend fun showTakenToast(app: PillLogApplication, event: Event) {
        withContext(Dispatchers.Main) {
            try {
                val locale = app.resources.configuration.locales[0]
                val time = localTime(app, event.dateTime.toLocalTime(), locale)
                val text = app.getString(R.string.widget_taken_confirmation, event.name, time)
                Toast.makeText(app, text, Toast.LENGTH_SHORT).show()
            } catch (_: Exception) {
                // The on-widget confirmation still shows the result.
            }
        }
    }

    companion object {
        private val mutex = Mutex()

        fun observe(app: PillLogApplication) {
            app.background.launch {
                val changes = app.repository.database.invalidationTracker
                    .createFlow("Medication", "Schedule", "EventMark", emitInitialState = true)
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
                    val locked = app.lockEnabled()
                    val now = System.currentTimeMillis()
                    val taken = settings.lastTaken
                    val confirmation = taken?.takeIf {
                        it.isFresh(now) && app.repository.dao.mark(it.eventId)?.undoToken() == it.undoToken
                    }
                    if (taken != null && confirmation == null) app.setWidgetTakenConfirmation(null, taken.undoToken)
                    val sizes = ids.associateWith { id ->
                        val options = manager.getAppWidgetOptions(id)
                        // The maximum may be the landscape bound rather than the current width.
                        val height = maxOf(
                            options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 110),
                            options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 0),
                        )
                        val width = maxOf(
                            options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 180),
                            options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, 0),
                        )
                        width to height
                    }
                    val (events, progress) = app.repository.database.withTransaction {
                        val events = app.repository.upcomingIntakes(if (ids.isEmpty() || locked) 1 else MAX_INTAKES)
                        val progress = if (!locked && sizes.values.any { it.second >= LARGE_HEIGHT })
                            widgetProgress(app.repository.dayEntries(localDateTime(now).toLocalDate().toEpochDay()))
                        else null
                        events to progress
                    }
                    for ((id, size) in sizes) {
                        val (width, height) = size
                        val options = manager.getAppWidgetOptions(id)
                        val exact = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH) == width &&
                            options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT) == height &&
                            width <= app.resources.configuration.screenWidthDp
                        val content = responsiveViews(width, height, exact) { w, h ->
                            views(app, events, locked, now, settings, h, w, confirmation, progress)
                        }
                        manager.updateAppWidget(id, content)
                    }
                    for (id in compactIds) {
                        val options = manager.getAppWidgetOptions(id)
                        val minWidth = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 180)
                        val width = if (Build.VERSION.SDK_INT >= 31)
                            options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, minWidth) else minWidth
                        manager.updateAppWidget(id, responsiveViews(width, 56) { w, _ ->
                            compactViews(app, events.firstOrNull(), locked, now, settings, confirmation, w)
                        })
                    }
                }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                // A widget host failure must not prevent reminder delivery.
            }
        }

        // Launcher3 can advertise 749dp for both a 224dp and a 385dp card.
        // Let the host select by measured bounds. Keep the map below Android's 16-layout limit.
        private fun responsiveViews(
            width: Int, height: Int, exact: Boolean = false, render: (Int, Int) -> RemoteViews,
        ): RemoteViews {
            if (Build.VERSION.SDK_INT < 31 || exact) return render(width, height)
            val widths = if (height == 56) listOf(180, 215, 270, 315, 360) else listOf(130, 180, 240, 300, 360)
            val heights = if (height == 56) listOf(56) else listOf(110, 150, LARGE_HEIGHT)
            val layouts = mutableMapOf<SizeF, RemoteViews>()
            for (w in widths) for (h in heights) {
                if ((w <= width || w == widths.first()) && (h <= height || h == heights.first())) {
                    layouts[SizeF(w.toFloat(), h.toFloat())] = render(w, h)
                }
            }
            return if (layouts.size == 1) layouts.values.first() else RemoteViews(layouts)
        }

        internal fun widgetSizeScale(heightDp: Int, widthDp: Int): Float {
            return sqrt(minOf(heightDp / 110f, widthDp / 180f).coerceIn(1f, 4f))
        }

        internal fun views(
            context: Context, events: List<Event>, locked: Boolean, now: Long, settings: WidgetSettings = WidgetSettings(),
            heightDp: Int = 110, widthDp: Int = 180, confirmation: WidgetTakenConfirmation? = null,
            progress: WidgetProgress? = null, preview: Boolean = false,
        ): RemoteViews {
            val palette = settings.palette(context)
            val open = if (preview) null else openToday(context)
            val event = events.firstOrNull()
            val taken = confirmation?.takeIf { !locked && it.isFresh(now) }
            val large = !locked && heightDp >= LARGE_HEIGHT
            val summary = progress?.takeIf { large && it.total > 0 }
            return RemoteViews(context.packageName, R.layout.intake_widget).apply {
                configureRoot(open, palette)
                val index = if (taken == null) 1 else 0
                val next = if (locked) null else events.getOrNull(index)
                val following = if (large) events.getOrNull(index + 1) else null
                val followingText = following?.let { nextLabel(context, it, now, palette.paper) }
                val nextText = next?.let { nextLabel(context, it, now, palette.paper, prefixed = true) }
                setTextViewText(R.id.widget_following, followingText ?: "")
                setTextColor(R.id.widget_following, palette.secondaryText)
                setViewVisibility(R.id.widget_following, if (following == null) View.GONE else View.VISIBLE)
                val progressLabel = summary?.let {
                    context.getString(R.string.widget_progress, it.taken, it.total) +
                        if (it.skipped > 0) " · " + context.getString(R.string.widget_skipped, it.skipped) else ""
                }.orEmpty()
                setViewVisibility(R.id.widget_progress_group, if (summary == null) View.GONE else View.VISIBLE)
                setTextViewText(R.id.widget_progress_label, progressLabel)
                setTextColor(R.id.widget_progress_label, palette.secondaryText)
                if (summary == null) setImageViewResource(R.id.widget_progress_bar, 0)
                else setImageViewBitmap(R.id.widget_progress_bar, summary.strip(widthDp, palette.primary))
                setTextViewText(R.id.widget_next, nextText ?: "")
                setTextColor(R.id.widget_next, palette.secondaryText)
                setViewVisibility(R.id.widget_forest, if (palette.paper) View.GONE else View.VISIBLE)
                setInt(R.id.widget_forest, "setColorFilter", palette.primary)
                setInt(R.id.widget_forest, "setImageAlpha", Color.alpha(palette.background))
                setInt(R.id.widget_rule, "setBackgroundColor", palette.rule)
                setViewVisibility(R.id.widget_rule, if (next == null) View.GONE else View.VISIBLE)
                setViewVisibility(R.id.widget_next, if (next == null) View.GONE else View.VISIBLE)
                setViewVisibility(R.id.widget_header, if (event == null && taken == null) View.GONE else View.VISIBLE)
                setViewVisibility(R.id.widget_details, if (locked && event != null) View.GONE else View.VISIBLE)
                val labels = if (taken != null) {
                    bindTaken(context, taken, event, locked, now, palette)
                } else if (event != null) {
                    bindEvent(context, event, locked, now, palette, open, compact = false)
                } else {
                    setTextViewText(R.id.widget_day, "")
                    setTextViewText(R.id.widget_time, "")
                    setTextViewText(R.id.widget_name, context.getString(R.string.widget_empty).widgetFont(palette.paper))
                    setTextColor(R.id.widget_name, palette.text)
                    setTextViewText(R.id.widget_amount, "")
                    setViewVisibility(R.id.widget_amount, View.GONE)
                    setViewVisibility(R.id.widget_action, View.GONE)
                    setContentDescription(R.id.widget_root, context.getString(R.string.widget_empty_description))
                    Labels("", "", "", "")
                }
                applyTextScale(context, settings, heightDp, widthDp, labels, nextText, followingText, progressLabel)
                setInt(R.id.widget_name, "setMaxLines", if (event == null && taken == null) 2 else 1)
            }
        }

        internal fun compactViews(
            context: Context, event: Event?, locked: Boolean, now: Long, settings: WidgetSettings = WidgetSettings(),
            confirmation: WidgetTakenConfirmation? = null, widthDp: Int = 320,
        ): RemoteViews {
            val palette = settings.palette(context)
            val open = openToday(context)
            val taken = confirmation?.takeIf { !locked && it.isFresh(now) }
            return RemoteViews(context.packageName, R.layout.intake_widget_compact).apply {
                configureRoot(open, palette)
                val labels = if (taken != null) {
                    bindTaken(context, taken, event, locked, now, palette, compact = true)
                } else if (event != null) {
                    bindEvent(context, event, locked, now, palette, open, compact = true)
                } else {
                    setTextColor(R.id.widget_time, palette.primary)
                    setTextColor(R.id.widget_name, palette.text)
                    setTextViewText(R.id.widget_time, context.getString(R.string.app_name))
                    setTextViewText(R.id.widget_name, context.getString(R.string.widget_empty).widgetFont(palette.paper))
                    setTextViewText(R.id.widget_amount, "")
                    setViewVisibility(R.id.widget_amount, View.GONE)
                    setContentDescription(R.id.widget_root, context.getString(R.string.widget_empty_description))
                    setViewVisibility(R.id.widget_action, View.GONE)
                    setOnClickPendingIntent(R.id.widget_action, open)
                    setContentDescription(R.id.widget_action, context.getString(R.string.widget_open_today))
                    Labels("", context.getString(R.string.app_name), "", "")
                }
                applyCompactScale(context, settings, widthDp, labels)
                setInt(R.id.widget_name, "setMaxLines", if (event == null && taken == null) 2 else 1)
            }
        }

        private fun openToday(context: Context) =
            PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java)
                .setAction(TodayRequest.TODAY.action)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE)

        private fun WidgetSettings.palette(context: Context): WidgetPalette {
            val night = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
            return widgetPalette(style, night == Configuration.UI_MODE_NIGHT_YES, opacityPercent, readability, displayStyle)
        }

        private val WidgetPalette.accentDrawable: Int
            get() = when {
                paper -> if (dark) R.drawable.widget_paper_action_dark else R.drawable.widget_paper_action
                dark -> R.drawable.widget_action_background_dark
                else -> R.drawable.widget_action_background
            }

        private fun RemoteViews.applyCompactScale(context: Context, settings: WidgetSettings, widthDp: Int, labels: Labels) {
            val width = widthDp.coerceIn(180, context.resources.configuration.screenWidthDp.coerceAtLeast(180))
            val iconOnly = width < 290 || context.resources.configuration.fontScale > 1.3f
            val scale = settings.textSize.scale * context.resources.configuration.fontScale
            val base = minOf(15f * scale, width / 13f, 18f)
            fun size(id: Int, dp: Float) = setTextViewTextSize(id, TypedValue.COMPLEX_UNIT_DIP, dp)
            val paint = Paint().apply { typeface = Typeface.DEFAULT_BOLD; textSize = 100f }
            if (settings.paper) paint.typeface = Typeface.create("monospace", Typeface.BOLD)
            val longest = labels.time.lines().maxOf { paint.measureText(it) / 100f }.coerceAtLeast(1f)
            val clock = minOf(base, width * 0.25f / longest)
            size(R.id.widget_time, clock)
            size(R.id.widget_name, base)
            val undoSize = minOf(base, width / 19f)
            if (settings.paper) paint.typeface = Typeface.create("serif", Typeface.BOLD)
            val actionWidth = when {
                labels.action.isEmpty() -> maxOf(48f, paint.measureText(context.getString(R.string.undo)) * undoSize / 100 + 10)
                iconOnly -> 48f
                else -> maxOf(48f, paint.measureText(labels.action) * base * 0.009f + 16)
            }
            if (settings.paper) paint.typeface = Typeface.DEFAULT_BOLD
            val available = (width - actionWidth - longest * clock - 30).coerceAtLeast(25f)
            size(R.id.widget_amount, minOf(base * 0.86f, available / (paint.measureText(labels.amount) / 100).coerceAtLeast(1f)))
            size(R.id.widget_undo, undoSize)
            if (iconOnly && labels.action.isNotEmpty()) {
                setTextViewText(R.id.widget_action, if (labels.action == context.getString(R.string.widget_take)) "✓" else "→")
            }
            size(R.id.widget_action, if (iconOnly) 22f else base * 0.9f)
        }

        private data class Labels(val day: String, val time: String, val amount: String, val action: String)

        private fun RemoteViews.applyTextScale(
            context: Context, settings: WidgetSettings, heightDp: Int, widthDp: Int,
            labels: Labels, nextText: CharSequence?, followingText: CharSequence?, progressLabel: String,
        ) {
            val resources = context.resources
            val metrics = resources.displayMetrics
            // Some hosts report the landscape maximum even on a portrait home screen.
            val screen = resources.configuration.screenWidthDp
            val width = (if (widthDp > screen) screen * 9 / 10 else widthDp).coerceAtLeast(130)
            val scale = widgetSizeScale(heightDp, width) * settings.textSize.scale
            fun requested(sp: Float) =
                TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, sp * scale, metrics) / metrics.density
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = Typeface.DEFAULT_BOLD
                textSize = 100f
            }
            fun units(text: String) = (paint.measureText(text) / 100f).coerceAtLeast(1f)
            fun size(id: Int, dp: Float) = setTextViewTextSize(id, TypedValue.COMPLEX_UNIT_DIP, dp)

            // Mirror the XML weights. Reserve a 48dp tap target before distributing spare height.
            val remaining = heightDp - 61 - if (progressLabel.isEmpty()) 0 else 44
            val spare = remaining.coerceAtLeast(49) / if (followingText == null) 1f else 1.34f
            val line = (paint.fontSpacing / 100f).coerceAtLeast(1.22f)
            val header = 48f + spare * 0.17f
            val content = width - 20f
            // Fit the name first. Keep the size choices distinct even when the
            // system font already fills the row, then scale secondary text from it.
            val fit = minOf((spare * 0.49f - 2) / line, content / 8)
            val name = minOf(requested(25f), fit * (0.52f + 0.4f * settings.textSize.scale))
            val empty = labels.time.isEmpty()
            size(R.id.widget_name, if (empty) minOf(name, content / 10, 26f) else name)
            size(R.id.widget_amount, minOf(name * 0.62f, (content * 0.6f - 14) / units(labels.amount)))

            // The header reserves 49dp for the button and 57dp for the clock at 130dp.
            val extra = content - 110f
            val buttonWidth = 49f + extra * if (labels.action.isEmpty()) 40f / 105f else .35f
            val clockWidth = content - 4f - buttonWidth
            val stacked = width < 180
            setViewVisibility(R.id.widget_day, if (stacked) View.GONE else View.VISIBLE)
            setInt(R.id.widget_time, "setMaxLines", if (stacked) 2 else 1)
            if (stacked && !empty) {
                val clock = context.getString(R.string.widget_date_time, labels.day, labels.time)
                setTextViewText(R.id.widget_time, clock.widgetFont(settings.paper, "monospace"))
            }
            val horizontal = when {
                stacked -> 2
                settings.paper -> 4
                else -> 8
            }
            val padding = (horizontal * metrics.density + .5f).toInt()
            val vertical = (4 * metrics.density + .5f).toInt()
            setViewPadding(R.id.widget_time, padding, vertical, padding, vertical)
            val dayUnits = units(labels.day)
            // Leave room for the wider fixed-width clock, including AM/PM.
            val dayScale = if (settings.paper) 0.7f else 0.82f
            if (settings.paper) paint.typeface = Typeface.create("monospace", Typeface.BOLD)
            val time = if (stacked) minOf(name * .9f, (header - 10) / (2 * line),
                (clockWidth - 14) / maxOf(units(labels.day), units(labels.time)))
            else minOf(name * 0.76f, (header - 10) / line,
                (clockWidth - 10 - 2 * horizontal) / (units(labels.time) + dayScale * dayUnits))
            size(R.id.widget_time, time)
            size(R.id.widget_day, time * dayScale)
            if (settings.paper) paint.typeface = Typeface.create("serif", Typeface.BOLD)
            size(R.id.widget_undo, minOf(name * 0.7f, (buttonWidth - 5) / units(context.getString(R.string.undo))))
            val actionLabel = if (width >= 260 && labels.action == context.getString(R.string.widget_take))
                "✓ ${labels.action}" else labels.action
            setTextViewText(R.id.widget_action, actionLabel.widgetFont(settings.paper))
            val action = minOf(name * 0.58f, (header - 26) / line,
                (buttonWidth - 8) / units(actionLabel))

            paint.typeface = Typeface.DEFAULT
            // Reserve room for the localized date/time and the start of the following name.
            val prefix = maxOf(units(nextText?.toString().orEmpty().substringBefore(" · ")),
                units(followingText?.toString().orEmpty().substringBefore(" · ")))
            val next = minOf(name * 0.62f, (spare * 0.34f - 2) / line,
                (content - 4) / (prefix + 2.5f))
            size(R.id.widget_next, next)
            size(R.id.widget_following, next)
            size(R.id.widget_progress_label, minOf(name * 0.54f, 20f, (content - 16) / units(progressLabel)))
            size(R.id.widget_action, minOf(action, next))
        }

        private fun RemoteViews.configureRoot(open: PendingIntent?, palette: WidgetPalette) {
            setOnClickPendingIntent(R.id.widget_root, open)
            // Tint only the image layer so the opacity slider never fades controls.
            setImageViewResource(R.id.widget_background,
                if (palette.paper) R.drawable.widget_paper_card else R.drawable.widget_background)
            setInt(R.id.widget_background, "setColorFilter", palette.background or Color.BLACK)
            setViewVisibility(R.id.widget_outline, if (palette.paper) View.VISIBLE else View.GONE)
            if (palette.paper) {
                setInt(R.id.widget_outline, "setColorFilter", palette.rule or Color.BLACK)
                setInt(R.id.widget_outline, "setImageAlpha", Color.alpha(palette.rule) * Color.alpha(palette.background) / 255)
            }
            fun tint(id: Int, shape: Int, color: Int) {
                if (Build.VERSION.SDK_INT >= 31) {
                    setInt(id, "setBackgroundResource", shape)
                    setColorStateList(id, "setBackgroundTintList", ColorStateList.valueOf(color))
                } else if (palette.mode == Readability.NORMAL) {
                    setInt(id, "setBackgroundResource", shape)
                } else {
                    // Older RemoteViews cannot tint a background drawable.
                    setInt(id, "setBackgroundColor", color)
                }
            }
            if (palette.paper) {
                val card = if (palette.dark) R.drawable.widget_paper_card_dark else R.drawable.widget_paper_card
                tint(R.id.widget_time, card, palette.timeBackground)
                tint(R.id.widget_amount, card, palette.amountBackground)
            } else {
                tint(R.id.widget_time, if (palette.dark) R.drawable.widget_time_dark else R.drawable.widget_time,
                    palette.timeBackground)
                tint(R.id.widget_amount,
                    if (palette.dark) R.drawable.widget_amount_background_dark else R.drawable.widget_amount_background,
                    palette.amountBackground)
            }
            tint(R.id.widget_action, palette.accentDrawable, palette.primary)
            tint(R.id.widget_undo, palette.accentDrawable, palette.primary)
            setViewVisibility(R.id.widget_undo, View.GONE)
            setOnClickPendingIntent(R.id.widget_undo, null)
            setContentDescription(R.id.widget_action, "")
            setOnClickPendingIntent(R.id.widget_action, null)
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

        private fun amountText(context: Context, event: Event): String {
            val value = context.resources.stockAmount(event.form, event.quantity)
            return when (event.form) {
                Form.SPRAY, Form.INJECTION, Form.OTHER -> context.getString(
                    R.string.widget_form_amount, context.getString(formLabel(event.form)), value)
                else -> value
            }
        }

        // "Next" names the intake as well as its time, so a same-time
        // following intake is distinguishable from the one shown above.
        private fun nextLabel(
            context: Context, event: Event, now: Long, paper: Boolean = false, prefixed: Boolean = false,
        ): CharSequence {
            val locale = context.resources.configuration.locales[0]
            val today = localDateTime(now).toLocalDate()
            val time = localTime(context, event.dateTime.toLocalTime(), locale)
            val date = event.dateTime.toLocalDate()
            val label = "${dayLabel(context, date, today)} $time · ${event.name}"
            val text = if (prefixed) context.getString(R.string.widget_next, label) else label
            if (!paper) return text
            return SpannableString(text).apply {
                val clock = text.indexOf(time)
                setSpan(TypefaceSpan("monospace"), clock, clock + time.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                setSpan(TypefaceSpan("serif"), length - event.name.length, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        }

        private fun RemoteViews.bindTaken(
            context: Context, taken: WidgetTakenConfirmation, next: Event?, locked: Boolean,
            now: Long, palette: WidgetPalette, compact: Boolean = false,
        ): Labels {
            val locale = context.resources.configuration.locales[0]
            val time = localTime(context, localDateTime(taken.scheduledAtMillis).toLocalTime(), locale)
            if (!compact) {
                setTextViewText(R.id.widget_day, context.getString(R.string.widget_taken_done))
                setTextColor(R.id.widget_day, palette.secondaryText)
                setTextViewText(R.id.widget_time, time.widgetFont(palette.paper, "monospace"))
            } else {
                setTextViewText(R.id.widget_time, context.getString(R.string.widget_taken_done))
            }
            setTextViewText(R.id.widget_name, taken.name.widgetFont(palette.paper))
            setTextViewText(R.id.widget_amount, taken.amount)
            setViewVisibility(R.id.widget_amount, if (taken.amount.isEmpty()) View.GONE else View.VISIBLE)
            setTextColor(R.id.widget_time, palette.primary)
            setTextColor(R.id.widget_name, palette.text)
            setTextColor(R.id.widget_amount, if (compact) palette.text else palette.primary)
            val description = context.getString(R.string.widget_taken_confirmation, taken.name, time) +
                if (next != null && !locked) " " + context.getString(
                    R.string.widget_next, nextLabel(context, next, now)) else ""
            setContentDescription(R.id.widget_root, description)
            // No action for a few seconds: a stray second tap must not
            // mark the following intake right after this one.
            setViewVisibility(R.id.widget_action, View.GONE)
            setOnClickPendingIntent(R.id.widget_action, null)
            if (taken.undoToken.isNotEmpty()) {
                setTextViewText(R.id.widget_undo, context.getString(R.string.undo).widgetFont(palette.paper))
                setTextColor(R.id.widget_undo, palette.onPrimary)
                setViewVisibility(R.id.widget_undo, View.VISIBLE)
                setOnClickPendingIntent(R.id.widget_undo, PendingIntent.getBroadcast(context, 0,
                    Intent(context, IntakeWidget::class.java).setAction(UNDO)
                        .setData("pilllog://widget/${taken.undoToken}".toUri()), PendingIntent.FLAG_IMMUTABLE))
            }
            val done = context.getString(R.string.widget_taken_done)
            return Labels(done, if (compact) done else time, taken.amount, "")
        }

        private fun RemoteViews.bindEvent(
            context: Context, event: Event, locked: Boolean, now: Long, palette: WidgetPalette,
            open: PendingIntent?, compact: Boolean,
        ): Labels {
            val locale = context.resources.configuration.locales[0]
            val time = localTime(context, event.dateTime.toLocalTime(), locale)
            val today = localDateTime(now).toLocalDate()
            val date = event.dateTime.toLocalDate()
            val day = dayLabel(context, date, today)
            val whenText = context.getString(R.string.widget_date_time, day, time)
            val name = if (locked) "" else event.name
            val amount = if (locked) "" else amountText(context, event)
            if (!compact) {
                setTextViewText(R.id.widget_day, day)
                setTextColor(R.id.widget_day, palette.secondaryText)
            }
            val clock = if (compact && date != today) whenText else time
            setTextViewText(R.id.widget_time, clock.widgetFont(palette.paper, "monospace"))
            setTextViewText(R.id.widget_name, name.widgetFont(palette.paper))
            setTextViewText(R.id.widget_amount, amount)
            setViewVisibility(R.id.widget_amount, if (locked) View.GONE else View.VISIBLE)
            setTextColor(R.id.widget_time, palette.primary)
            setTextColor(R.id.widget_name, palette.text)
            setTextColor(R.id.widget_amount, if (compact) palette.text else palette.primary)
            setContentDescription(R.id.widget_root,
                if (locked) context.getString(R.string.widget_locked_description, whenText)
                else context.getString(R.string.widget_description, whenText, name, amount))

            val confirm = !locked && date == today
            setTextColor(R.id.widget_action, palette.onPrimary)
            val action = context.getString(if (confirm) R.string.widget_take else R.string.widget_open_short)
            setViewVisibility(R.id.widget_action, View.VISIBLE)
            if (compact) setTextViewText(R.id.widget_action, action.widgetFont(palette.paper))
            if (confirm) {
                setContentDescription(R.id.widget_action, context.getString(R.string.confirm_named, name))
                if (open != null) setOnClickPendingIntent(R.id.widget_action, PendingIntent.getBroadcast(context, 0,
                    Intent(context, if (compact) IntakeWidgetCompact::class.java else IntakeWidget::class.java)
                        .setAction(CONFIRM).setData("pilllog://widget/${event.widgetToken()}".toUri()),
                    PendingIntent.FLAG_IMMUTABLE))
            } else {
                setContentDescription(R.id.widget_action, context.getString(R.string.widget_open))
                setOnClickPendingIntent(R.id.widget_action, open)
            }
            return Labels(day, clock, amount, action)
        }
    }
}
