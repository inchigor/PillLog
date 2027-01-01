package com.pilllog.app.data

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Insert
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.Update
import androidx.room.TypeConverters
import androidx.room.Upsert
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.json.Json

class Converters {
    @TypeConverter fun minutesToString(value: List<Int>): String = value.joinToString(",")
    @TypeConverter fun stringToMinutes(value: String): List<Int> =
        if (value.isEmpty()) emptyList() else value.split(',').map(String::toInt)
    @TypeConverter fun eventToString(value: Event): String = Json.encodeToString(value)
    @TypeConverter fun stringToEvent(value: String): Event = Json.decodeFromString(value)
    @TypeConverter fun quantitiesToString(value: Map<Int, Long>): String = Json.encodeToString(value)
    @TypeConverter fun stringToQuantities(value: String): Map<Int, Long> =
        if (value.isBlank()) emptyMap() else Json.decodeFromString(value)
}

@Dao
interface PillDao {
    @Query("SELECT * FROM Medication ORDER BY sortOrder IS NULL, sortOrder, name COLLATE NOCASE, id") fun observeMedications(): Flow<List<Medication>>
    @Query("SELECT * FROM Medication") suspend fun medications(): List<Medication>
    @Query("SELECT * FROM Medication WHERE id = :id") suspend fun medication(id: String): Medication?
    @Upsert suspend fun saveMedication(value: Medication)
    @Insert suspend fun insertMedications(values: List<Medication>)
    @Query("DELETE FROM Medication") suspend fun clearMedications()
    @Query("DELETE FROM Medication WHERE id = :id") suspend fun deleteMedication(id: String)

    @Query("SELECT * FROM Schedule WHERE startDay <= :last AND (endDay IS NULL OR endDay >= :first) AND effectiveFrom < (:last + 1) * 1440 AND (effectiveUntil IS NULL OR effectiveUntil > :first * 1440)")
    fun observeSchedules(first: Long, last: Long): Flow<List<Schedule>>
    @Query("SELECT * FROM Schedule WHERE startDay <= :last AND (endDay IS NULL OR endDay >= :first) AND effectiveFrom < (:last + 1) * 1440 AND (effectiveUntil IS NULL OR effectiveUntil > :first * 1440)")
    suspend fun schedules(first: Long, last: Long): List<Schedule>
    @Query("""SELECT s.* FROM Schedule s WHERE s.rowid = (
        SELECT rowid FROM Schedule WHERE medicationId = s.medicationId
        ORDER BY effectiveUntil IS NULL DESC, effectiveFrom DESC, rowid DESC LIMIT 1)""")
    fun observeLatestSchedules(): Flow<List<Schedule>>
    @Query("SELECT * FROM Schedule WHERE medicationId = :id AND effectiveUntil IS NULL")
    suspend fun currentSchedule(id: String): Schedule?
    @Query("SELECT * FROM Schedule ORDER BY rowid") suspend fun schedules(): List<Schedule>
    @Query("SELECT * FROM Schedule WHERE medicationId = :id ORDER BY effectiveUntil IS NULL DESC, effectiveFrom DESC, rowid DESC LIMIT 1")
    suspend fun latestSchedule(id: String): Schedule?
    @Query("SELECT * FROM Schedule WHERE effectiveUntil IS NULL") suspend fun currentSchedules(): List<Schedule>
    @Query("UPDATE Schedule SET effectiveUntil = MAX(effectiveFrom, :until) WHERE id = :id")
    suspend fun closeSchedule(id: String, until: Long)
    @Insert suspend fun insertSchedules(values: List<Schedule>)
    @Update suspend fun updateSchedule(value: Schedule)
    @Query("DELETE FROM Schedule") suspend fun clearSchedules()
    @Query("DELETE FROM Schedule WHERE medicationId = :id") suspend fun deleteScheduleForMedication(id: String)

    @Query("SELECT * FROM EventMark WHERE day BETWEEN :first AND :last")
    fun observeMarks(first: Long, last: Long): Flow<List<EventMark>>
    @Query("SELECT * FROM EventMark WHERE day BETWEEN :first AND :last")
    suspend fun marks(first: Long, last: Long): List<EventMark>
    @Query("SELECT * FROM EventMark") suspend fun marks(): List<EventMark>
    @Query("SELECT medicationId, MAX(plannedAt) AS lastAt FROM EventMark GROUP BY medicationId")
    fun observeLastMarks(): Flow<List<LastMark>>
    @Query("SELECT id FROM EventMark WHERE day >= :day") fun observeMarkIdsFrom(day: Long): Flow<List<String>>
    @Query("SELECT id FROM EventMark WHERE day >= :day") suspend fun markIdsFrom(day: Long): List<String>
    @Query("SELECT * FROM EventMark WHERE id = :id") suspend fun mark(id: String): EventMark?
    @Insert suspend fun insertMarks(values: List<EventMark>)
    @Query("DELETE FROM EventMark WHERE id = :id") suspend fun deleteMark(id: String)
    @Query("DELETE FROM EventMark") suspend fun clearMarks()
    @Query("DELETE FROM EventMark WHERE medicationId = :id") suspend fun deleteEventMarkForMedication(id: String)

