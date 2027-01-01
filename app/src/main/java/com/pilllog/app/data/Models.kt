package com.pilllog.app.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import kotlinx.serialization.Serializable
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

enum class Form { CAPSULE, TABLET, DROPS, SPRAY, INJECTION, OTHER, MILLILITER, SACHET, GRAM, SCOOP }

private const val AD_HOC_SEGMENT = "ad-hoc"

fun adHocEventId(medicationId: String): String =
    "$medicationId/$AD_HOC_SEGMENT/${java.util.UUID.randomUUID()}"
enum class IconShape {
    CAPSULE, ROUND, SCORED, OVAL, OBLONG, DRAGEE, DROPS, SPRAY, INJECTION, POWDER, SOLUTION, BOTTLE, SCOOP, OTHER
}

val Form.defaultIcon: IconShape get() = when (this) {
    Form.CAPSULE -> IconShape.CAPSULE
    Form.TABLET -> IconShape.SCORED
    Form.DROPS -> IconShape.DROPS
    Form.SPRAY -> IconShape.SPRAY
    Form.INJECTION -> IconShape.INJECTION
    Form.OTHER -> IconShape.OTHER
    Form.MILLILITER -> IconShape.SOLUTION
    Form.SACHET, Form.GRAM -> IconShape.POWDER
    Form.SCOOP -> IconShape.SCOOP
}

const val MEDICATION_COLOR_COUNT = 40
val PACKAGE_SIZES = listOf(10, 20, 30, 60)
/** Lead times offered for a visit notice, in minutes; 0 turns the notice off. */
val APPOINTMENT_LEAD_MINUTES = listOf(0, 15, 30, 60, 120, 180, 360, 720)

fun courseEndDay(start: Long, days: Int): Long? {
    if (days <= 0) return null
    return (start + days - 1L).takeIf { it <= LocalDate.of(9999, 12, 31).toEpochDay() }
}

val SOUND_PLAY_COUNTS = listOf(1, 2, 3, 5, 10)

const val UNLIMITED_REPEATS = -1
val REPEAT_COUNTS = listOf(0, 1, 2, 3, 5, 10, 15, 20, UNLIMITED_REPEATS)
val REPEAT_INTERVALS = listOf(5, 10, 15, 20, 30, 60)
val SNOOZE_INTERVALS = listOf(5, 10, 15, 20, 30, 45, 60)

fun validReminderSound(uri: String?): Boolean =
    uri == null || (uri.startsWith("content://") && uri.length <= 2048 &&
        !android.net.Uri.parse(uri).authority.isNullOrBlank())

enum class MarkKind { TAKEN, SKIPPED }
enum class StockKind { ADD, COUNT, TAKEN, UNDO }
enum class ThemeMode { SYSTEM, LIGHT, DARK }
enum class AlertMode { DEFAULT, SOUND_VIBRATION, SOUND, VIBRATION, SILENT }

@Serializable
@Entity
data class Medication(
    @PrimaryKey val id: String,
    val name: String,
    val form: Form,
    val color: Int,
    val notes: String = "",
    val archived: Boolean = false,
    val paused: Boolean = false,
    val stockEnabled: Boolean = false,
    val stock: Long = 0,
    val threshold: Long? = null,
    val alertMode: AlertMode = AlertMode.DEFAULT,
    val repeats: Int? = null,
    val repeatMinutes: Int? = null,
    val iconShape: IconShape? = null,
    val lastPackageSize: Int? = null,
    @ColumnInfo(defaultValue = "0") val schedulePaused: Boolean = false,
    val sortOrder: Int? = null,
    val defaultQuantity: Long? = null,
    val pauseUntilDay: Long? = null,
    @kotlinx.serialization.Transient
    @ColumnInfo(defaultValue = "0") val lowStockNotified: Boolean = false,
    @ColumnInfo(defaultValue = "") val dosage: String = "",
    val expiresOn: Long? = null,
    @ColumnInfo(defaultValue = "0") val scheduleEnabled: Boolean = false,
)

val Medication.isLowStock: Boolean
    get() = stockEnabled && threshold?.let { stock <= it } == true

fun Medication.notificationsPausedOn(day: Long): Boolean =
    paused || pauseUntilDay?.let { day <= it } == true

