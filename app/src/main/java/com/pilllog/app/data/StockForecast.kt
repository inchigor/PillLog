package com.pilllog.app.data

import java.time.LocalDate

data class StockForecast(val days: Long, val date: LocalDate?, val coversCourse: Boolean = false)

fun stockForecast(med: Medication, schedule: Schedule?, now: Long, marked: List<String>): StockForecast? {
    if (!med.stockEnabled || med.archived || med.schedulePaused || schedule == null ||
        schedule.effectiveUntil != null || schedule.form != med.form ||
        schedule.quantity <= 0 || schedule.minutes.isEmpty() || schedule.weekdays == 0) return null

    val today = localDateTime(now).toLocalDate().toEpochDay()
    val first = maxOf(today, schedule.startDay, Math.floorDiv(schedule.effectiveFrom, 1440L))
    val limit = schedule.endDay ?: LocalDate.of(9999, 12, 31).toEpochDay()
    if (first > limit) return null

    // Stock already reflects confirmations. Explicit skips also have no remaining demand.
    val markedByDay = marked.asSequence().filter { it.startsWith("${med.id}/") }.distinct().mapNotNull { id ->
        val day = id.substringAfter('/').substringBefore('/').toLongOrNull() ?: return@mapNotNull null
        day.takeIf { it in first..limit && schedule.occurrences(it).any { event -> event.id == id } }
    }.toList()
    val firstCount = schedule.occurrences(first).size
    val weekdaysPerWeek = Integer.bitCount(schedule.weekdays)
    val minutesPerDay = schedule.minutes.size

    fun countThrough(day: Long): Long {
        if (day < first) return 0
        val span = day - first
        val fullWeeks = span / 7
        val extraDays = (1..(span % 7)).count { offset ->
            val weekday = LocalDate.ofEpochDay(first + offset).dayOfWeek.value
            schedule.weekdays and (1 shl (weekday - 1)) != 0
        }
        return firstCount + (fullWeeks * weekdaysPerWeek + extraDays) * minutesPerDay -
            markedByDay.count { it <= day }
    }

    fun dayOfOccurrence(ordinal: Long, upperBound: Long): Long {
        var low = first
        var high = upperBound
        while (low < high) {
            val middle = low + (high - low) / 2
            if (countThrough(middle) >= ordinal) high = middle else low = middle + 1
        }
        return low
    }

    val remainingEvents = countThrough(limit)
    if (remainingEvents == 0L) return null
    val affordable = med.stock.coerceAtLeast(0) / schedule.quantity
    val coveredEvents = if (affordable >= remainingEvents) {
        if (schedule.endDay == null) return null
        remainingEvents
    } else {
        // A day with even one uncovered intake is only partially supplied.
        countThrough(dayOfOccurrence(affordable + 1, limit) - 1)
    }
    if (coveredEvents == 0L) return StockForecast(0, null)
    val lastCovered = dayOfOccurrence(coveredEvents, limit)
    return StockForecast(lastCovered - today + 1, LocalDate.ofEpochDay(lastCovered),
        coversCourse = schedule.endDay != null && affordable >= remainingEvents)
}