    @Query("SELECT * FROM StockChange WHERE medicationId = :id ORDER BY seq DESC")
    fun observeStock(id: String): Flow<List<StockChange>>
    @Query("SELECT * FROM StockChange ORDER BY seq") suspend fun stock(): List<StockChange>
    @Query("SELECT * FROM StockChange WHERE seq = :seq") suspend fun stockChange(seq: Long): StockChange
    @Query("SELECT MAX(seq) FROM StockChange WHERE medicationId = :id AND kind = 'COUNT'")
    suspend fun lastCount(id: String): Long?
    @Insert suspend fun insertStock(values: List<StockChange>)
    @Insert suspend fun insertStock(value: StockChange): Long
    @Query("DELETE FROM StockChange") suspend fun clearStock()
    @Query("DELETE FROM StockChange WHERE medicationId = :id") suspend fun deleteStockChangeForMedication(id: String)

    @Query("SELECT * FROM Preferences WHERE id = 0") fun observePreferences(): Flow<Preferences?>
    @Query("SELECT * FROM Preferences WHERE id = 0") suspend fun preferences(): Preferences?
    @Upsert suspend fun savePreferences(value: Preferences)

    @Query("SELECT * FROM Delivery") suspend fun deliveries(): List<Delivery>
    @Query("SELECT * FROM Delivery WHERE eventId = :id") suspend fun delivery(id: String): Delivery?
    @Upsert suspend fun saveDelivery(value: Delivery)
    @Query("DELETE FROM Delivery WHERE eventId = :id") suspend fun deleteDelivery(id: String)
    @Query("DELETE FROM Delivery WHERE substr(eventId, 1, length(:id) + 1) = :id || '/'")
    suspend fun deleteDeliveriesForMedication(id: String)
    @Query("DELETE FROM Delivery WHERE day < :day") suspend fun pruneDeliveries(day: Long)
    @Query("DELETE FROM Delivery") suspend fun clearDeliveries()

    @Query("SELECT * FROM CourseNotice") suspend fun courseNotices(): List<CourseNotice>
    @Upsert suspend fun saveCourseNotice(value: CourseNotice)
    @Query("DELETE FROM CourseNotice WHERE noticeKey LIKE :medicationId || '/%'")
    suspend fun deleteCourseNoticesForMedication(medicationId: String)
    @Query("DELETE FROM CourseNotice") suspend fun clearCourseNotices()

    @Query("SELECT * FROM CabinetItem ORDER BY expiresOn IS NULL, expiresOn, name COLLATE NOCASE, id")
    fun observeCabinet(): Flow<List<CabinetItem>>
    @Query("SELECT * FROM CabinetItem") suspend fun cabinetItems(): List<CabinetItem>
    @Query("SELECT * FROM CabinetItem WHERE id = :id") suspend fun cabinetItem(id: String): CabinetItem?
    @Upsert suspend fun saveCabinetItem(value: CabinetItem)
    @Insert suspend fun insertCabinet(values: List<CabinetItem>)
    @Query("DELETE FROM CabinetItem WHERE id = :id") suspend fun deleteCabinetItem(id: String)
    @Query("DELETE FROM CabinetItem") suspend fun clearCabinet()
    @Query("UPDATE CabinetItem SET expiryNotifiedOn = :day WHERE id IN (:ids)")
    suspend fun markCabinetNotified(ids: List<String>, day: Long)

    @Query("SELECT * FROM Doctor ORDER BY name COLLATE NOCASE, id") fun observeDoctors(): Flow<List<Doctor>>
    @Query("SELECT * FROM Doctor") suspend fun doctors(): List<Doctor>
    @Query("SELECT * FROM Doctor WHERE id = :id") suspend fun doctor(id: String): Doctor?
    @Upsert suspend fun saveDoctor(value: Doctor)
    @Insert suspend fun insertDoctors(values: List<Doctor>)
    @Query("DELETE FROM Doctor WHERE id = :id") suspend fun deleteDoctor(id: String)
    @Query("DELETE FROM Doctor") suspend fun clearDoctors()

