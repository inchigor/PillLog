package com.pilllog.app

import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.view.View
import android.view.ViewGroup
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
import com.pilllog.app.widget.WidgetSettings
import com.pilllog.app.widget.WidgetStyle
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

    @Test fun listReapplyReplacesRowsAndClearsPrivateDetails() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val root = IntakeWidget.views(context, events, false, now).apply(context, FrameLayout(context))
            val rows = root.findViewById<ViewGroup>(R.id.widget_rows)
            assertTrue(root.hasOnClickListeners())
            assertEquals(3, rows.childCount)
            val first = rows.getChildAt(0)
            assertEquals(due.name, first.name)
            assertEquals(context.resources.stockAmount(due.form, due.quantity), first.amount)
            assertEquals(context.getString(R.string.today), first.findViewById<TextView>(R.id.widget_day).text)
            assertEquals(View.VISIBLE, first.action.visibility)
            assertEquals(context.getString(R.string.confirm_named, due.name), first.action.contentDescription)
            val future = rows.getChildAt(1)
            assertEquals(context.getString(R.string.widget_tomorrow), future.findViewById<TextView>(R.id.widget_day).text)
            assertEquals(View.GONE, future.action.visibility)
            assertFalse(future.action.hasOnClickListeners())

            IntakeWidget.views(context, events, true, now).reapply(context, root)
            assertEquals(3, rows.childCount)
            for (index in events.indices) {
                val row = rows.getChildAt(index)
                assertTrue(row.name.isEmpty())
                assertTrue(row.amount.isEmpty())
                assertTrue(row.findViewById<TextView>(R.id.widget_time).text.isNotEmpty())
                assertFalse(row.contentDescription.contains(events[index].name))
                assertFalse(row.contentDescription.contains(first.amount))
                assertEquals(View.GONE, row.action.visibility)
                assertFalse(row.action.hasOnClickListeners())
            }
            IntakeWidget.views(context, emptyList(), false, now).reapply(context, root)
            assertEquals(0, rows.childCount)
            assertEquals(View.VISIBLE, root.findViewById<View>(R.id.widget_empty).visibility)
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
            assertEquals(context.getString(R.string.confirm_named, due.name), root.action.contentDescription)

            val settings = WidgetSettings(WidgetStyle.DARK, 40)
            IntakeWidget.compactViews(context, due, true, now, settings).reapply(context, root)
            assertEquals(102, root.findViewById<ImageView>(R.id.widget_background).imageAlpha)
            assertEquals(0xFFA9CDB1.toInt(), root.findViewById<TextView>(R.id.widget_time).currentTextColor)
            assertFalse(root.contentDescription.contains(due.name))
            assertEquals(context.getString(R.string.widget_open), root.action.contentDescription)
            assertTrue(root.name.isEmpty())
            assertTrue(root.amount.isEmpty())

            IntakeWidget.compactViews(context, tomorrow, false, now).reapply(context, root)
            assertEquals(context.getString(R.string.widget_open), root.action.contentDescription)
            assertTrue(root.findViewById<TextView>(R.id.widget_time).text.contains('\n'))
            assertEquals(tomorrow.name, root.name)
            assertEquals(View.VISIBLE, root.findViewById<View>(R.id.widget_amount).visibility)

            IntakeWidget.compactViews(context, due, false, now).reapply(context, root)
            IntakeWidget.compactViews(context, null, false, now).reapply(context, root)
            assertEquals(View.GONE, root.action.visibility)
            assertEquals(context.getString(R.string.widget_empty), root.name)
            assertTrue(root.amount.isEmpty())
            assertFalse(root.contentDescription.contains(due.name))
        }
    }

    @Test fun rowsShareHeightAtMinimumAndLargerSizes() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val root = IntakeWidget.views(context, events, false, now).apply(context, FrameLayout(context))
            val rows = root.findViewById<ViewGroup>(R.id.widget_rows)
            val smallText = rows.getChildAt(0).findViewById<TextView>(R.id.widget_name).textSize
            fun dp(value: Int) = (value * context.resources.displayMetrics.density).roundToInt()
            for (height in listOf(110, 240)) {
                IntakeWidget.views(context, events, false, now, heightDp = height, widthDp = 210).reapply(context, root)
                root.measure(View.MeasureSpec.makeMeasureSpec(dp(210), View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(dp(height), View.MeasureSpec.EXACTLY))
                root.layout(0, 0, dp(210), dp(height))
                assertTrue(rows.getChildAt(0).height > 0)
                assertEquals(rows.height, rows.getChildAt(2).bottom)
                val name = rows.getChildAt(0).findViewById<TextView>(R.id.widget_name)
                assertTrue(name.width > 0)
                assertEquals(height == 240, name.textSize > smallText)
            }
            val larger = context.createConfigurationContext(Configuration().apply { fontScale = 1.5f })
            IntakeWidget.views(larger, events, false, now).reapply(larger, root)
            assertEquals(1, rows.childCount)
            assertEquals(due.name, rows.getChildAt(0).name)
        }
    }

    @Test fun compactKeepsAllFourFieldsAtMinimumWidth() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val root = IntakeWidget.compactViews(context, due, false, now).apply(context, FrameLayout(context))
            fun exact(dp: Int) = View.MeasureSpec.makeMeasureSpec(
                (dp * context.resources.displayMetrics.density).roundToInt(), View.MeasureSpec.EXACTLY)
            root.measure(exact(180), exact(56))
            root.layout(0, 0, root.measuredWidth, root.measuredHeight)
            val fields = listOf(R.id.widget_time, R.id.widget_name, R.id.widget_amount, R.id.widget_action)
                .map { root.findViewById<View>(it) }
            assertTrue(fields.all { it.width > 0 && it.height > 0 })
            assertTrue(fields.zipWithNext().all { (left, right) -> left.right <= right.left })
            assertEquals(0, root.findViewById<TextView>(R.id.widget_amount).layout.getEllipsisCount(0))
        }
    }

    @Test fun paletteHonorsForcedStylesAndAppliesOpacityOnlyToBackground() {
        val light = widgetPalette(WidgetStyle.LIGHT, true, 100)
        val dark = widgetPalette(WidgetStyle.DARK, false, 100)
        assertEquals(0xFFF6F3ED.toInt(), light.background)
        assertEquals(0xFF222720.toInt(), dark.background)
        assertEquals(light, widgetPalette(WidgetStyle.AUTO, false, 100))
        assertEquals(dark, widgetPalette(WidgetStyle.AUTO, true, 100))
        assertEquals(dark.copy(background = 0x66222720), widgetPalette(WidgetStyle.DARK, true, 40))
        assertEquals(128, Color.alpha(widgetPalette(WidgetStyle.AUTO, false, 50).background))
        assertEquals(102, Color.alpha(widgetPalette(WidgetStyle.LIGHT, false, 0).background))
        assertEquals(light, widgetPalette(WidgetStyle.LIGHT, false, 110))
    }
}