@Serializable
@Entity(
    foreignKeys = [ForeignKey(
        entity = Medication::class,
        parentColumns = ["id"],
        childColumns = ["medicationId"],
    )],
    indices = [Index("medicationId")],
)
data class Schedule(
    @PrimaryKey val id: String,
    val medicationId: String,
    val name: String,
    val form: Form,
    val color: Int,
    val dosage: String,
    val quantity: Long,
    val startDay: Long,
    val endDay: Long?,
    val weekdays: Int,
    val minutes: List<Int>,
    val effectiveFrom: Long,
    val effectiveUntil: Long? = null,
    val iconShape: IconShape? = null,
    val courseDays: Int? = null,
    val intervalDays: Int = 1,
    val quantities: Map<Int, Long> = emptyMap(),
) {
    fun quantityAt(minute: Int): Long = quantities[minute] ?: quantity

    fun occurrences(day: Long): List<Event> {
        if (day < startDay || (endDay != null && day > endDay)) return emptyList()
        val interval = intervalDays.coerceAtLeast(1)
        if (interval > 1 && Math.floorMod(day - startDay, interval.toLong()) != 0L) return emptyList()
        val date = LocalDate.ofEpochDay(day)
        if (weekdays and (1 shl (date.dayOfWeek.value - 1)) == 0) return emptyList()
        return minutes.mapNotNull { minute ->
            val wall = wallMinute(day, minute)
            if (wall < effectiveFrom || (effectiveUntil != null && wall >= effectiveUntil)) null
            else Event(medicationId, name, form, color, dosage, quantityAt(minute), day, minute, iconShape)
        }
    }
}

@Serializable
data class Event(
    val medicationId: String,
    val name: String,
    val form: Form,
    val color: Int,
    val dosage: String,
    val quantity: Long,
    val day: Long,
    val minute: Int,
    val iconShape: IconShape? = null,
    val recordKey: String? = null,
) {
    val id get() = recordKey ?: "$medicationId/$day/$minute"
    val isAdHoc get() = recordKey != null
    val dateTime get() = LocalDate.ofEpochDay(day).atTime(LocalTime.ofSecondOfDay(minute * 60L))
    fun timestamp(zone: ZoneId = ZoneId.systemDefault()) = dateTime.atZone(zone).toInstant().toEpochMilli()

    fun canConfirmAt(at: Long, allowEarlyToday: Boolean = false): Boolean {
        val today = localDateTime(at).toLocalDate().toEpochDay()
        return day <= today && (timestamp() <= at || (allowEarlyToday && day == today))
    }
}

@Serializable
@Entity(
    foreignKeys = [ForeignKey(
        entity = Medication::class,
        parentColumns = ["id"],
        childColumns = ["medicationId"],
    )],
    indices = [Index("medicationId"), Index("day")],
)
data class EventMark(
    @PrimaryKey val id: String,
    val medicationId: String,
    val day: Long,
    val event: Event,
    val plannedAt: Long,
    val kind: MarkKind,
    val actualAt: Long?,
    val recordedAt: Long,
    val debitId: Long? = null,
)

/** The newest mark of each medication, for "last taken" lines. Not a table. */
data class LastMark(val medicationId: String, val lastAt: Long)

@Serializable
@Entity(
    foreignKeys = [ForeignKey(
        entity = Medication::class,
        parentColumns = ["id"],
        childColumns = ["medicationId"],
    )],
    indices = [Index("medicationId")],
)
data class StockChange(
    @PrimaryKey(autoGenerate = true) val seq: Long = 0,
    val medicationId: String,
    val kind: StockKind,
    val delta: Long,
    val balance: Long,
    val recordedAt: Long,
    val eventId: String? = null,
)

@Serializable
@Entity
data class Preferences(
    @PrimaryKey val id: Int = 0,
    val theme: ThemeMode = ThemeMode.SYSTEM,
    val reminders: Boolean = true,
    val sound: Boolean = true,
    val vibration: Boolean = true,
    val privateNotifications: Boolean = true,
    val repeats: Int = 1,
    val repeatMinutes: Int = 10,
    val snoozeMinutes: Int = 10,
    @ColumnInfo(defaultValue = "0") val ongoingReminders: Boolean = false,
    @ColumnInfo(defaultValue = "1") val confirmIntake: Boolean = true,
    @ColumnInfo(defaultValue = "0") val popupReminders: Boolean = false,
    val reminderSoundUri: String? = null,
    @ColumnInfo(defaultValue = "1") val soundPlays: Int = 1,
    @ColumnInfo(defaultValue = "0") val snoozeOnDismiss: Boolean = false,
    @ColumnInfo(defaultValue = "0") val lowStockAlerts: Boolean = false,
    @ColumnInfo(defaultValue = "0") val courseEndAlerts: Boolean = false,
    @ColumnInfo(defaultValue = "1") val cabinetExpiryAlerts: Boolean = true,
    @ColumnInfo(defaultValue = "1") val appointmentAlerts: Boolean = true,
    val appointmentSoundUri: String? = null,
)

@Entity
data class Delivery(
    @PrimaryKey val eventId: String,
    val day: Long,
    val sent: Int,
    val nextAt: Long?,
    val snoozed: Boolean = false,
)

@Entity
data class CourseNotice(
    @PrimaryKey val noticeKey: String,
    val notifiedAt: Long,
)

@Serializable
@Entity
data class CabinetItem(
    @PrimaryKey val id: String,
    val name: String,
    val form: Form,
    val color: Int = 0,
    val quantity: Long = 0,
    val expiresOn: Long? = null,
    val notes: String = "",
    val createdAt: Long = 0,
    val expiryNotifiedOn: Long? = null,
    val sortOrder: Int? = null,
    @ColumnInfo(defaultValue = "") val dosage: String = "",
)

