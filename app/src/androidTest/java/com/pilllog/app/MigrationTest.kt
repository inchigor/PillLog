package com.pilllog.app

import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.pilllog.app.data.MIGRATION_7_8
import com.pilllog.app.data.MIGRATION_8_9
import com.pilllog.app.data.MIGRATION_9_10
import com.pilllog.app.data.MIGRATION_10_11
import com.pilllog.app.data.MIGRATION_11_12
import com.pilllog.app.data.MIGRATION_12_13
import com.pilllog.app.data.MIGRATION_13_14
import com.pilllog.app.data.MIGRATION_14_15
import com.pilllog.app.data.PillDatabase
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MigrationTest {
    @get:Rule
    val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), PillDatabase::class.java)

    @Test fun migrate7To8KeepsExistingDataAndAddsDefaults() {
        val name = "migration-7-8.db"
        val med = "11111111-1111-1111-1111-111111111111"
        val schedule = "22222222-2222-2222-2222-222222222222"
        helper.createDatabase(name, 7).apply {
                execSQL("""INSERT INTO Medication
                    (id,name,form,color,notes,archived,paused,stockEnabled,stock,threshold,alertMode,repeats,repeatMinutes,iconShape,lastPackageSize,schedulePaused,sortOrder,lowStockNotified)
                    VALUES ('$med','Fictional legacy','TABLET',0,'',0,0,1,0,NULL,'DEFAULT',NULL,NULL,NULL,NULL,0,NULL,0)""")
                execSQL("""INSERT INTO Schedule
                    (id,medicationId,name,form,color,dosage,quantity,startDay,endDay,weekdays,minutes,effectiveFrom,effectiveUntil,iconShape,courseDays)
                    VALUES ('$schedule','$med','Fictional legacy','TABLET',0,'',125000,20325,NULL,127,'480',0,NULL,NULL,NULL)""")
                execSQL("""INSERT INTO Preferences
                    (id,theme,reminders,sound,vibration,privateNotifications,repeats,repeatMinutes,snoozeMinutes)
                    VALUES (0,'SYSTEM',1,1,1,1,1,10,10)""")
                close()
            }
            helper.runMigrationsAndValidate(name, 9, true, MIGRATION_7_8, MIGRATION_8_9).use { db ->
                db.query("SELECT intervalDays, quantities FROM Schedule WHERE id = '$schedule'").use { cursor ->
                    assertEquals(true, cursor.moveToFirst())
                    assertEquals(1, cursor.getInt(0))
                    assertEquals("{}", cursor.getString(1))
                }
                db.query("SELECT defaultQuantity, pauseUntilDay FROM Medication WHERE id = '$med'").use { cursor ->
                    assertEquals(true, cursor.moveToFirst())
                    assertEquals(true, cursor.isNull(0))
                    assertEquals(true, cursor.isNull(1))
                }
                db.query("SELECT courseEndAlerts FROM Preferences WHERE id = 0").use { cursor ->
                    assertEquals(true, cursor.moveToFirst())
                    assertEquals(0, cursor.getInt(0))
                }
                db.query("SELECT COUNT(*) FROM CourseNotice").use { cursor ->
                    assertEquals(true, cursor.moveToFirst())
                    assertEquals(0, cursor.getInt(0))
                }
            }
    }

    @Test fun migrate9To10AddsCabinetAndExpiryPreference() {
        val name = "migration-9-10.db"
        helper.createDatabase(name, 9).apply {
            execSQL("""INSERT INTO Preferences
                (id,theme,reminders,sound,vibration,privateNotifications,repeats,repeatMinutes,snoozeMinutes)
                VALUES (0,'SYSTEM',1,1,1,1,1,10,10)""")
            close()
        }
        helper.runMigrationsAndValidate(name, 10, true, MIGRATION_9_10).use { db ->
            db.query("SELECT cabinetExpiryAlerts FROM Preferences WHERE id = 0").use { cursor ->
                assertEquals(true, cursor.moveToFirst())
                assertEquals(1, cursor.getInt(0))
            }
            db.query("SELECT COUNT(*) FROM CabinetItem").use { cursor ->
                assertEquals(true, cursor.moveToFirst())
                assertEquals(0, cursor.getInt(0))
            }
        }
    }

    @Test fun migrate10To11AddsDosageWithEmptyDefault() {
        val name = "migration-10-11.db"
        helper.createDatabase(name, 10).apply {
            execSQL("""INSERT INTO CabinetItem
                (id,name,form,color,quantity,expiresOn,notes,createdAt,expiryNotifiedOn,sortOrder)
                VALUES ('cabinet-1','Fictional','TABLET',3,12,NULL,'note',1000,NULL,NULL)""")
            close()
        }
        helper.runMigrationsAndValidate(name, 11, true, MIGRATION_10_11).use { db ->
            db.query("SELECT name, dosage FROM CabinetItem WHERE id = 'cabinet-1'").use { cursor ->
                assertEquals(true, cursor.moveToFirst())
                assertEquals("Fictional", cursor.getString(0))
                assertEquals("", cursor.getString(1))
            }
        }
    }

    @Test fun migrate14To15AddsMedicationDosageAndExpiryAndKeepsScheduleData() {
        val name = "migration-14-15.db"
        val scheduled = "11111111-1111-1111-1111-111111111111"
        val manual = "22222222-2222-2222-2222-222222222222"
        val schedule = "33333333-3333-3333-3333-333333333333"
        helper.createDatabase(name, 14).apply {
            execSQL("""INSERT INTO Medication
                (id,name,form,color,notes,archived,paused,stockEnabled,stock,threshold,alertMode,repeats,repeatMinutes,iconShape,lastPackageSize,schedulePaused,sortOrder,defaultQuantity,pauseUntilDay,lowStockNotified)
                VALUES ('$scheduled','Fictional scheduled','TABLET',1,'',0,0,1,125000,NULL,'DEFAULT',NULL,NULL,NULL,NULL,0,NULL,NULL,NULL,0)""")
            execSQL("""INSERT INTO Medication
                (id,name,form,color,notes,archived,paused,stockEnabled,stock,threshold,alertMode,repeats,repeatMinutes,iconShape,lastPackageSize,schedulePaused,sortOrder,defaultQuantity,pauseUntilDay,lowStockNotified)
                VALUES ('$manual','Fictional manual','TABLET',2,'',0,0,0,0,NULL,'DEFAULT',NULL,NULL,NULL,NULL,0,NULL,1000000,NULL,0)""")
            execSQL("""INSERT INTO Schedule
                (id,medicationId,name,form,color,dosage,quantity,startDay,endDay,weekdays,minutes,effectiveFrom,effectiveUntil,iconShape,courseDays,intervalDays,quantities)
                VALUES ('$schedule','$scheduled','Fictional scheduled','TABLET',1,'500 mg',125000,20325,NULL,127,'480',29313001,NULL,NULL,NULL,1,'{}')""")
            close()
        }
        helper.runMigrationsAndValidate(name, 15, true, MIGRATION_14_15).use { db ->
            db.query("SELECT dosage, expiresOn, scheduleEnabled FROM Medication WHERE id = '$scheduled'").use { cursor ->
                assertEquals(true, cursor.moveToFirst())
                assertEquals("500 mg", cursor.getString(0))
                assertEquals(true, cursor.isNull(1))
                assertEquals(1, cursor.getInt(2))
            }
            db.query("SELECT dosage, expiresOn, scheduleEnabled FROM Medication WHERE id = '$manual'").use { cursor ->
                assertEquals(true, cursor.moveToFirst())
                assertEquals("", cursor.getString(0))
                assertEquals(true, cursor.isNull(1))
                assertEquals(0, cursor.getInt(2))
            }
            db.query("SELECT dosage FROM Schedule WHERE id = '$schedule'").use { cursor ->
                assertEquals(true, cursor.moveToFirst())
                assertEquals("500 mg", cursor.getString(0))
            }
        }
    }

    @Test fun migrate13To14AddsVisitNoticeAndAppointmentSound() {
        val name = "migration-13-14.db"
        helper.createDatabase(name, 13).apply {
            execSQL("""INSERT INTO Preferences
                (id,theme,reminders,sound,vibration,privateNotifications,repeats,repeatMinutes,snoozeMinutes)
                VALUES (0,'SYSTEM',1,1,1,1,1,10,10)""")
            execSQL("""INSERT INTO Doctor (id,name,specialty,clinic,phone,address,notes)
                VALUES ('doc-1','Fictional','','','','','')""")
            execSQL("""INSERT INTO Appointment
                (id,doctorId,day,minute,notes,attended,dayNotifiedAt,soonNotifiedAt,dayNoticeMinute,leadMinutes,title)
                VALUES ('app-1','doc-1',20325,600,'',NULL,NULL,NULL,540,120,'Fictional lab')""")
            close()
        }
        helper.runMigrationsAndValidate(name, 14, true, MIGRATION_13_14).use { db ->
            db.query("SELECT visitNotice, visitNotifiedAt, title FROM Appointment WHERE id = 'app-1'").use { cursor ->
                assertEquals(true, cursor.moveToFirst())
                assertEquals(1, cursor.getInt(0))
                assertEquals(true, cursor.isNull(1))
                assertEquals("Fictional lab", cursor.getString(2))
            }
            db.query("SELECT appointmentSoundUri FROM Preferences WHERE id = 0").use { cursor ->
                assertEquals(true, cursor.moveToFirst())
                assertEquals(true, cursor.isNull(0))
            }
        }
    }

    @Test fun migrate12To13AllowsVisitsWithoutDoctor() {
        val name = "migration-12-13.db"
        val doctor = "11111111-1111-1111-1111-111111111111"
        helper.createDatabase(name, 12).apply {
            execSQL("""INSERT INTO Doctor (id,name,specialty,clinic,phone,address,notes)
                VALUES ('$doctor','Fictional','','','','','')""")
            execSQL("""INSERT INTO Appointment
                (id,doctorId,day,minute,notes,attended,dayNotifiedAt,soonNotifiedAt,dayNoticeMinute,leadMinutes)
                VALUES ('old-1','$doctor',20325,600,'note',1,123,456,540,120)""")
            close()
        }
        helper.runMigrationsAndValidate(name, 13, true, MIGRATION_12_13).use { db ->
            db.query("""SELECT doctorId, notes, attended, dayNotifiedAt, soonNotifiedAt, dayNoticeMinute,
                leadMinutes, title FROM Appointment WHERE id = 'old-1'""").use { cursor ->
                assertEquals(true, cursor.moveToFirst())
                assertEquals(doctor, cursor.getString(0))
                assertEquals("note", cursor.getString(1))
                assertEquals(1, cursor.getInt(2))
                assertEquals(123L, cursor.getLong(3))
                assertEquals(456L, cursor.getLong(4))
                assertEquals(540, cursor.getInt(5))
                assertEquals(120, cursor.getInt(6))
                assertEquals("", cursor.getString(7))
            }
            db.execSQL("""INSERT INTO Appointment
                (id,doctorId,day,minute,notes,attended,dayNotifiedAt,soonNotifiedAt,dayNoticeMinute,leadMinutes,title)
                VALUES ('free-1',NULL,20325,600,'',NULL,NULL,NULL,540,120,'Fictional lab')""")
            db.query("SELECT COUNT(*) FROM Appointment WHERE doctorId IS NULL").use { cursor ->
                assertEquals(true, cursor.moveToFirst())
                assertEquals(1, cursor.getInt(0))
            }
        }
    }

    @Test fun migrate11To12AddsDoctorsAndAppointments() {
        val name = "migration-11-12.db"
        helper.createDatabase(name, 11).apply {
            execSQL("""INSERT INTO Preferences
                (id,theme,reminders,sound,vibration,privateNotifications,repeats,repeatMinutes,snoozeMinutes)
                VALUES (0,'SYSTEM',1,1,1,1,1,10,10)""")
            close()
        }
        helper.runMigrationsAndValidate(name, 12, true, MIGRATION_11_12).use { db ->
            db.query("SELECT appointmentAlerts FROM Preferences WHERE id = 0").use { cursor ->
                assertEquals(true, cursor.moveToFirst())
                assertEquals(1, cursor.getInt(0))
            }
            db.execSQL("""INSERT INTO Doctor (id,name,specialty,clinic,phone,address,notes)
                VALUES ('doctor-1','Fictional doctor','Therapist','Fictional clinic','','','')""")
            db.execSQL("""INSERT INTO Appointment (id,doctorId,day,minute,notes,attended,dayNotifiedAt,soonNotifiedAt,dayNoticeMinute,leadMinutes)
                VALUES ('appointment-1','doctor-1',20325,600,'',NULL,NULL,NULL,NULL,120)""")
            db.query("SELECT COUNT(*) FROM Appointment WHERE doctorId = 'doctor-1'").use { cursor ->
                assertEquals(true, cursor.moveToFirst())
                assertEquals(1, cursor.getInt(0))
            }
        }
    }
}