    @Query("SELECT * FROM Appointment ORDER BY day, minute, id") fun observeAppointments(): Flow<List<Appointment>>
    @Query("SELECT * FROM Appointment") suspend fun appointments(): List<Appointment>
    @Query("SELECT * FROM Appointment WHERE id = :id") suspend fun appointment(id: String): Appointment?
    @Query("SELECT * FROM Appointment WHERE doctorId = :id") suspend fun appointmentsForDoctor(id: String): List<Appointment>
    @Upsert suspend fun saveAppointment(value: Appointment)
    @Insert suspend fun insertAppointments(values: List<Appointment>)
    @Query("DELETE FROM Appointment WHERE id = :id") suspend fun deleteAppointment(id: String)
    @Query("DELETE FROM Appointment WHERE doctorId = :id") suspend fun deleteAppointmentsForDoctor(id: String)
    @Query("DELETE FROM Appointment") suspend fun clearAppointments()
}

@Database(
    entities = [Medication::class, Schedule::class, EventMark::class, StockChange::class, Preferences::class,
        Delivery::class, CourseNotice::class, CabinetItem::class, Doctor::class, Appointment::class],
    version = 15,
    exportSchema = true,
)
@TypeConverters(Converters::class)
abstract class PillDatabase : RoomDatabase() {
    abstract fun dao(): PillDao
}

val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE Preferences ADD COLUMN ongoingReminders INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE Preferences ADD COLUMN confirmIntake INTEGER NOT NULL DEFAULT 1")
    }
}

val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE Medication ADD COLUMN iconShape TEXT")
        db.execSQL("ALTER TABLE Medication ADD COLUMN lastPackageSize INTEGER")
        db.execSQL("ALTER TABLE Schedule ADD COLUMN iconShape TEXT")
        db.execSQL("ALTER TABLE Schedule ADD COLUMN courseDays INTEGER")
        db.execSQL("ALTER TABLE Preferences ADD COLUMN popupReminders INTEGER NOT NULL DEFAULT 0")
    }
}

val MIGRATION_3_4 = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE Preferences ADD COLUMN reminderSoundUri TEXT")
    }
}

val MIGRATION_4_5 = object : Migration(4, 5) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE Medication ADD COLUMN schedulePaused INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE Medication ADD COLUMN sortOrder INTEGER")
    }
}

val MIGRATION_5_6 = object : Migration(5, 6) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE Preferences ADD COLUMN soundPlays INTEGER NOT NULL DEFAULT 1")
        db.execSQL("ALTER TABLE Preferences ADD COLUMN snoozeOnDismiss INTEGER NOT NULL DEFAULT 0")
    }
}

val MIGRATION_6_7 = object : Migration(6, 7) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE Medication ADD COLUMN lowStockNotified INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE Preferences ADD COLUMN lowStockAlerts INTEGER NOT NULL DEFAULT 0")
    }
}

val MIGRATION_7_8 = object : Migration(7, 8) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE Medication ADD COLUMN defaultQuantity INTEGER")
        db.execSQL("ALTER TABLE Schedule ADD COLUMN intervalDays INTEGER NOT NULL DEFAULT 1")
        db.execSQL("ALTER TABLE Schedule ADD COLUMN quantities TEXT NOT NULL DEFAULT '{}'")
        db.execSQL("ALTER TABLE Preferences ADD COLUMN courseEndAlerts INTEGER NOT NULL DEFAULT 0")
        db.execSQL("""CREATE TABLE IF NOT EXISTS `CourseNotice` (
            `noticeKey` TEXT NOT NULL,
            `notifiedAt` INTEGER NOT NULL,
            PRIMARY KEY(`noticeKey`)
        )""")
    }
}

val MIGRATION_8_9 = object : Migration(8, 9) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE Medication ADD COLUMN pauseUntilDay INTEGER")
    }
}

val MIGRATION_9_10 = object : Migration(9, 10) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("""CREATE TABLE IF NOT EXISTS `CabinetItem` (
            `id` TEXT NOT NULL,
            `name` TEXT NOT NULL,
            `form` TEXT NOT NULL,
            `color` INTEGER NOT NULL,
            `quantity` INTEGER NOT NULL,
            `expiresOn` INTEGER,
            `notes` TEXT NOT NULL,
            `createdAt` INTEGER NOT NULL,
            `expiryNotifiedOn` INTEGER,
            `sortOrder` INTEGER,
            PRIMARY KEY(`id`)
        )""")
        db.execSQL("ALTER TABLE Preferences ADD COLUMN cabinetExpiryAlerts INTEGER NOT NULL DEFAULT 1")
    }
}

val MIGRATION_10_11 = object : Migration(10, 11) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE CabinetItem ADD COLUMN dosage TEXT NOT NULL DEFAULT ''")
    }
}

