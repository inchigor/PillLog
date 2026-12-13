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

    @Test fun upcomingIntakesKeepDueTodayFirstAndDeduplicateBeforeLimiting() {
        val today = rows()
        val tomorrow = rows(date = day + 1)
        val candidates = tomorrow.reversed() + today.reversed() + today + tomorrow
        val expected = plan.occurrences(day) + plan.occurrences(day + 1)
        assertEquals(expected.take(3), upcomingIntakes(candidates, 3))
        assertEquals(expected, upcomingIntakes(candidates, 10))
        assertEquals(emptyList<Event>(), upcomingIntakes(candidates, 0))
    }

    @Test fun upcomingIntakesSkipMarksAndPauses() {
        val first = plan.occurrences(day).first()
        val mark = EventMark(first.id, med.id, day, first, 0, MarkKind.TAKEN, null, 0)
        val candidates = rows(marks = listOf(mark)) + rows(med.copy(paused = true), day + 1) +
            rows(med.copy(schedulePaused = true), day + 2) + rows(med.copy(pauseUntilDay = day + 3), day + 3)
        assertEquals(plan.occurrences(day).drop(1), upcomingIntakes(candidates, 3))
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
        assertEquals(listOf(b.id, med.id, b.id), upcomingIntakes(rows.reversed(), 3).map { it.medicationId })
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
