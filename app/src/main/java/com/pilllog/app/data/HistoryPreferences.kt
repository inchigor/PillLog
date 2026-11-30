package com.pilllog.app.data

import kotlinx.serialization.Serializable

@Serializable
enum class HistorySort { MANUAL, ALPHABETICAL, ACTIVITY }

@Serializable
data class HistoryPreferences(
    val order: List<String> = emptyList(),
    val hidden: Set<String> = emptySet(),
    val restored: Set<String> = emptySet(),
    val archived: Boolean = false,
    val paused: Boolean = false,
    val finished: Boolean = false,
    val dose: Boolean = true,
    val notes: Boolean = false,
    val sort: HistorySort = HistorySort.MANUAL,
) {
    fun shows(med: Medication, schedule: Schedule?, today: Long): Boolean =
        med.id !in hidden && (med.id in restored ||
            ((archived || !med.archived) && (paused || !med.schedulePaused) &&
                (finished || schedule?.endDay?.let { it < today } != true)))

    fun ordered(meds: List<Medication>, activity: Map<String, Int>, locale: java.util.Locale): List<Medication> {
        val ranks = order.withIndex().associate { it.value to it.index }
        val alphabetical = compareBy(java.text.Collator.getInstance(locale)) { med: Medication -> med.name }.thenBy { it.id }
        return when (sort) {
            HistorySort.MANUAL -> meds.sortedWith(compareBy<Medication> { ranks[it.id] ?: Int.MAX_VALUE }
                .thenBy { it.sortOrder ?: Int.MAX_VALUE }.then(alphabetical))
            HistorySort.ALPHABETICAL -> meds.sortedWith(alphabetical)
            HistorySort.ACTIVITY -> meds.sortedWith(compareByDescending<Medication> { activity[it.id] ?: 0 }.then(alphabetical))
        }
    }
}
