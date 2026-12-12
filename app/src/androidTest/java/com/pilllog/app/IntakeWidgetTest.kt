package com.pilllog.app

import android.content.Context
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.pilllog.app.data.Event
import com.pilllog.app.data.Form
import com.pilllog.app.ui.stockAmount
import com.pilllog.app.widget.IntakeWidget
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate

@RunWith(AndroidJUnit4::class)
class IntakeWidgetTest {
    @Test fun reapplyClearsPreviousActionsAndDetails() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val due = Event("a", "Fictional A", Form.TABLET, 0, "", 125_000,
            LocalDate.of(2026, 11, 29).toEpochDay(), 480)
        val now = due.timestamp()
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val root = IntakeWidget.views(context, due, false, now).apply(context, FrameLayout(context))
            val name = root.findViewById<TextView>(R.id.widget_name)
            val amount = root.findViewById<TextView>(R.id.widget_amount)
            val action = root.findViewById<View>(R.id.widget_action)
            assertEquals(due.name, name.text.toString())
            assertEquals(context.resources.stockAmount(due.form, due.quantity), amount.text.toString())
            assertEquals(View.VISIBLE, action.visibility)
            assertEquals(context.getString(R.string.confirm_named, due.name), action.contentDescription)

            IntakeWidget.views(context, due, true, now).reapply(context, root)
            assertFalse(root.contentDescription.contains(due.name))
            assertEquals(context.getString(R.string.widget_open), action.contentDescription)
            assertTrue(amount.text.isEmpty())

            IntakeWidget.views(context, due.copy(day = due.day + 1), false, now).reapply(context, root)
            assertEquals(View.GONE, action.visibility)
            assertTrue(root.findViewById<TextView>(R.id.widget_time).text.contains('\n'))

            IntakeWidget.views(context, due, false, now).reapply(context, root)
            IntakeWidget.views(context, null, false, now).reapply(context, root)
            assertEquals(View.GONE, action.visibility)
            assertEquals(context.getString(R.string.widget_empty), name.text.toString())
            assertTrue(amount.text.isEmpty())
            assertFalse(root.contentDescription.contains(due.name))
        }
    }
}
