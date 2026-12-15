package com.pilllog.app

import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.Parcel
import android.text.Spanned
import android.text.style.TypefaceSpan
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.RemoteViews
import android.widget.TextView
import androidx.core.graphics.createBitmap
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.pilllog.app.data.Event
import com.pilllog.app.data.Form
import com.pilllog.app.ui.stockAmount
import com.pilllog.app.widget.IntakeWidget
import com.pilllog.app.widget.WIDGET_TAKEN_WINDOW_MS
import com.pilllog.app.widget.WidgetSettings
import com.pilllog.app.widget.WidgetProgress
import com.pilllog.app.widget.WidgetTakenConfirmation
import com.pilllog.app.widget.WidgetStyle
import com.pilllog.app.widget.WidgetTextSize
import com.pilllog.app.widget.widgetPalette
import com.pilllog.app.widget.withDisplaySettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.produceIn
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.time.LocalDate
import java.util.UUID
import kotlin.math.roundToInt

@RunWith(AndroidJUnit4::class)
class IntakeWidgetTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
        .createConfigurationContext(Configuration().apply { fontScale = 1f })
    private val due = Event("a", "Fictional A", Form.TABLET, 0, "", 125_000,
        LocalDate.of(2026, 11, 29).toEpochDay(), 480)
    private val now = due.timestamp()
    private val tomorrow = due.copy(day = due.day + 1, name = "Fictional B")
    private val events = listOf(due, tomorrow, tomorrow.copy(day = due.day + 2))

    private val View.name get() = findViewById<TextView>(R.id.widget_name).text.toString()
    private val View.amount get() = findViewById<TextView>(R.id.widget_amount).text.toString()
    private val View.action get() = findViewById<View>(R.id.widget_action)
    private val View.actionText get() = findViewById<Button>(R.id.widget_action).text.toString()

    @Test fun nearestShowsTakeButtonForTodayAndClearsWhenLocked() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val root = IntakeWidget.views(context, events, false, now, heightDp = 240).apply(context, FrameLayout(context))
            assertTrue(root.hasOnClickListeners())
            assertEquals(due.name, root.name)
            assertEquals(context.resources.stockAmount(due.form, due.quantity), root.amount)
            assertEquals(context.getString(R.string.today), root.findViewById<TextView>(R.id.widget_day).text)
            assertEquals(View.VISIBLE, root.action.visibility)
            assertEquals(context.getString(R.string.widget_take), root.actionText)
            assertEquals(context.getString(R.string.confirm_named, due.name), root.action.contentDescription)
            val next = root.findViewById<TextView>(R.id.widget_next)
            assertEquals(View.VISIBLE, next.visibility)
            assertTrue(next.text.contains(context.getString(R.string.widget_tomorrow)))
            assertTrue(next.text.contains(tomorrow.name))

            val laterToday = due.copy(minute = due.minute + 120, name = "Fictional later")
            IntakeWidget.views(context, listOf(laterToday), false, now).reapply(context, root)
            assertEquals(laterToday.name, root.name)
            assertEquals(View.VISIBLE, root.action.visibility)
            assertEquals(context.getString(R.string.widget_take), root.actionText)

            IntakeWidget.views(context, listOf(tomorrow), false, now).reapply(context, root)
            assertEquals(View.VISIBLE, root.action.visibility)
            assertEquals(context.getString(R.string.widget_open_short), root.actionText)

            IntakeWidget.views(context, events, true, now).reapply(context, root)
            assertTrue(root.name.isEmpty())
            assertTrue(root.amount.isEmpty())
            assertEquals(View.VISIBLE, root.action.visibility)
            assertEquals(context.getString(R.string.widget_open_short), root.actionText)
            assertEquals(context.getString(R.string.widget_open), root.action.contentDescription)
            assertEquals(View.GONE, root.findViewById<TextView>(R.id.widget_next).visibility)
            assertFalse(root.contentDescription.contains(due.name))

            IntakeWidget.views(context, emptyList(), false, now).reapply(context, root)
            assertEquals(View.GONE, root.action.visibility)
            assertEquals(context.getString(R.string.widget_empty), root.name)
            assertEquals(context.getString(R.string.widget_empty_description), root.contentDescription)
        }
    }

    @Test fun compactReapplyClearsPreviousActionsAndDetails() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val root = IntakeWidget.compactViews(context, due, false, now).apply(context, FrameLayout(context))
            assertTrue(root.hasOnClickListeners())
            assertEquals(due.name, root.name)
            assertEquals(context.resources.stockAmount(due.form, due.quantity), root.amount)
            assertEquals(View.VISIBLE, root.action.visibility)
            assertEquals(context.getString(R.string.widget_take), root.actionText)
            assertEquals(context.getString(R.string.confirm_named, due.name), root.action.contentDescription)

            val settings = WidgetSettings(WidgetStyle.DARK, 40)
            IntakeWidget.compactViews(context, due, true, now, settings).reapply(context, root)
            assertEquals(102, root.findViewById<ImageView>(R.id.widget_background).imageAlpha)
            assertEquals(0xFF99E5C5.toInt(), root.findViewById<TextView>(R.id.widget_time).currentTextColor)
            assertFalse(root.contentDescription.contains(due.name))
            assertEquals(context.getString(R.string.widget_open_short), root.actionText)
            assertEquals(context.getString(R.string.widget_open), root.action.contentDescription)
            assertTrue(root.name.isEmpty())
            assertTrue(root.amount.isEmpty())

            IntakeWidget.compactViews(context, tomorrow, false, now).reapply(context, root)
            assertEquals(View.VISIBLE, root.action.visibility)
            assertEquals(context.getString(R.string.widget_open_short), root.actionText)
            assertTrue(root.findViewById<TextView>(R.id.widget_time).text.contains('\n'))
            assertEquals(tomorrow.name, root.name)
            assertEquals(View.VISIBLE, root.findViewById<TextView>(R.id.widget_amount).visibility)

            IntakeWidget.compactViews(context, due, false, now).reapply(context, root)
            IntakeWidget.compactViews(context, null, false, now).reapply(context, root)
            assertEquals(View.GONE, root.action.visibility)
            assertEquals(context.getString(R.string.widget_empty), root.name)
            assertTrue(root.amount.isEmpty())
            assertFalse(root.contentDescription.contains(due.name))
        }
    }

    @Test fun nearestFitsAtMinimumAndLargerSizes() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val root = IntakeWidget.views(context, events, false, now).apply(context, FrameLayout(context))
            fun dp(value: Int) = (value * context.resources.displayMetrics.density).roundToInt()
            val sizes = listOf(Triple(130, 110, 130), Triple(180, 110, 180), Triple(367, 157, 367), Triple(367, 240, 367),
                Triple(385, 295, 749))
            for (display in DisplayStyle.entries) for ((width, height, reported) in sizes) {
                for (language in listOf("ru", "en")) for (font in listOf(1f, 2f)) {
                    val config = context.createConfigurationContext(Configuration().apply {
                        fontScale = font
                        setLocale(java.util.Locale.forLanguageTag(language))
                    })
                    var previous = 0f
                    for (size in WidgetTextSize.entries) {
                        val short = font == 1f && size == WidgetTextSize.NORMAL
                        val sample = listOf(due.copy(name = if (short) "Luna" else due.name.repeat(10)), tomorrow, events.last())
                        IntakeWidget.views(config, sample, false, now,
                            WidgetSettings(textSize = size, displayStyle = display),
                            heightDp = height, widthDp = reported, progress = WidgetProgress(1, 1, 3)).reapply(config, root)
                        root.measure(View.MeasureSpec.makeMeasureSpec(dp(width), View.MeasureSpec.EXACTLY),
                            View.MeasureSpec.makeMeasureSpec(dp(height), View.MeasureSpec.EXACTLY))
                        root.layout(0, 0, dp(width), dp(height))
                        val name = root.findViewById<TextView>(R.id.widget_name)
                        val amount = root.findViewById<TextView>(R.id.widget_amount)
                        val next = root.findViewById<TextView>(R.id.widget_next)
                        val header = root.findViewById<View>(R.id.widget_header)
                        val details = root.findViewById<View>(R.id.widget_details)
                        val label = "$display $language $width x $height, $font, $size"
                        val time = root.findViewById<TextView>(R.id.widget_time)
                        val button = root.findViewById<Button>(R.id.widget_action)
                        assertTrue(label, time.textSize <= name.textSize * (if (width < 180) 0.9f else 0.8f))
                        if (width > 180) assertTrue(label, time.textSize >= name.textSize * 0.7f)
                        assertTrue(label, amount.textSize / name.textSize in 0.55f..0.65f)
                        assertTrue(label, button.textSize <= next.textSize && next.textSize < name.textSize)
                        assertTrue(label, root.action.height >= dp(48) && root.action.width >= dp(48))
                        assertTrue(label, name.width > 0 && name.right <= amount.left && amount.right <= details.width)
                        if (short) {
                            assertTrue(label, amount.left - name.left - name.layout.getLineWidth(0) <= dp(8))
                            assertTrue(label, kotlin.math.abs(details.left + details.right - root.width) <= 2)
                        }
                        assertTrue(label, header.bottom <= details.top && details.bottom <= next.top && next.bottom <= root.height)
                        val progress = root.findViewById<View>(R.id.widget_progress_group)
                        val following = root.findViewById<TextView>(R.id.widget_following)
                        if (height >= 240) {
                            val text = root.findViewById<TextView>(R.id.widget_progress_label)
                            assertEquals(label, View.VISIBLE, progress.visibility)
                            assertEquals(label, 0, text.layout.getEllipsisCount(0))
                            assertTrue(label, details.bottom <= progress.top && progress.bottom <= next.top)
                            assertEquals(label, View.VISIBLE, following.visibility)
                            assertTrue(label, next.bottom <= following.top && following.bottom <= root.height)
                            assertTrue(label, following.layout.height <= following.height)
                        } else {
                            assertEquals(label, View.GONE, progress.visibility)
                            assertEquals(label, View.GONE, following.visibility)
                        }
                        for (id in listOf(R.id.widget_day, R.id.widget_time, R.id.widget_action,
                            R.id.widget_name, R.id.widget_amount, R.id.widget_next)) {
                            val field = root.findViewById<TextView>(id)
                            val message = "$label ${context.resources.getResourceEntryName(id)}"
                            if (width < 180 && id == R.id.widget_day) {
                                assertEquals(message, View.GONE, field.visibility)
                                assertTrue(message, time.text.startsWith(config.getString(R.string.today)))
                                continue
                            }
                            assertEquals(message, View.VISIBLE, field.visibility)
                            assertEquals(message, if (width < 180 && field == time) 2 else 1, field.lineCount)
                            assertTrue(message, field.layout.height + field.paddingTop + field.paddingBottom <= field.height)
                            if (field != name && field != next) {
                                repeat(field.lineCount) { assertEquals(message, 0, field.layout.getEllipsisCount(it)) }
                                assertEquals(message, field.text.length, field.layout.getLineEnd(field.lineCount - 1))
                            }
                        }
                        assertTrue(label, name.textSize > previous)
                        previous = name.textSize
                    }
                }
            }
        }
    }

    @Test fun compactIconAndUndoHaveSeparateTargetsAtMinimumWidth() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val receipt = WidgetTakenConfirmation(due.name, "1", now, now, due.id, "sample")
            val config = context.createConfigurationContext(Configuration().apply { fontScale = 2f })
            fun measure(root: View) {
                fun exact(dp: Int) = View.MeasureSpec.makeMeasureSpec(
                    (dp * config.resources.displayMetrics.density).roundToInt(), View.MeasureSpec.EXACTLY)
                root.measure(exact(180), exact(56))
                root.layout(0, 0, root.measuredWidth, root.measuredHeight)
                assertTrue(root.findViewById<TextView>(R.id.widget_name).width > 0)
                assertTrue(root.findViewById<TextView>(R.id.widget_amount).width > 0)
            }
            val root = IntakeWidget.compactViews(config, due, false, now, widthDp = 180).apply(config, FrameLayout(config))
            measure(root)
            assertEquals("✓", root.actionText)
            assertEquals(config.getString(R.string.confirm_named, due.name), root.action.contentDescription)
            val left = root.action.left
            IntakeWidget.compactViews(config, tomorrow, false, now, confirmation = receipt, widthDp = 180).reapply(config, root)
            measure(root)
            val undo = root.findViewById<Button>(R.id.widget_undo)
            assertTrue(undo.visibility == View.VISIBLE && undo.right <= left)
            IntakeWidget.compactViews(config, due, true, now, confirmation = receipt, widthDp = 180).reapply(config, root)
            assertEquals(View.GONE, undo.visibility)
            assertEquals("→", root.actionText)
            assertTrue(root.name.isEmpty() && root.amount.isEmpty())
        }
    }

    @Test fun compactKeepsAllFourFieldsAtDefaultWidth() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val root = IntakeWidget.compactViews(context, due, false, now).apply(context, FrameLayout(context))
            fun exact(dp: Int) = View.MeasureSpec.makeMeasureSpec(
                (dp * context.resources.displayMetrics.density).roundToInt(), View.MeasureSpec.EXACTLY)
            root.measure(exact(250), exact(56))
            root.layout(0, 0, root.measuredWidth, root.measuredHeight)
            val fields = listOf(R.id.widget_time, R.id.widget_name, R.id.widget_amount, R.id.widget_action)
                .map { root.findViewById<View>(it) }
            assertTrue(fields.all { it.width > 0 && it.height > 0 })
            val (time, name, amount, action) = fields
            val details = name.parent as View
            assertTrue(time.right <= details.left && details.right <= action.left)
            assertTrue(name.bottom <= amount.top && amount.bottom <= details.height)
            assertTrue(action.height >= View.MeasureSpec.getSize(exact(48)))
        }
    }

    @Test fun textSizeScalesWidgetText() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            fun nameSize(size: WidgetTextSize, heightDp: Int = 110, widthDp: Int = 360): Float {
                val root = IntakeWidget.views(
                    context, events, false, now, WidgetSettings(textSize = size),
                    heightDp = heightDp, widthDp = widthDp,
                ).apply(context, FrameLayout(context))
                return root.findViewById<TextView>(R.id.widget_name).textSize
            }
            // At a large size the wider settings hit the fit caps, so
            // only the smaller settings stay strictly below them.
            assertTrue(nameSize(WidgetTextSize.NORMAL, heightDp = 400, widthDp = 400)
                > nameSize(WidgetTextSize.EXTRA_SMALL, heightDp = 400, widthDp = 400))
            assertTrue(nameSize(WidgetTextSize.SMALL, heightDp = 400, widthDp = 400)
                > nameSize(WidgetTextSize.EXTRA_SMALL, heightDp = 400, widthDp = 400))
            assertTrue(nameSize(WidgetTextSize.NORMAL, heightDp = 240, widthDp = 360)
                > nameSize(WidgetTextSize.NORMAL))
            assertTrue(IntakeWidget.widgetSizeScale(240, 360) > IntakeWidget.widgetSizeScale(110, 180))
            assertEquals(1f, IntakeWidget.widgetSizeScale(110, 180))
        }
    }

    @Test fun largeWidgetReapplyClearsProgressBothUpcomingNamesAndUndoWhenLocked() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val receipt = WidgetTakenConfirmation(due.name, "1", now, now, due.id, "sample")
            fun views(locked: Boolean) = IntakeWidget.views(context, events.drop(1), locked, now,
                heightDp = 295, widthDp = 749, confirmation = receipt, progress = WidgetProgress(1, 1, 4))
            val root = views(false).apply(context, FrameLayout(context))
            val undo = root.findViewById<Button>(R.id.widget_undo)
            val fields = listOf(R.id.widget_name, R.id.widget_amount, R.id.widget_progress_label,
                R.id.widget_next, R.id.widget_following).map { root.findViewById<TextView>(it) }
            assertTrue(fields.all { it.text.isNotEmpty() })
            assertEquals(View.VISIBLE, undo.visibility)
            assertSegments(root, 4, 1)
            views(true).reapply(context, root)
            assertEquals(View.GONE, undo.visibility)
            assertTrue(fields.all { it.text.isEmpty() })
            assertEquals(View.GONE, root.findViewById<View>(R.id.widget_progress_group).visibility)
            assertNull(root.findViewById<ImageView>(R.id.widget_progress_bar).drawable)
            assertTrue(events.none { root.contentDescription.contains(it.name) })
            assertEquals(context.getString(R.string.widget_open_short), root.actionText)
        }
    }

    @Test fun takenConfirmationReplacesTheIntakeAndHidesTheAction() {
        val taken = WidgetTakenConfirmation(
            due.name,
            context.resources.stockAmount(due.form, due.quantity),
            due.timestamp(),
            now,
        )
        assertTrue(taken.isFresh(now))
        assertFalse(taken.isFresh(now + WIDGET_TAKEN_WINDOW_MS))
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            // After marking, the upcoming list starts with the following intake.
            val root = IntakeWidget.views(
                context, events.drop(1), false, now, heightDp = 240, widthDp = 360, confirmation = taken,
            ).apply(context, FrameLayout(context))
            assertEquals(context.getString(R.string.widget_taken_done),
                root.findViewById<TextView>(R.id.widget_day).text)
            assertEquals(due.name, root.name)
            assertEquals(View.GONE, root.action.visibility)
            assertTrue(root.contentDescription.contains(due.name))
            val next = root.findViewById<TextView>(R.id.widget_next)
            assertEquals(View.VISIBLE, next.visibility)
            assertTrue(next.text.contains(tomorrow.name))

            IntakeWidget.views(
                context, events.drop(1), true, now, heightDp = 240, widthDp = 360, confirmation = taken,
            ).reapply(context, root)
            assertTrue(root.name.isEmpty())
            assertFalse(root.contentDescription.contains(due.name))
            assertEquals(context.getString(R.string.widget_open_short), root.actionText)

            val compact = IntakeWidget.compactViews(
                context, tomorrow, false, now, confirmation = taken,
            ).apply(context, FrameLayout(context))
            assertEquals(context.getString(R.string.widget_taken_done),
                compact.findViewById<TextView>(R.id.widget_time).text)
            assertEquals(due.name, compact.name)
            assertEquals(View.GONE, compact.action.visibility)
        }
    }

    private fun assertSegments(root: View, total: Int, filled: Int) {
        val bitmap = (root.findViewById<ImageView>(R.id.widget_progress_bar).drawable as BitmapDrawable).bitmap
        val segments = mutableListOf<Int>()
        var gap = true
        for (x in 0 until bitmap.width) {
            val alpha = Color.alpha(bitmap.getPixel(x, bitmap.height / 2))
            if (alpha > 0) {
                if (gap) segments.add(alpha)
                else segments[segments.lastIndex] = maxOf(segments.last(), alpha)
            }
            gap = alpha == 0
        }
        assertEquals(total, segments.size)
        assertEquals(filled, segments.count { it == 255 })
    }

    @Test fun progressSegmentsFollowIntakesUpToTwenty() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val root = IntakeWidget.views(context, events, false, now).apply(context, FrameLayout(context))
            for (total in listOf(1, 2, 3, 5, 20, 40)) {
                IntakeWidget.views(context, events, false, now, heightDp = 240, widthDp = 130,
                    progress = WidgetProgress(total / 2, 0, total)).reapply(context, root)
                assertSegments(root, minOf(total, 20), minOf(total, 20) / 2)
            }
        }
    }

    @Test fun narrowUndoKeepsItsTouchTargetAndTime() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val receipt = WidgetTakenConfirmation(due.name, "1", now, now, due.id, "sample")
            for (language in listOf("ru", "en")) {
                val config = context.createConfigurationContext(Configuration().apply {
                    fontScale = 2f
                    setLocale(java.util.Locale.forLanguageTag(language))
                })
                val root = IntakeWidget.views(config, events, false, now, widthDp = 130, confirmation = receipt)
                    .apply(config, FrameLayout(config))
                fun dp(value: Int) = (value * config.resources.displayMetrics.density).roundToInt()
                root.measure(View.MeasureSpec.makeMeasureSpec(dp(130), View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(dp(110), View.MeasureSpec.EXACTLY))
                root.layout(0, 0, dp(130), dp(110))
                val undo = root.findViewById<Button>(R.id.widget_undo)
                assertTrue(undo.width >= dp(48) && undo.height >= dp(48))
                assertEquals(0, undo.layout.getEllipsisCount(0))
                val time = root.findViewById<TextView>(R.id.widget_time)
                assertEquals(2, time.lineCount)
                repeat(2) { assertEquals(0, time.layout.getEllipsisCount(it)) }
            }
        }
    }

    @Test fun appliedBackgroundsFollowReadabilityForBothWidgets() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            fun center(drawable: Drawable): Int {
                val bitmap = createBitmap(160, 100)
                drawable.setBounds(0, 0, bitmap.width, bitmap.height)
                drawable.draw(Canvas(bitmap))
                return bitmap.getPixel(80, 50)
            }
            val receipt = WidgetTakenConfirmation(due.name, "1", now, now, due.id, "sample")
            for (compact in listOf(false, true)) {
                fun views(settings: WidgetSettings, taken: WidgetTakenConfirmation? = null) =
                    if (compact) IntakeWidget.compactViews(context, due, false, now, settings, taken)
                    else IntakeWidget.views(context, events, false, now, settings, confirmation = taken)
                val root = views(WidgetSettings()).apply(context, FrameLayout(context))
                val styles = listOf(WidgetStyle.LIGHT, WidgetStyle.DARK)
                for (style in styles) for (mode in Readability.entries) for (display in DisplayStyle.entries) {
                    val settings = WidgetSettings(style, readability = mode, displayStyle = display)
                    val palette = widgetPalette(style, false, 100, mode, display)
                    views(settings).reapply(context, root)
                    val label = "$compact $style $mode $display"
                    assertEquals(label, palette.background, center(root.findViewById<ImageView>(R.id.widget_background).drawable))
                    assertEquals(label, palette.timeBackground, center(root.findViewById<View>(R.id.widget_time).background))
                    assertEquals(label, palette.amountBackground, center(root.findViewById<View>(R.id.widget_amount).background))
                    assertEquals(label, palette.primary, center(root.action.background))
                    views(settings, receipt).reapply(context, root)
                    assertEquals(label, palette.primary, center(root.findViewById<View>(R.id.widget_undo).background))
                }
            }
        }
    }

    @Test fun appStyleChangesUpdateWidgetWithoutChangingItsOverrides() = runBlocking {
        val file = File(context.cacheDir, "${UUID.randomUUID()}.preferences_pb")
        val job = SupervisorJob()
        try {
            val scope = CoroutineScope(Dispatchers.IO + job)
            val settings = ReadabilitySettings(PreferenceDataStoreFactory.create(scope = scope) { file })
            val widget = WidgetSettings(WidgetStyle.DARK, 40, WidgetTextSize.LARGE)
            val updates = flowOf(widget).withDisplaySettings(settings).produceIn(scope)
            withTimeout(5_000) {
                assertEquals(widget, updates.receive())
                settings.setStyle(DisplayStyle.PAPER)
                assertEquals(widget.copy(displayStyle = DisplayStyle.PAPER), updates.receive())
                settings.save(Readability.SOFT)
                assertEquals(widget.copy(displayStyle = DisplayStyle.PAPER, readability = Readability.SOFT), updates.receive())
                settings.setStyle(DisplayStyle.FOREST)
                assertEquals(widget.copy(readability = Readability.SOFT), updates.receive())
            }
        } finally {
            job.cancelAndJoin()
            file.delete()
        }
    }

    @Test fun paperSurvivesParcelAndSwitchesBackOnTheSameHost() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val paper = WidgetSettings(displayStyle = DisplayStyle.PAPER, opacityPercent = 40)
            val receipt = WidgetTakenConfirmation(due.name, "1", now, now, due.id, "sample")
            for (compact in listOf(true, false)) {
                fun views(settings: WidgetSettings, taken: WidgetTakenConfirmation? = null) =
                    if (compact) IntakeWidget.compactViews(context, due, false, now, settings, taken)
                    else IntakeWidget.views(context, events, false, now, settings, 240, 360, taken, WidgetProgress(1, 0, 3))
                val root = views(WidgetSettings()).apply(context, FrameLayout(context))
                fun fonts(id: Int): List<String?> {
                    val text = root.findViewById<TextView>(id).text as? Spanned ?: return emptyList()
                    return text.getSpans(0, text.length, TypefaceSpan::class.java).map { it.family }
                }
                val parcel = Parcel.obtain()
                try {
                    views(paper).writeToParcel(parcel, 0)
                    parcel.setDataPosition(0)
                    RemoteViews.CREATOR.createFromParcel(parcel).reapply(context, root)
                } finally {
                    parcel.recycle()
                }
                assertEquals(listOf("serif"), fonts(R.id.widget_name))
                assertEquals(listOf("serif"), fonts(R.id.widget_action))
                assertEquals(listOf("monospace"), fonts(R.id.widget_time))
                assertEquals(102, root.findViewById<ImageView>(R.id.widget_background).imageAlpha)
                val outline = root.findViewById<ImageView>(R.id.widget_outline)
                assertEquals(32, outline.imageAlpha)
                val frame = createBitmap(100, 100)
                outline.drawable.setBounds(0, 0, 100, 100)
                outline.drawable.draw(Canvas(frame))
                assertEquals(Color.TRANSPARENT, frame.getPixel(50, 50))
                if (!compact) {
                    assertEquals(View.GONE, root.findViewById<View>(R.id.widget_forest).visibility)
                    assertEquals(listOf("monospace", "serif"), fonts(R.id.widget_next))
                    assertSegments(root, 3, 1)
                }
                views(paper, receipt).reapply(context, root)
                assertEquals(listOf("serif"), fonts(R.id.widget_undo))
                assertEquals(View.GONE, root.action.visibility)
                views(WidgetSettings()).reapply(context, root)
                assertTrue(fonts(R.id.widget_name).isEmpty() && fonts(R.id.widget_time).isEmpty())
                assertTrue(fonts(R.id.widget_action).isEmpty())
                assertEquals(View.GONE, root.findViewById<View>(R.id.widget_outline).visibility)
                if (!compact) assertEquals(View.VISIBLE, root.findViewById<View>(R.id.widget_forest).visibility)
            }
        }
    }

    @Test fun paperUsesInterfaceColorsInBothThemes() {
        val light = widgetPalette(WidgetStyle.AUTO, false, 100, displayStyle = DisplayStyle.PAPER)
        assertEquals(0xFFFBF5E9.toInt(), light.background)
        assertEquals(0xFF2A2621.toInt(), light.text)
        assertEquals(0xFFA43721.toInt(), light.primary)
        assertEquals(0xFFF3E9D9.toInt(), light.timeBackground)
        assertEquals(light.timeBackground, light.amountBackground)
        assertEquals(0xFF50443B.toInt(), light.secondaryText)
        assertEquals(0x522A2621, light.rule)
        val dark = widgetPalette(WidgetStyle.AUTO, true, 100, displayStyle = DisplayStyle.PAPER)
        assertEquals(0xFF211E1C.toInt(), dark.background)
        assertEquals(0xFFFFA087.toInt(), dark.primary)
        assertEquals(dark, widgetPalette(WidgetStyle.DARK, false, 100, displayStyle = DisplayStyle.PAPER))
    }

    @Test fun paletteHonorsForcedStylesAndAppliesOpacityOnlyToBackground() {
        val light = widgetPalette(WidgetStyle.LIGHT, true, 100)
        val dark = widgetPalette(WidgetStyle.DARK, false, 100)
        assertEquals(0xFFF2F6F2.toInt(), light.background)
        assertEquals(0xFF101E1B.toInt(), dark.background)
        assertEquals(light, widgetPalette(WidgetStyle.AUTO, false, 100))
        assertEquals(dark, widgetPalette(WidgetStyle.AUTO, true, 100))
        assertEquals(dark.copy(background = 0x66101E1B), widgetPalette(WidgetStyle.DARK, true, 40))
        assertEquals(128, Color.alpha(widgetPalette(WidgetStyle.AUTO, false, 50).background))
        assertEquals(0, Color.alpha(widgetPalette(WidgetStyle.LIGHT, false, 0).background))
        assertEquals(light, widgetPalette(WidgetStyle.LIGHT, false, 110))
    }
}
