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
    val schedules = combine(dao.observeLatestSchedules(), dao.observeMedications()) { latest, meds ->
        val byId = meds.associateBy { it.id }
        latest.filter { schedule ->
            val med = byId[schedule.medicationId] ?: return@filter false
            med.scheduleEnabled &&
                (schedule.effectiveUntil == null || med.schedulePaused || med.archived)
        }
    }
    val cabinet = dao.observeCabinet()
    val doctors = dao.observeDoctors()
    val appointments = dao.observeAppointments()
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

    suspend fun saveMedication(draft: Medication, schedule: Schedule?, openingStock: Long? = null) =
        database.withTransaction {
            saveMedicationInTransaction(draft, schedule, openingStock)
        }

    /** Creates the medication and removes its cabinet item in one transaction. */
    suspend fun promoteCabinetItem(cabinetId: String, medication: Medication, openingStock: Long?): Boolean =
        database.withTransaction {
            if (dao.cabinetItem(cabinetId) == null || dao.medication(medication.id) != null) {
                return@withTransaction false
            }
            saveMedicationInTransaction(medication, null, openingStock)
            dao.deleteCabinetItem(cabinetId)
            true
        }

    private suspend fun saveMedicationInTransaction(draft: Medication, schedule: Schedule?, openingStock: Long?) {
        require(draft.name.isNotBlank() && draft.name.length <= MAX_NAME_LENGTH)
        require(draft.notes.length <= MAX_NOTES_LENGTH)
        require(validDosage(draft.dosage) && validExpiryDate(draft.expiresOn))
        val old = dao.medication(draft.id)
        val enabled = schedule != null
        val medication = if (old == null) draft.copy(stock = 0, scheduleEnabled = enabled) else
            draft.copy(stock = old.stock, archived = old.archived, lastPackageSize = old.lastPackageSize,
                schedulePaused = old.schedulePaused, sortOrder = old.sortOrder, paused = old.paused,
                alertMode = old.alertMode, repeats = old.repeats, repeatMinutes = old.repeatMinutes,
                pauseUntilDay = old.pauseUntilDay, lowStockNotified = old.lowStockNotified,
                scheduleEnabled = enabled)
        val cutover = localDateTime(now()).wallMinute() + 1
        val current = dao.currentSchedule(medication.id)
        if (schedule == null) {
            if (current != null) dao.closeSchedule(current.id, cutover)
            dao.deleteDeliveriesForMedication(medication.id)
            dao.saveMedication(medication.withLowStockState().copy(
                schedulePaused = false,
                defaultQuantity = draft.defaultQuantity,
            ))
            if (old == null && openingStock != null) changeStock(medication.id, StockKind.COUNT, openingStock)
            return
        }
        dao.saveMedication(medication.withLowStockState())
        val latest = current ?: dao.latestSchedule(medication.id)
        val replacement = schedule.copy(
            medicationId = medication.id,
            name = medication.name,
            form = medication.form,
            color = medication.color,
            dosage = medication.dosage,
            iconShape = medication.iconShape,
        )
        val unchanged = latest != null &&
            (latest.effectiveUntil == null || medication.schedulePaused || medication.archived) &&
            latest.copy(
                id = replacement.id,
                effectiveFrom = replacement.effectiveFrom,
                effectiveUntil = null,
            ) == replacement
        if (!unchanged) {
            // A due event remains in history even when its schedule is changed in the same minute.
            if (current != null && current.effectiveFrom > cutover) {
                // The future version has not started yet, so it can be edited in place
                // without creating a later closed revision.
                dao.updateSchedule(replacement.copy(
                    id = current.id,
                    effectiveFrom = current.effectiveFrom,
                    effectiveUntil = null,
                ))
            } else {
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
        if (!med.schedulePaused && med.scheduleEnabled) setScheduleRunning(id, !archived)
        if (archived) dao.deleteDeliveriesForMedication(id)
    }

    suspend fun pauseUntil(id: String, untilDay: Long) = database.withTransaction {
        val med = dao.medication(id) ?: return@withTransaction
        if (med.archived) return@withTransaction
        val cutover = localDateTime(now()).wallMinute() + 1
        if (med.schedulePaused && med.scheduleEnabled) {
            val latest = dao.latestSchedule(id)
            if (latest != null) {
                dao.insertSchedules(listOf(latest.copy(
                    id = UUID.randomUUID().toString(),
                    effectiveFrom = maxOf(cutover, latest.effectiveUntil ?: cutover),
                    effectiveUntil = null,
                )))
            }
        }
        dao.deleteDeliveriesForMedication(id)
        dao.saveMedication(med.copy(
            paused = false,
            schedulePaused = false,
            pauseUntilDay = untilDay,
        ))
    }

    suspend fun clearNotificationPause(id: String) = database.withTransaction {
        val med = dao.medication(id) ?: return@withTransaction
        dao.saveMedication(med.copy(pauseUntilDay = null))
    }

    suspend fun normalizeLegacyTemporaryPauses() = database.withTransaction {
        normalizeLegacyTemporaryPausesInTransaction()
    }

    private suspend fun normalizeLegacyTemporaryPausesInTransaction() {
        val today = localDateTime(now()).toLocalDate().toEpochDay()
        val cutover = localDateTime(now()).wallMinute() + 1
        dao.medications().forEach { med ->
            if (med.archived || med.schedulePaused || med.pauseUntilDay != null) return@forEach
            val open = dao.currentSchedule(med.id) ?: return@forEach
            val resumeDay = Math.floorDiv(open.effectiveFrom, 1440L)
            if (resumeDay <= today) return@forEach
            // Keep the legacy revision in place so the chronological history stays valid.
            // Starting after the previous revision avoids overlap when legacy data closed
            // the previous plan at or near the resume point.
            val previousEnd = dao.schedules()
                .filter { it.medicationId == med.id && it.id != open.id }
                .mapNotNull { it.effectiveUntil }
                .maxOrNull()
            val start = if (previousEnd == null) cutover else maxOf(cutover, previousEnd)
            dao.updateSchedule(open.copy(effectiveFrom = start, effectiveUntil = null))
            dao.saveMedication(med.copy(pauseUntilDay = resumeDay - 1))
            dao.deleteDeliveriesForMedication(med.id)
        }
    }

    suspend fun deleteMedication(id: String) = database.withTransaction {
        dao.deleteDeliveriesForMedication(id)
        dao.deleteCourseNoticesForMedication(id)
        dao.deleteEventMarkForMedication(id)
        dao.deleteStockChangeForMedication(id)
        dao.deleteScheduleForMedication(id)
        dao.deleteMedication(id)
    }

    suspend fun setSchedulePaused(id: String, paused: Boolean) = database.withTransaction {
        val med = dao.medication(id) ?: return@withTransaction
        if (med.archived || !med.scheduleEnabled || med.schedulePaused == paused) return@withTransaction
        if (dao.latestSchedule(id) == null) {
            dao.saveMedication(med.copy(schedulePaused = false))
            return@withTransaction
        }
        dao.saveMedication(med.copy(schedulePaused = paused, pauseUntilDay = null))
        setScheduleRunning(id, !paused)
        if (paused) dao.deleteDeliveriesForMedication(id)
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

    suspend fun saveCabinetItem(value: CabinetItem) = database.withTransaction {
        require(validCabinetItem(value)) { "Invalid cabinet item" }
        dao.saveCabinetItem(value)
    }

    suspend fun deleteCabinetItem(id: String) = database.withTransaction {
        dao.deleteCabinetItem(id)
    }

    suspend fun saveDoctor(value: Doctor) = database.withTransaction {
        require(validDoctorItem(value)) { "Invalid doctor" }
        dao.saveDoctor(value)
    }

    /** Deletes the doctor together with every appointment of theirs, in one transaction. */
    suspend fun deleteDoctor(id: String) = database.withTransaction {
        dao.deleteAppointmentsForDoctor(id)
        dao.deleteDoctor(id)
    }

    suspend fun saveAppointment(value: Appointment, rearmNotices: Boolean = false) = database.withTransaction {
        // A visit without a doctor and without a title could not be restored from a backup.
        require(validRecordUuid(value.id))
        require(value.doctorId != null || value.title.isNotBlank())
        require(value.title.length <= MAX_TITLE_LENGTH && value.notes.length <= MAX_NOTES_LENGTH)
        require(value.minute in 0..1439 && value.dayNoticeMinute?.let { it in 0..1439 } != false)
        require(value.leadMinutes in APPOINTMENT_LEAD_MINUTES)
        // Marks are written by reminders while an editor may still hold an earlier copy.
        // Keep the database stamps unless the visit moved or that particular notice changed.
        val current = dao.appointment(value.id)
        if (current == null) {
            dao.saveAppointment(value)
            return@withTransaction
        }
        val moved = current.day != value.day || current.minute != value.minute
        val reset = when {
            rearmNotices || moved -> AppointmentNotice.entries.toSet()
            else -> buildSet {
                if (current.dayNoticeMinute != value.dayNoticeMinute) add(AppointmentNotice.DAY)
                if (current.leadMinutes != value.leadMinutes) add(AppointmentNotice.LEAD)
                if (current.visitNotice != value.visitNotice) add(AppointmentNotice.VISIT)
            }
        }
        dao.saveAppointment(value.copy(
            dayNotifiedAt = if (AppointmentNotice.DAY in reset) null else current.dayNotifiedAt,
            soonNotifiedAt = if (AppointmentNotice.LEAD in reset) null else current.soonNotifiedAt,
            visitNotifiedAt = if (AppointmentNotice.VISIT in reset) null else current.visitNotifiedAt,
        ))
    }

    suspend fun deleteAppointment(id: String) = database.withTransaction {
        dao.deleteAppointment(id)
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

    suspend fun recordAdHocIntake(medicationId: String, quantity: Long, at: Long): String? =
        database.withTransaction {
            if (quantity !in 1..MAX_QUANTITY || at > now()) return@withTransaction null
            val med = dao.medication(medicationId) ?: return@withTransaction null
            if (med.archived) return@withTransaction null
            val local = localDateTime(at)
            val day = local.toLocalDate().toEpochDay()
            val minute = local.hour * 60 + local.minute
            val event = Event(
                med.id, med.name, med.form, med.color, med.dosage,
                quantity, day, minute, med.iconShape, adHocEventId(med.id),
            )
            val recordedAt = now()
            val debit = if (med.stockEnabled) {
                recordStock(med, StockKind.TAKEN, Math.subtractExact(med.stock, quantity), event.id)
            } else null
            dao.insertMarks(listOf(EventMark(
                event.id, med.id, day, event, at, MarkKind.TAKEN, at, recordedAt, debit,
            )))
            event.id
        }

    suspend fun editActualTime(id: String, actualAt: Long) = database.withTransaction {
        val mark = dao.mark(id) ?: return@withTransaction
        if (mark.kind != MarkKind.TAKEN || actualAt > now()) return@withTransaction
        if (mark.event.isAdHoc) {
            val local = localDateTime(actualAt)
            val day = local.toLocalDate().toEpochDay()
            val minute = local.hour * 60 + local.minute
            val event = mark.event.copy(day = day, minute = minute)
            dao.deleteMark(id)
            dao.insertMarks(listOf(mark.copy(
                day = day, event = event, plannedAt = actualAt, actualAt = actualAt,
            )))
        } else {
            dao.deleteMark(id)
            dao.insertMarks(listOf(mark.copy(actualAt = actualAt)))
        }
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
            if (mark.event.isAdHoc) {
                null
            } else if (mark.recordedAt < mark.plannedAt) {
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

    internal suspend fun dayEntries(day: Long) =
        entries(day, dao.schedules(day, day), dao.marks(day, day), dao.medications().associateBy { it.id })

    internal suspend fun nextIntake(): Event? = upcomingIntakes(1).firstOrNull()

    internal suspend fun upcomingIntakes(limit: Int): List<Event> = database.withTransaction {
        if (limit <= 0) return@withTransaction emptyList()
        val at = now()
        // Today's unmarked entries include due events and earlier schedule revisions.
        val today = dayEntries(localDateTime(at).toLocalDate().toEpochDay())
        val future = nextEvents(at, remindersOnly = true, perSchedule = limit)
        upcomingIntakes(today + future.map { it.entry }, limit)
    }

    suspend fun nextEvents(after: Long, remindersOnly: Boolean, perSchedule: Int = 1): List<NextReminder> = database.withTransaction {
        val zone = ZoneId.systemDefault()
        val date = localDateTime(after).toLocalDate().toEpochDay()
        val meds = dao.medications().associateBy { it.id }
        // Already marked events must not be scheduled again.
        val marked = dao.markIdsFrom(date).toHashSet()
        dao.currentSchedules().flatMap { schedule ->
            val med = meds[schedule.medicationId] ?: return@flatMap emptyList()
            if (med.archived || med.schedulePaused || (remindersOnly && med.paused)) return@flatMap emptyList()
            val pauseStart = if (remindersOnly) med.pauseUntilDay?.takeIf { it >= date }?.plus(1) else null
            val first = maxOf(maxOf(date, schedule.startDay), pauseStart ?: date,
                Math.floorDiv(schedule.effectiveFrom, 1440L))
            val horizon = maxOf(7L, schedule.intervalDays.toLong() + 1)
            val last = minOf(schedule.endDay ?: Long.MAX_VALUE, first + horizon * (marked.size + perSchedule.toLong()))
            (first..last).asSequence().flatMap { day ->
                schedule.occurrences(day).asSequence().filter { it.id !in marked }
                    .map { NextReminder(DayEntry(it, null, med), it.timestamp(zone)) }
                    .filter { it.at > after }
                    .sortedBy { it.at }
            }.take(perSchedule).toList()
        }
    }

    private suspend fun buildSnapshot() = BackupData(
        medications = dao.medications().map { it.copy(lowStockNotified = false) },
        schedules = dao.schedules(),
        marks = dao.marks(),
        stock = dao.stock(),
        preferences = dao.preferences() ?: Preferences(),
        cabinet = dao.cabinetItems().map { it.copy(expiryNotifiedOn = null) },
        doctors = dao.doctors(),
        // Every delivery timestamp is re-armed after export or restore.
        appointments = dao.appointments().map { it.withClearedNotices() },
    )

    suspend fun snapshot() = database.withTransaction { buildSnapshot() }

    suspend fun restore(data: BackupData) {
        Backup.validate(data)
        database.withTransaction {
            dao.clearDeliveries()
            dao.clearCourseNotices()
            dao.clearMarks()
            dao.clearSchedules()
            dao.clearStock()
            dao.clearMedications()
            dao.clearCabinet()
            dao.clearAppointments()
            dao.clearDoctors()
            dao.insertMedications(data.medications)
            dao.insertSchedules(data.schedules)
            dao.insertStock(data.stock)
            dao.insertMarks(data.marks)
            dao.insertCabinet(data.cabinet)
            dao.insertDoctors(data.doctors)
            // Notices are re-armed after a restore instead of trusting marks from another device.
            dao.insertAppointments(data.appointments.map { it.withClearedNotices() })
            dao.savePreferences(data.preferences)
            normalizeLegacyTemporaryPausesInTransaction()
            Backup.validate(buildSnapshot())
        }
    }
}
