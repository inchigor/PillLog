package com.pilllog.app

import com.pilllog.app.data.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

// Pure JVM tests, using the JUnit dependency already available in this source set.
class NextIntakeTest {
    private val day = LocalDate.of(2026, 11, 29).toEpochDay()
    private val med = Medication("a", "Fictional A", Form.TABLET, 0)
    private val plan = Schedule("plan", med.id, med.name, med.form, 0, "", 125_000,
        day, null, 127, listOf(480, 540), wallMinute(day, 0))

    private fun rows(medication: Medication = med, date: Long = day, marks: List<EventMark> = emptyList()) =
        entries(date, listOf(plan), marks, mapOf(medication.id to medication))

    @Test fun ordinaryDayStartsWithFirstUnmarkedTime() {
        assertEquals(plan.occurrences(day).first(), nextIntake(rows().reversed()))
    }

    @Test fun pausedAndArchivedMedicationsAreExcluded() {
        assertNull(nextIntake(rows(med.copy(paused = true))))
        assertNull(nextIntake(rows(med.copy(schedulePaused = true))))
        assertNull(nextIntake(rows(med.copy(archived = true))))
        val paused = med.copy(pauseUntilDay = day)
        assertEquals(day + 1, nextIntake(rows(paused) + rows(paused, day + 1))?.day)
    }

    @Test fun simultaneousEventsFollowTodayOrderRegardlessOfQueryOrder() {
        val b = Medication("b", "Fictional B", Form.TABLET, 1, sortOrder = 0)
        val plans = listOf(plan, plan.copy(id = "plan-b", medicationId = b.id, name = b.name))
        val rows = entries(day, plans, emptyList(), listOf(med, b).associateBy { it.id })
        assertEquals(b.id, nextIntake(rows.reversed())?.medicationId)
    }

    @Test fun emptyDayHasNoIntake() {
        assertNull(nextIntake(emptyList()))
    }

    @Test fun takenAndSkippedEntriesCannotBeSelectedAgain() {
        val event = plan.occurrences(day).first()
        for (kind in MarkKind.entries) {
            val mark = EventMark(event.id, med.id, day, event, 0, kind, null, 0)
            assertEquals(540, nextIntake(rows(marks = listOf(mark)))?.minute)
        }
    }
}