/** A doctor or specialist the user visits. */
@Serializable
@Entity
data class Doctor(
    @PrimaryKey val id: String,
    val name: String,
    val specialty: String = "",
    val clinic: String = "",
    val phone: String = "",
    val address: String = "",
    val notes: String = "",
)

/** A planned visit to a doctor, marked afterwards as attended or missed. */
@Serializable
@Entity(
    foreignKeys = [ForeignKey(
        entity = Doctor::class,
        parentColumns = ["id"],
        childColumns = ["doctorId"],
        onDelete = ForeignKey.CASCADE,
    )],
    indices = [Index("doctorId"), Index("day")],
)
data class Appointment(
    @PrimaryKey val id: String,
    val doctorId: String?,
    val day: Long,
    val minute: Int,
    val notes: String = "",
    val attended: Boolean? = null,
    val dayNotifiedAt: Long? = null,
    val soonNotifiedAt: Long? = null,
    /** Minute of the day before for the first notice, null when it is off. */
    val dayNoticeMinute: Int? = 540,
    /** Minutes before the visit for the second notice, 0 when it is off. */
    val leadMinutes: Int = 120,
    /** What the visit is, for entries that are not tied to a saved doctor. */
    val title: String = "",
    /** Whether the visit itself is announced when its time comes. */
    @ColumnInfo(defaultValue = "1") val visitNotice: Boolean = true,
    val visitNotifiedAt: Long? = null,
) {
    val dateTime get() = LocalDate.ofEpochDay(day).atTime(LocalTime.ofSecondOfDay(minute * 60L))
    fun timestamp(zone: ZoneId = ZoneId.systemDefault()) = appointmentTimestamp(day, minute, zone)
    /** Clears every delivery mark when the schedule becomes due again. */
    fun withClearedNotices() = copy(dayNotifiedAt = null, soonNotifiedAt = null, visitNotifiedAt = null)
}

internal fun appointmentTimestamp(day: Long, minute: Int, zone: ZoneId = ZoneId.systemDefault()): Long =
    LocalDate.ofEpochDay(day).atTime(LocalTime.ofSecondOfDay(minute * 60L))
        .atZone(zone).toInstant().toEpochMilli()

enum class AppointmentNotice { DAY, LEAD, VISIT }

data class DayEntry(val event: Event, val mark: EventMark?, val medication: Medication?)
data class NextReminder(val entry: DayEntry, val at: Long)

fun wallMinute(day: Long, minute: Int) = day * 1440 + minute
fun LocalDateTime.wallMinute() = wallMinute(toLocalDate().toEpochDay(), hour * 60 + minute)
fun localDateTime(epochMillis: Long): LocalDateTime =
    Instant.ofEpochMilli(epochMillis).atZone(ZoneId.systemDefault()).toLocalDateTime()

const val MAX_QUANTITY = 999_999_999_999_999L
private val QUANTITY_INPUT = Regex("[0-9]{0,9}([.,][0-9]{0,6})?")

/** Keeps intermediate fractional input such as "1." or "1," while editing. */
fun validQuantityInput(text: String): Boolean = text.isEmpty() || text.matches(QUANTITY_INPUT)

fun parseQuantity(text: String): Long? {
    val cleaned = text.trim().replace(',', '.')
    if (!cleaned.matches(Regex("[0-9]{1,9}(\\.[0-9]{1,6})?"))) return null
    return runCatching { cleaned.toBigDecimal().movePointRight(6).longValueExact() }.getOrNull()
}

fun quantityString(value: Long): String = BigDecimal.valueOf(value, 6).stripTrailingZeros().toPlainString()

private val entryOrder = compareBy<DayEntry>({ it.event.day }, { it.event.minute },
    { it.medication?.sortOrder ?: Int.MAX_VALUE },
    { it.medication?.name?.lowercase() ?: it.event.name.lowercase() }, { it.event.id })

internal fun DayEntry.eligibleForReminder() = mark == null && medication?.archived == false &&
    !medication.schedulePaused && !medication.notificationsPausedOn(event.day)

internal fun nextIntake(rows: List<DayEntry>): Event? =
    upcomingIntakes(rows, 1).firstOrNull()

internal fun upcomingIntakes(rows: List<DayEntry>, limit: Int): List<Event> =
    rows.asSequence().filter { it.eligibleForReminder() }.sortedWith(entryOrder)
        .map { it.event }.distinctBy { it.id }.take(limit.coerceAtLeast(0)).toList()

fun entries(day: Long, schedules: List<Schedule>, marks: List<EventMark>, meds: Map<String, Medication>): List<DayEntry> {
    val byId = marks.filter { it.day == day }.associateBy { it.id }
    val events = schedules.flatMap { it.occurrences(day) }.associateBy { it.id }
    return (events.keys + byId.keys).map { id ->
        val mark = byId[id]
        val event = mark?.event ?: events.getValue(id)
        DayEntry(event, mark, meds[event.medicationId])
    }.sortedWith(entryOrder)
}
