package com.pilllog.app

import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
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
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate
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
            val sizes = listOf(Triple(180, 110, 180), Triple(367, 157, 367), Triple(367, 240, 367),
                Triple(385, 295, 749))
            for ((width, height, reported) in sizes) {
                for (language in listOf("ru", "en")) for (font in listOf(1f, 2f)) {
                    val config = context.createConfigurationContext(Configuration().apply {
                        fontScale = font
                        setLocale(java.util.Locale.forLanguageTag(language))
                    })
                    var previous = 0f
                    for (size in WidgetTextSize.entries) {
                        val short = font == 1f && size == WidgetTextSize.NORMAL
                        val sample = listOf(due.copy(name = if (short) "Luna" else due.name.repeat(10)), tomorrow, events.last())
                        IntakeWidget.views(config, sample, false, now, WidgetSettings(textSize = size),
                            heightDp = height, widthDp = reported, progress = WidgetProgress(1, 1, 3)).reapply(config, root)
                        root.measure(View.MeasureSpec.makeMeasureSpec(dp(width), View.MeasureSpec.EXACTLY),
                            View.MeasureSpec.makeMeasureSpec(dp(height), View.MeasureSpec.EXACTLY))
                        root.layout(0, 0, dp(width), dp(height))
                        val name = root.findViewById<TextView>(R.id.widget_name)
                        val amount = root.findViewById<TextView>(R.id.widget_amount)
                        val next = root.findViewById<TextView>(R.id.widget_next)
                        val header = root.findViewById<View>(R.id.widget_header)
                        val details = root.findViewById<View>(R.id.widget_details)
                        val label = "$language $width x $height, $font, $size"
                        val time = root.findViewById<TextView>(R.id.widget_time)
                        val button = root.findViewById<Button>(R.id.widget_action)
                        assertTrue(label, time.textSize <= name.textSize * 0.8f)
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
                            assertEquals(message, View.VISIBLE, field.visibility)
                            assertEquals(message, 1, field.lineCount)
                            assertTrue(message, field.layout.height + field.paddingTop + field.paddingBottom <= field.height)
                            if (field != name && field != next) {
                                assertEquals(message, 0, field.layout.getEllipsisCount(0))
                                assertEquals(message, field.text.length, field.layout.getLineEnd(0))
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
            assertEquals(2500, root.findViewById<ImageView>(R.id.widget_progress_bar).drawable.level)
            views(true).reapply(context, root)
            assertEquals(View.GONE, undo.visibility)
            assertTrue(fields.all { it.text.isEmpty() })
            assertEquals(View.GONE, root.findViewById<View>(R.id.widget_progress_group).visibility)
            assertEquals(0, root.findViewById<ImageView>(R.id.widget_progress_bar).drawable.level)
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
