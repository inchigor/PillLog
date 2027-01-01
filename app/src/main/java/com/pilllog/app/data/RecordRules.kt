package com.pilllog.app.data

import java.time.LocalDate
import java.util.UUID

const val MAX_NAME_LENGTH = 80
const val MAX_TITLE_LENGTH = 80
const val MAX_NOTES_LENGTH = 2000
const val MAX_DOSAGE_LENGTH = 120
const val MAX_SPECIALTY_LENGTH = 120
const val MAX_CLINIC_LENGTH = 120
const val MAX_ADDRESS_LENGTH = 200
const val MAX_PHONE_LENGTH = 40

/** A stored preference value meaning the appointment reminder itself is silent. */
const val SILENT_SOUND = "silent"

internal val RECORD_FIRST_DAY: Long = LocalDate.of(1900, 1, 1).toEpochDay()
internal val RECORD_LAST_DAY: Long = LocalDate.of(9999, 12, 31).toEpochDay()
internal val RECORD_TIMESTAMPS = -2_209_075_200_000L..253_402_300_799_999L

internal fun validRecordUuid(id: String): Boolean =
    runCatching { UUID.fromString(id).toString() == id }.getOrDefault(false)

internal fun validDosage(text: String): Boolean = text.length <= MAX_DOSAGE_LENGTH
internal fun validExpiryDate(day: Long?): Boolean = day == null || day in RECORD_FIRST_DAY..RECORD_LAST_DAY

fun validAppointmentSound(uri: String?): Boolean =
    uri == null || uri == SILENT_SOUND || validReminderSound(uri)

/** Shared limits for cabinet records, used by the editor, repository and backup validator. */
internal fun validCabinetItem(item: CabinetItem): Boolean =
    validRecordUuid(item.id) &&
        item.name.isNotBlank() && item.name.length <= MAX_NAME_LENGTH &&
        item.color in 0 until MEDICATION_COLOR_COUNT &&
        item.quantity in 0..MAX_QUANTITY &&
        validExpiryDate(item.expiresOn) &&
        item.notes.length <= MAX_NOTES_LENGTH &&
        validDosage(item.dosage) &&
        item.createdAt in RECORD_TIMESTAMPS &&
        (item.expiryNotifiedOn == null || item.expiryNotifiedOn in RECORD_FIRST_DAY..RECORD_LAST_DAY) &&
        (item.sortOrder == null || item.sortOrder >= 0)

/** Shared limits for doctor records, used by the editor, repository and backup validator. */
internal fun validDoctorItem(item: Doctor): Boolean =
    validRecordUuid(item.id) &&
        item.name.isNotBlank() && item.name.length <= MAX_NAME_LENGTH &&
        item.specialty.length <= MAX_SPECIALTY_LENGTH &&
        item.clinic.length <= MAX_CLINIC_LENGTH &&
        item.address.length <= MAX_ADDRESS_LENGTH &&
        item.phone.length <= MAX_PHONE_LENGTH &&
        item.notes.length <= MAX_NOTES_LENGTH