val MIGRATION_11_12 = object : Migration(11, 12) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("""CREATE TABLE IF NOT EXISTS `Doctor` (
            `id` TEXT NOT NULL,
            `name` TEXT NOT NULL,
            `specialty` TEXT NOT NULL,
            `clinic` TEXT NOT NULL,
            `phone` TEXT NOT NULL,
            `address` TEXT NOT NULL,
            `notes` TEXT NOT NULL,
            PRIMARY KEY(`id`)
        )""")
        db.execSQL("""CREATE TABLE IF NOT EXISTS `Appointment` (
            `id` TEXT NOT NULL,
            `doctorId` TEXT NOT NULL,
            `day` INTEGER NOT NULL,
            `minute` INTEGER NOT NULL,
            `notes` TEXT NOT NULL,
            `attended` INTEGER,
            `dayNotifiedAt` INTEGER,
            `soonNotifiedAt` INTEGER,
            `dayNoticeMinute` INTEGER,
            `leadMinutes` INTEGER NOT NULL,
            PRIMARY KEY(`id`),
            FOREIGN KEY(`doctorId`) REFERENCES `Doctor`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
        )""")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_Appointment_doctorId` ON `Appointment` (`doctorId`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_Appointment_day` ON `Appointment` (`day`)")
        db.execSQL("ALTER TABLE Preferences ADD COLUMN appointmentAlerts INTEGER NOT NULL DEFAULT 1")
    }
}

val MIGRATION_12_13 = object : Migration(12, 13) {
    override fun migrate(db: SupportSQLiteDatabase) {
        // A visit may belong to no saved doctor, and then carries its own title.
        db.execSQL("""CREATE TABLE IF NOT EXISTS `Appointment_new` (
            `id` TEXT NOT NULL,
            `doctorId` TEXT,
            `day` INTEGER NOT NULL,
            `minute` INTEGER NOT NULL,
            `notes` TEXT NOT NULL,
            `attended` INTEGER,
            `dayNotifiedAt` INTEGER,
            `soonNotifiedAt` INTEGER,
            `dayNoticeMinute` INTEGER,
            `leadMinutes` INTEGER NOT NULL,
            `title` TEXT NOT NULL,
            PRIMARY KEY(`id`),
            FOREIGN KEY(`doctorId`) REFERENCES `Doctor`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
        )""")
        db.execSQL("""INSERT INTO `Appointment_new`
            (id,doctorId,day,minute,notes,attended,dayNotifiedAt,soonNotifiedAt,dayNoticeMinute,leadMinutes,title)
            SELECT id,doctorId,day,minute,notes,attended,dayNotifiedAt,soonNotifiedAt,dayNoticeMinute,leadMinutes,''
            FROM `Appointment`""")
        db.execSQL("DROP TABLE `Appointment`")
        db.execSQL("ALTER TABLE `Appointment_new` RENAME TO `Appointment`")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_Appointment_doctorId` ON `Appointment` (`doctorId`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_Appointment_day` ON `Appointment` (`day`)")
    }
}

val MIGRATION_13_14 = object : Migration(13, 14) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE Appointment ADD COLUMN visitNotice INTEGER NOT NULL DEFAULT 1")
        db.execSQL("ALTER TABLE Appointment ADD COLUMN visitNotifiedAt INTEGER")
        db.execSQL("ALTER TABLE Preferences ADD COLUMN appointmentSoundUri TEXT")
    }
}

val MIGRATION_14_15 = object : Migration(14, 15) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE Medication ADD COLUMN dosage TEXT NOT NULL DEFAULT ''")
        db.execSQL("ALTER TABLE Medication ADD COLUMN expiresOn INTEGER")
        db.execSQL("ALTER TABLE Medication ADD COLUMN scheduleEnabled INTEGER NOT NULL DEFAULT 0")
        db.execSQL("""UPDATE Medication SET dosage = COALESCE((
            SELECT s.dosage FROM Schedule s
            WHERE s.medicationId = Medication.id
            ORDER BY s.effectiveUntil IS NULL DESC, s.effectiveFrom DESC, s.rowid DESC
            LIMIT 1
        ), '') WHERE dosage = ''""")
        db.execSQL("""UPDATE Medication SET scheduleEnabled = CASE WHEN
            EXISTS (SELECT 1 FROM Schedule s WHERE s.medicationId = Medication.id AND s.effectiveUntil IS NULL)
            OR schedulePaused = 1
            OR (archived = 1 AND defaultQuantity IS NULL
                AND EXISTS (SELECT 1 FROM Schedule s WHERE s.medicationId = Medication.id))
            THEN 1 ELSE 0 END""")
    }
}
