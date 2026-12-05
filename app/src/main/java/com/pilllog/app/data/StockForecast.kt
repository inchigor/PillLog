package com.pilllog.app.data

import java.time.LocalDate
import kotlin.math.abs

data class StockForecast(val days: Long, val date: LocalDate?, val coversCourse: Boolean = false)

fun stockForecast(med: Medication, schedule: Schedule?, now: Long, marked: List<String>): StockForecast? {
    if (!med.stockEnabled || med.archived || med.schedulePaused || schedule == null ||
        schedule.effectiveUntil != null || schedule.form != med.form ||
        schedule.quantity <= 0 || schedule.minutes.isEmpty() || schedule.weekdays == 0) return null

    val today = localDateTime(now).toLocalDate().toEpochDay()
    if (Math.floorDiv(schedule.effectiveFrom, 1440L) > today) return null
    val firstCandidate = maxOf(today, schedule.startDay, Math.floorDiv(schedule.effectiveFrom, 1440L))
    val limit = schedule.endDay ?: LocalDate.of(9999, 12, 31).toEpochDay()
    if (firstCandidate > limit) return null

    val interval = schedule.intervalDays.coerceAtLeast(1)
    val dailyQuantity = schedule.minutes.sumOf { schedule.quantityAt(it) }
    if (dailyQuantity <= 0) return null

    fun isScheduled(day: Long): Boolean {
        if (day < schedule.startDay || (schedule.endDay != null && day > schedule.endDay)) return false
        if (interval > 1 && Math.floorMod(day - schedule.startDay, interval.toLong()) != 0L) return false
        return schedule.weekdays and (1 shl (LocalDate.ofEpochDay(day).dayOfWeek.value - 1)) != 0
    }

    var first = firstCandidate
    var attempts = 0
    while (first <= limit && schedule.occurrences(first).isEmpty() && attempts < interval.coerceAtLeast(7) + 1) {
        first++
        attempts++
    }
    if (first > limit) return null

    fun scheduledCountInclusive(day: Long): Long {
        if (day < first) return 0
        if (interval == 1) {
            val span = day - first
            val weeks = span / 7
            val remainder = (span % 7).toInt()
            val extra = (1..remainder).count { offset -> isScheduled(first + offset) }
            return 1 + weeks * Integer.bitCount(schedule.weekdays) + extra
        }
        val count = (day - first) / interval + 1
        if (schedule.weekdays == 127) return count
        val period = 7 / gcd(interval, 7)
        val matching = (0 until period).count { step -> isScheduled(first + step.toLong() * interval) }
        val full = count / period
        val remainder = (count % period).toInt()
        return full * matching + (0 until remainder).count { step -> isScheduled(first + step.toLong() * interval) }
    }

    fun lastScheduledOnOrBefore(day: Long): Long? {
        if (day < first) return null
        if (interval == 1) {
            var cursor = day
            repeat(7) {
                if (isScheduled(cursor)) return cursor
                cursor--
            }
            return null
        }
        var cursor = first + ((day - first) / interval) * interval
        repeat(7) {
            if (cursor <= day && isScheduled(cursor)) return cursor
            cursor -= interval
        }
        return null
    }

    val firstDemand = schedule.occurrences(first).sumOf { it.quantity }
    val markedDemand = marked.asSequence()
        .filter { it.startsWith("${med.id}/") }
        .distinct()
        .mapNotNull { id ->
            val day = id.substringAfter('/').substringBefore('/').toLongOrNull() ?: return@mapNotNull null
            if (day < first || day > limit) return@mapNotNull null
            val event = schedule.occurrences(day).firstOrNull { it.id == id } ?: return@mapNotNull null
            day to event.quantity
        }
        .toList()

    fun cap(value: Long): Long = value.coerceIn(0, MAX_QUANTITY + 1)
    fun demandThrough(day: Long): Long {
        if (day < first) return 0
        val scheduledAfterFirst = (scheduledCountInclusive(day) - 1).coerceAtLeast(0)
        val full = if (scheduledAfterFirst > (MAX_QUANTITY + 1) / dailyQuantity) {
            MAX_QUANTITY + 1
        } else scheduledAfterFirst * dailyQuantity
        val demand = cap(firstDemand + full)
        val removed = markedDemand.asSequence().filter { it.first <= day }.sumOf { it.second }
        return cap(demand - removed)
    }

    val remaining = demandThrough(limit)
    if (remaining == 0L) return null
    if (schedule.endDay == null && remaining <= med.stock) return null

    var low = first
    var high = limit
    var covered = first - 1
    while (low <= high) {
        val middle = low + (high - low) / 2
        if (demandThrough(middle) <= med.stock) {
            covered = middle
            low = middle + 1
        } else {
            high = middle - 1
        }
    }
    val lastCovered = lastScheduledOnOrBefore(covered) ?: return StockForecast(0, null)
    val coversCourse = schedule.endDay != null && remaining <= med.stock
    return StockForecast(lastCovered - today + 1, LocalDate.ofEpochDay(lastCovered), coversCourse)
}

private fun gcd(a: Int, b: Int): Int {
    var x = abs(a)
    var y = abs(b)
    while (y != 0) {
        val next = x % y
        x = y
        y = next
    }
    return x.coerceAtLeast(1)
}
