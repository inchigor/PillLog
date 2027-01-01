package com.pilllog.app.data

import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.LocalDate
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

@Serializable
data class BackupData(
    val medications: List<Medication>,
    val schedules: List<Schedule>,
    val marks: List<EventMark>,
    val stock: List<StockChange>,
    val preferences: Preferences,
    val cabinet: List<CabinetItem> = emptyList(),
    val doctors: List<Doctor> = emptyList(),
    val appointments: List<Appointment> = emptyList(),
)

@Serializable
private data class Envelope(
    val format: String,
    val version: Int,
    val payload: String,
    val sha256: String,
    val salt: String? = null,
    val nonce: String? = null,
)

object Backup {
    const val MAX_BYTES = 64 * 1024 * 1024
    private const val FORMAT = "PillLog"
    private const val VERSION = 4
    private const val ITERATIONS = 310_000
    private val json = Json { encodeDefaults = true }
    private val random = SecureRandom()
    private val firstDay = RECORD_FIRST_DAY
    private val lastDay = RECORD_LAST_DAY
    private val timestamps = RECORD_TIMESTAMPS

    suspend fun write(data: BackupData, output: OutputStream, password: String?) = withContext(Dispatchers.IO) {
        val plain = json.encodeToString(data).encodeToByteArray()
        val salt = password?.let { ByteArray(16).also(random::nextBytes) }
        val nonce = password?.let { ByteArray(12).also(random::nextBytes) }
        val bytes = if (password != null && salt != null && nonce != null) {
            cipher(Cipher.ENCRYPT_MODE, password, salt, nonce, VERSION).doFinal(plain)
        } else plain
        val envelope = json.encodeToString(Envelope(FORMAT, VERSION, encode(bytes), encode(digest(bytes)),
            salt?.let(::encode), nonce?.let(::encode))).encodeToByteArray()
        require(envelope.size <= MAX_BYTES)
        output.write(envelope)
        output.flush()
    }

