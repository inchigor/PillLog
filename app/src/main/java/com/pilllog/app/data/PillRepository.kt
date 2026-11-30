package com.pilllog.app.data

import androidx.room.withTransaction
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.UUID

class PillRepository(val database: PillDatabase, private val now: () -> Long = System::currentTimeMillis) {
    val dao = database.dao()
    val medications = dao.observeMedications()
    val schedules = dao.observeLatestSchedules()
    val preferences = dao.observePreferences().map { it ?: Preferences() }

    fun days(first: LocalDate, last: LocalDate) = combine(
        dao.observeSchedules(first.toEpochDay(), last.toEpochDay()),
        dao.observeMarks(first.toEpochDay(), last.toEpochDay()),
        medications,
    ) { schedules, marks, meds ->
        val medIndex = meds.associateBy { it.id }
        val marksByDay = marks.groupBy { it.day }
        (first.toEpochDay()..last.toEpochDay()).associateWith { day ->
            entries(day, schedules, marksByDay[day].orEmpty(), medIndex)
        }
    }

    suspend fun saveMedication(draft: Medication, schedule: Schedule, openingStock: Long? = null) =
        database.withTransaction {
            val old = dao.medication(draft.id)
            val medication = if (old == null) draft.copy(stock = 0) else
                draft.copy(stock = old.stock, archived = old.archived, lastPackageSize = old.lastPackageSize,
                    schedulePaused = old.schedulePaused, sortOrder = old.sortOrder, paused = old.paused,
                    alertMode = old.alertMode, repeats = old.repeats, repeatMinutes = old.repeatMinutes,
                    lowStockNotified = old.lowStockNotified)
            dao.saveMedication(medication.withLowStockState())
            val current = dao.currentSchedule(medication.id)
            val latest = current ?: dao.latestSchedule(medication.id)
            val replacement = schedule.copy(
                medicationId = medication.id,
                name = medication.name,
                form = medication.form,
                color = medication.color,
                iconShape = medication.iconShape,
            )
            if (latest == null || latest.copy(
                    id = replacement.id,
                    effectiveFrom = replacement.effectiveFrom,
                    effectiveUntil = null,
                ) != replacement
            ) {
                // A due event remains in history even when its schedule is changed in the same minute.
                val cutover = localDateTime(now()).wallMinute() + 1
                if (current != null) dao.closeSchedule(current.id, cutover)
                val from = if (old == null) localDateTime(now()).wallMinute() else cutover
                val scheduleId = UUID.randomUUID().toString()
                val previousEnd = current?.effectiveFrom ?: latest?.effectiveUntil ?: from
                val effectiveFrom = maxOf(from, previousEnd)
                dao.insertSchedules(listOf(replacement.copy(
                    id = scheduleId, effectiveFrom = effectiveFrom,
                    effectiveUntil = effectiveFrom.takeIf { medication.schedulePaused || medication.archived },
                )))
            }
            if (old == null && openingStock != null) changeStock(medication.id, StockKind.COUNT, openingStock)
        }

    suspend fun saveOptions(id: String, transform: (Medication) -> Medication) = database.withTransaction {
        val med = dao.medication(id) ?: return@withTransaction
        dao.saveMedication(transform(med).copy(lowStockNotified = med.lowStockNotified).withLowStockState())
    }

    suspend fun setArchived(id: String, archived: Boolean) = database.withTransaction {
        val med = dao.medication(id) ?: return@withTransaction
        if (med.archived == archived) return@withTransaction
        dao.saveMedication(med.copy(archived = archived))
        if (!med.schedulePaused) setScheduleRunning(id, !archived)
        if (archived) dao.deleteDeliveriesForMedication(id)
    }

    suspend fun deleteMedication(id: String) = database.withTransaction {
        dao.deleteDeliveriesForMedication(id)
        dao.deleteEventMarkForMedication(id)
        dao.deleteStockChangeForMedication(id)
        dao.deleteScheduleForMedication(id)
        dao.deleteMedication(id)
    }

