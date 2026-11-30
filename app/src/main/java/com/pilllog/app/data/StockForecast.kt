package com.pilllog.app.data

import java.time.LocalDate

data class StockForecast(val days: Long, val date: LocalDate)

fun stockForecast(med: Medication, schedule: Schedule?, now: Long, marked: List<String>): StockForecast? {
    if (!med.stockEnabled || med.archived || med.schedulePaused || schedule == null ||
        schedule.effectiveUntil != null || schedule.quantity <= 0 || schedule.minutes.isEmpty() || schedule.weekdays == 0) return null

    val today = localDateTime(now).toLocalDate().toEpochDay()
    val first = maxOf(today, schedule.startDay, Math.floorDiv(schedule.effectiveFrom, 1440L))
    val limit = schedule.endDay ?: LocalDate.of(9999, 12, 31).toEpochDay()
    if (first > limit) return null
    val markedByDay = marked.mapNotNull { id ->
        if (!id.startsWith("${med.id}/")) return@mapNotNull null
        val day = id.substringAfter('/').substringBefore('/').toLongOrNull() ?: return@mapNotNull null
        day.takeIf { it in first..limit && schedule.occurrences(it).any { event -> event.id == id && event.timestamp() >= now } }
    }
    val firstCount = schedule.occurrences(first).count { it.timestamp() >= now }
    val weekdaysPerWeek = Integer.bitCount(schedule.weekdays)
    val minutesPerDay = schedule.minutes.size

    fun countThrough(day: Long): Long {
        val span = day - first
        val fullWeeks = span / 7
        val extraDays = (1..(span % 7)).count { offset ->
            val weekday = LocalDate.ofEpochDay(first + offset).dayOfWeek.value
            schedule.weekdays and (1 shl (weekday - 1)) != 0
        }
        return firstCount + (fullWeeks * weekdaysPerWeek + extraDays) * minutesPerDay -
            markedByDay.count { it <= day }
    }

    // Find the occurrence that uses up the balance or first requires more than remains.
    val needed = if (med.stock <= 0) 1 else (med.stock - 1) / schedule.quantity + 1
    if (countThrough(limit) < needed) return null
    if (med.stock <= 0) return StockForecast(0, LocalDate.ofEpochDay(today))
    var lo = first
    var hi = limit
    while (lo < hi) {
        val mid = lo + (hi - lo) / 2
        if (countThrough(mid) >= needed) hi = mid else lo = mid + 1
    }
    return StockForecast(lo - today, LocalDate.ofEpochDay(lo))
}