    suspend fun inspect(input: InputStream): ByteArray = withContext(Dispatchers.IO) {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            require(out.size() + read <= MAX_BYTES)
            out.write(buffer, 0, read)
        }
        out.toByteArray()
    }

    suspend fun requiresPassword(bytes: ByteArray): Boolean = withContext(Dispatchers.Default) {
        envelope(bytes).salt != null
    }

    suspend fun decode(bytes: ByteArray, password: String?): BackupData = withContext(Dispatchers.Default) {
        val envelope = envelope(bytes)
        val payload = decodeText(envelope.payload)
        require(MessageDigest.isEqual(digest(payload), decodeText(envelope.sha256)))
        val data = if (envelope.salt != null && envelope.nonce != null) {
            cipher(Cipher.DECRYPT_MODE, requireNotNull(password), decodeText(envelope.salt),
                decodeText(envelope.nonce), envelope.version)
                .doFinal(payload)
        } else payload
        val decoded = json.decodeFromString<BackupData>(data.decodeToString(throwOnInvalidSequence = true))
        val normalized = if (envelope.version <= 3) withLegacyMedicationDefaults(decoded) else decoded
        normalized.also(::validate)
    }

    private fun withLegacyMedicationDefaults(data: BackupData): BackupData {
        // Old backups predate medication-level dosage and scheduleEnabled.
        val latestDosage = data.schedules.withIndex().groupBy { it.value.medicationId }.mapValues { (_, revisions) ->
            revisions.maxWithOrNull(compareBy<IndexedValue<Schedule>>(
                { it.value.effectiveUntil == null }, { it.value.effectiveFrom }, { it.index },
            ))?.value?.dosage.orEmpty()
        }
        val openMedicationIds = data.schedules.asSequence().filter { it.effectiveUntil == null }
            .map { it.medicationId }.toSet()
        val scheduledMedicationIds = data.schedules.asSequence().map { it.medicationId }.toSet()
        return data.copy(medications = data.medications.map { med ->
            var updated = med
            if (updated.dosage.isBlank()) updated = updated.copy(dosage = latestDosage[med.id].orEmpty())
            if (!updated.scheduleEnabled) {
                val enabled = updated.id in openMedicationIds || updated.schedulePaused ||
                    (updated.archived && updated.defaultQuantity == null && updated.id in scheduledMedicationIds)
                if (enabled) updated = updated.copy(scheduleEnabled = true)
            }
            updated
        })
    }

    private fun envelope(bytes: ByteArray): Envelope {
        require(bytes.size in 1..MAX_BYTES)
        val value = json.decodeFromString<Envelope>(bytes.decodeToString(throwOnInvalidSequence = true))
        require(value.format == FORMAT && value.version in 1..VERSION)
        require((value.salt == null) == (value.nonce == null))
        return value
    }

    private fun cipher(mode: Int, password: String, salt: ByteArray, nonce: ByteArray, version: Int): Cipher {
        require(salt.size == 16 && nonce.size == 12)
        val spec = PBEKeySpec(password.toCharArray(), salt, ITERATIONS, 256)
        val key = try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
        return try {
            Cipher.getInstance("AES/GCM/NoPadding").apply {
                init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce))
                updateAAD("$FORMAT/$version".encodeToByteArray())
            }
        } finally {
            key.fill(0)
        }
    }

    private fun digest(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes)
    private fun encode(bytes: ByteArray): String = Base64.encodeToString(bytes, Base64.NO_WRAP)
    private fun decodeText(text: String): ByteArray = Base64.decode(text, Base64.NO_WRAP)
    private fun uuid(id: String) = validRecordUuid(id)

    private fun identity(name: String, color: Int) {
        require(name.isNotBlank() && name.length <= MAX_NAME_LENGTH && color in 0 until MEDICATION_COLOR_COUNT)
    }

    private fun prescription(dosage: String, quantity: Long) {
        require(dosage.length <= MAX_DOSAGE_LENGTH && quantity in 1..MAX_QUANTITY)
    }

    fun validate(data: BackupData) {
        val meds = data.medications.associateBy { it.id }
        require(meds.size == data.medications.size)
        meds.values.forEach {
            require(uuid(it.id) && it.notes.length <= MAX_NOTES_LENGTH)
            require(validDosage(it.dosage) && validExpiryDate(it.expiresOn))
            identity(it.name, it.color)
            require(it.sortOrder == null || it.sortOrder >= 0)
            require(it.lastPackageSize == null || it.lastPackageSize in PACKAGE_SIZES)
            require(it.threshold == null || it.threshold in 0..MAX_QUANTITY)
            require(it.defaultQuantity == null || it.defaultQuantity in 1..MAX_QUANTITY)
            require(it.pauseUntilDay == null || it.pauseUntilDay in firstDay..lastDay)
            require(it.repeats == null || it.repeats in REPEAT_COUNTS)
            require(it.repeatMinutes == null || it.repeatMinutes in 5..60)
        }

        require(data.schedules.map { it.id }.toSet().size == data.schedules.size)
        val wallRange = wallMinute(firstDay, 0)..wallMinute(lastDay, 1439)
        data.schedules.forEach {
            require(uuid(it.id) && it.medicationId in meds)
            identity(it.name, it.color)
            prescription(it.dosage, it.quantity)
            require(it.startDay in firstDay..lastDay && (it.endDay == null || it.endDay in it.startDay..lastDay))
            require(it.courseDays == null || (it.endDay != null && courseEndDay(it.startDay, it.courseDays) == it.endDay))
            require(it.intervalDays in 1..365)
            require(it.weekdays in 1..127 && it.minutes.isNotEmpty() && it.minutes == it.minutes.distinct().sorted())
            require(it.minutes.all { minute -> minute in 0..1439 })
            require(it.quantities.keys.all { minute -> minute in it.minutes })
            require(it.quantities.values.all { quantity -> quantity in 1..MAX_QUANTITY })
            require(it.effectiveFrom in wallRange)
            require(it.effectiveUntil == null || it.effectiveUntil in it.effectiveFrom..wallRange.last)
        }
        val schedulesByMedication = data.schedules.groupBy { it.medicationId }
        schedulesByMedication.forEach { (medicationId, revisions) ->
            val ordered = revisions.sortedWith(compareBy({ it.effectiveFrom }, { it.effectiveUntil ?: Long.MAX_VALUE }))
            require(ordered.zipWithNext().all { (a, b) -> a.effectiveUntil?.let { it <= b.effectiveFrom } == true })
            val med = meds.getValue(medicationId)
            if (med.archived || med.schedulePaused) require(ordered.last().effectiveUntil != null)
        }
        meds.values.forEach { med ->
            if (!med.scheduleEnabled) {
                val revisions = schedulesByMedication[med.id].orEmpty()
                require(!med.schedulePaused && revisions.none { it.effectiveUntil == null })
            }
        }

        val stockEntries = data.stock.associateBy { it.seq }
        require(stockEntries.size == data.stock.size)
        val balances = mutableMapOf<String, Long>()
        data.stock.sortedBy { it.seq }.forEach {
            require(it.seq > 0 && it.seq < Long.MAX_VALUE && it.medicationId in meds && it.recordedAt in timestamps)
            val previous = balances[it.medicationId] ?: 0
            require(Math.addExact(previous, it.delta) == it.balance)
            when (it.kind) {
                StockKind.ADD -> require(it.delta in 1..MAX_QUANTITY && it.eventId == null)
                StockKind.COUNT -> require(it.balance in 0..MAX_QUANTITY && it.eventId == null)
                StockKind.TAKEN -> require(it.delta in -MAX_QUANTITY..-1 && validEventId(it.eventId, it.medicationId))
                StockKind.UNDO -> require(it.delta in 0..MAX_QUANTITY && validEventId(it.eventId, it.medicationId))
            }
            balances[it.medicationId] = it.balance
        }
        meds.values.forEach { require(it.stock == (balances[it.id] ?: 0L)) }

        require(data.marks.map { it.id }.toSet().size == data.marks.size)
        val debits = mutableSetOf<Long>()
        data.marks.forEach {
            val event = it.event
            require(it.medicationId in meds && event.medicationId == it.medicationId)
            require(it.id == event.id && it.day == event.day && it.day in firstDay..lastDay && event.minute in 0..1439)
            identity(event.name, event.color)
            prescription(event.dosage, event.quantity)
            require(it.plannedAt in timestamps && it.recordedAt in timestamps)
            require(if (it.kind == MarkKind.TAKEN) it.actualAt != null && it.actualAt in timestamps else it.actualAt == null && it.debitId == null)
            if (event.recordKey != null) {
                require(it.kind == MarkKind.TAKEN && it.actualAt == it.plannedAt)
                require(validAdHocId(event.recordKey, it.medicationId))
            }
            it.debitId?.let { seq ->
                val change = requireNotNull(stockEntries[seq])
                require(debits.add(seq) && change.medicationId == it.medicationId && change.eventId == it.id)
                require(change.kind == StockKind.TAKEN && change.delta == -event.quantity)
            }
        }
        require(data.cabinet.map { it.id }.toSet().size == data.cabinet.size)
        data.cabinet.forEach { require(validCabinetItem(it)) }

        require(data.doctors.map { it.id }.toSet().size == data.doctors.size)
        data.doctors.forEach { require(validDoctorItem(it)) }
        val doctorIds = data.doctors.map { it.id }.toSet()
        require(data.appointments.map { it.id }.toSet().size == data.appointments.size)
        data.appointments.forEach {
            require(uuid(it.id) && (it.doctorId == null || it.doctorId in doctorIds))
            require(it.day in firstDay..lastDay && it.minute in 0..1439 && it.notes.length <= MAX_NOTES_LENGTH)
            require(it.title.length <= MAX_TITLE_LENGTH && (it.doctorId != null || it.title.isNotBlank()))
            require(it.dayNotifiedAt == null || it.dayNotifiedAt in timestamps)
            require(it.soonNotifiedAt == null || it.soonNotifiedAt in timestamps)
            require(it.visitNotifiedAt == null || it.visitNotifiedAt in timestamps)
            require(it.dayNoticeMinute == null || it.dayNoticeMinute in 0..1439)
            require(it.leadMinutes in APPOINTMENT_LEAD_MINUTES)
        }

        val prefs = data.preferences
        require(prefs.id == 0 && prefs.repeats in REPEAT_COUNTS && prefs.repeatMinutes in 5..60 && prefs.snoozeMinutes in 5..60 && validReminderSound(prefs.reminderSoundUri) && validAppointmentSound(prefs.appointmentSoundUri) && prefs.soundPlays in SOUND_PLAY_COUNTS)
    }

    private fun validEventId(id: String?, med: String): Boolean {
        val parts = id?.split('/') ?: return false
        if (parts.size != 3 || parts[0] != med) return false
        if (parts[1] == "ad-hoc") return uuid(parts[2])
        return parts[1].toLongOrNull()?.let { it in firstDay..lastDay } == true &&
            parts[2].toIntOrNull()?.let { it in 0..1439 } == true
    }

    private fun validAdHocId(id: String, med: String): Boolean {
        val parts = id.split('/')
        return parts.size == 3 && parts[0] == med && parts[1] == "ad-hoc" && uuid(parts[2])
    }
}