    suspend fun setSchedulePaused(id: String, paused: Boolean) = database.withTransaction {
        val med = dao.medication(id) ?: return@withTransaction
        if (med.archived || med.schedulePaused == paused) return@withTransaction
        dao.saveMedication(med.copy(schedulePaused = paused))
        setScheduleRunning(id, !paused)
    }

    private suspend fun setScheduleRunning(id: String, running: Boolean) {
        val cutover = localDateTime(now()).wallMinute() + 1
        if (!running) {
            dao.currentSchedule(id)?.let { dao.closeSchedule(it.id, cutover) }
        } else {
            val previous = dao.latestSchedule(id)
            if (previous != null) {
                dao.insertSchedules(listOf(previous.copy(
                    id = UUID.randomUUID().toString(),
                    effectiveFrom = maxOf(cutover, previous.effectiveUntil ?: cutover),
                    effectiveUntil = null,
                )))
            }
        }
    }

    suspend fun saveMedicationOrder(ids: List<String>) = database.withTransaction {
        val meds = dao.medications().associateBy { it.id }
        val unique = ids.toSet()
        (unique.mapNotNull(meds::get) + meds.values.filter { it.id !in unique }
            .sortedWith(compareBy({ it.sortOrder ?: Int.MAX_VALUE }, { it.name.lowercase() }, { it.id })))
            .forEachIndexed { index, med ->
                if (med.sortOrder != index) dao.saveMedication(med.copy(sortOrder = index))
            }
    }

    suspend fun updatePreferences(change: (Preferences) -> Preferences) = database.withTransaction {
        dao.savePreferences(change(dao.preferences() ?: Preferences()))
    }

    suspend fun markEvents(
        events: List<Event>, kind: MarkKind, actualAt: Long? = null, allowEarlyToday: Boolean = false,
        preserveDelivery: Boolean = false,
    ): List<String> =
        database.withTransaction {
            val at = now()
            events.distinctBy { it.id }.mapNotNull { event ->
                if (!event.canConfirmAt(at, allowEarlyToday && kind == MarkKind.TAKEN) || dao.mark(event.id) != null) {
                    return@mapNotNull null
                }
                val live = dao.schedules(event.day, event.day)
                    .asSequence().filter { it.medicationId == event.medicationId }
                    .flatMap { it.occurrences(event.day).asSequence() }.firstOrNull { it.id == event.id }
                    ?: return@mapNotNull null
                val med = dao.medication(live.medicationId) ?: return@mapNotNull null
                val debit = if (kind == MarkKind.TAKEN && med.stockEnabled) {
                    recordStock(med, StockKind.TAKEN, Math.subtractExact(med.stock, live.quantity), live.id)
                } else null
                dao.insertMarks(listOf(EventMark(
                    live.id, live.medicationId, live.day, live, live.timestamp(), kind,
                    if (kind == MarkKind.TAKEN) actualAt ?: at else null, at, debit,
                )))
                if (!preserveDelivery) dao.deleteDelivery(live.id)
                live.id
            }
        }

    suspend fun editActualTime(id: String, actualAt: Long) = database.withTransaction {
        val mark = dao.mark(id) ?: return@withTransaction
        if (mark.kind != MarkKind.TAKEN || actualAt > now()) return@withTransaction
        dao.deleteMark(id)
        dao.insertMarks(listOf(mark.copy(actualAt = actualAt)))
    }

    suspend fun undo(ids: List<String>): List<String> = database.withTransaction {
        ids.distinct().mapNotNull { id ->
            val mark = dao.mark(id) ?: return@mapNotNull null
            mark.debitId?.let { debitId ->
                val med = checkNotNull(dao.medication(mark.medicationId))
                val lastCount = dao.lastCount(med.id) ?: 0
                val original = dao.stockChange(debitId)
                val balance = if (lastCount > debitId) med.stock else Math.subtractExact(med.stock, original.delta)
                recordStock(med, StockKind.UNDO, balance, id)
            }
            dao.deleteMark(id)
            if (mark.recordedAt < mark.plannedAt) {
                // An early intake had no initial delivery. Let reconciliation schedule it again.
                dao.deleteDelivery(id)
                null
            } else if (dao.delivery(id) != null) {
                // Notification confirmation preserves the original repeat budget.
                id
            } else {
                // Suppress an immediate duplicate alert when a delivered event is reopened from history.
                dao.saveDelivery(Delivery(id, mark.day, sent = 1, nextAt = null))
                null
            }
        }
    }

    suspend fun changeStock(id: String, kind: StockKind, value: Long, packageSize: Int? = null) = database.withTransaction {
        require(packageSize == null || (kind == StockKind.ADD && packageSize in PACKAGE_SIZES &&
            value == parseQuantity(packageSize.toString())))
        require(kind == StockKind.COUNT || kind == StockKind.ADD)
        require(value in 0..MAX_QUANTITY && (kind == StockKind.COUNT || value > 0))
        val med = dao.medication(id) ?: return@withTransaction
        if (!med.stockEnabled) return@withTransaction
        val balance = if (kind == StockKind.COUNT) value else Math.addExact(med.stock, value)
        if (balance != med.stock || kind == StockKind.COUNT) {
            recordStock(if (packageSize == null) med else med.copy(lastPackageSize = packageSize), kind, balance)
        }
    }

    private suspend fun recordStock(med: Medication, kind: StockKind, balance: Long, event: String? = null): Long {
        dao.saveMedication(med.copy(stock = balance).withLowStockState())
        return dao.insertStock(StockChange(
            medicationId = med.id,
            kind = kind,
            delta = Math.subtractExact(balance, med.stock),
            balance = balance,
            recordedAt = now(),
            eventId = event,
        ))
    }

    private fun Medication.withLowStockState() =
        if (lowStockNotified && !isLowStock) copy(lowStockNotified = false) else this

    internal suspend fun postLowStockAlert(id: String, post: (Medication, Preferences) -> Boolean): Boolean =
        database.withTransaction {
            val med = dao.medication(id) ?: return@withTransaction false
            val prefs = dao.preferences() ?: Preferences()
            if (!prefs.lowStockAlerts || med.archived || !med.isLowStock || med.lowStockNotified || !post(med, prefs)) {
                return@withTransaction false
            }
            dao.saveMedication(med.copy(lowStockNotified = true))
            true
        }

    suspend fun nextEvents(after: Long, remindersOnly: Boolean): List<NextReminder> = database.withTransaction {
        val zone = ZoneId.systemDefault()
        val date = localDateTime(after).toLocalDate().toEpochDay()
        val meds = dao.medications().associateBy { it.id }
        // Already marked events must not be scheduled again.
        val marked = dao.markIdsFrom(date).toHashSet()
        dao.currentSchedules().mapNotNull { schedule ->
            val med = meds[schedule.medicationId] ?: return@mapNotNull null
            if (med.archived || med.schedulePaused || (remindersOnly && med.paused)) return@mapNotNull null
            val first = maxOf(date, schedule.startDay, Math.floorDiv(schedule.effectiveFrom, 1440L))
            val last = minOf(schedule.endDay ?: Long.MAX_VALUE, first + 7L * (marked.size + 1))
            (first..last).asSequence().flatMap { schedule.occurrences(it).asSequence() }
                .filter { it.id !in marked }
                .map { NextReminder(DayEntry(it, null, med), it.timestamp(zone)) }
                .filter { it.at > after }
                .minByOrNull { it.at }
        }
    }

    suspend fun snapshot() = database.withTransaction {
        BackupData(dao.medications().map { it.copy(lowStockNotified = false) }, dao.schedules(), dao.marks(), dao.stock(), dao.preferences() ?: Preferences())
    }

    suspend fun restore(data: BackupData) = database.withTransaction {
        dao.clearDeliveries()
        dao.clearMarks()
        dao.clearSchedules()
        dao.clearStock()
        dao.clearMedications()
        dao.insertMedications(data.medications)
        dao.insertSchedules(data.schedules)
        dao.insertStock(data.stock)
        dao.insertMarks(data.marks)
        dao.savePreferences(data.preferences)
    }
}
