package com.vythera.stride.data.db

import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class StrideMigrationTest {

    private val testDb = "stride-migration-test.db"

    @get:Rule
    val helper = MigrationTestHelper(
        instrumentation = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation(),
        databaseClass = StrideDatabase::class.java,
        specs = emptyList(),
        openFactory = FrameworkSQLiteOpenHelperFactory()
    )

    @Test
    fun migrate1To2PreservesDataAndAddsEmptyHourlyTable() = runTest {
        // Create real v1 database from exported 1.json and populate it
        helper.createDatabase(testDb, 1).apply {
            execSQL(
                "INSERT INTO daily_summary (epochDay, steps, distanceMeters, calories, goal, source) " +
                    "VALUES (20000, 8500, 6200.5, 340.0, 8000, 'SENSOR')"
            )
            execSQL(
                "INSERT INTO daily_summary (epochDay, steps, distanceMeters, calories, goal, source) " +
                    "VALUES (20001, 11200, 8100.0, 448.0, 8000, 'HEALTH_CONNECT')"
            )
            execSQL(
                "INSERT INTO achievements (id, unlockedAtEpochDay) VALUES ('first_steps', 20000)"
            )
            close()
        }

        // Run real migration 1 -> 2 and validate schema against exported 2.json
        helper.runMigrationsAndValidate(testDb, 2, true, StrideDatabase.MIGRATION_1_2).close()

        val db = Room.databaseBuilder(
            ApplicationProvider.getApplicationContext(),
            StrideDatabase::class.java,
            testDb
        ).addMigrations(StrideDatabase.MIGRATION_1_2)
            .allowMainThreadQueries()
            .build()

        try {
            val days = db.summaryDao().getAll()
            assertEquals(2, days.size)
            assertEquals(8500L, days[0].steps)
            assertEquals("SENSOR", days[0].source)
            assertEquals(11200L, days[1].steps)
            assertEquals("HEALTH_CONNECT", days[1].source)

            val achievements = db.achievementDao().getAll()
            assertEquals(1, achievements.size)
            assertEquals("first_steps", achievements[0].id)

            // Past hourly data must never be invented
            assertTrue(db.hourlyDao().getAll().isEmpty())

            // Separate sensorSteps and hcSteps columns must stay independent
            db.hourlyDao().addSensorSteps(epochDay = 20001L, hour = 9, delta = 450L, zoneId = "Asia/Kolkata")
            val buckets = MutableList(24) { 0L }
            buckets[9] = 900L
            db.hourlyDao().replaceHcDay(epochDay = 20001L, buckets = buckets, zoneId = "Asia/Kolkata")

            val row = db.hourlyDao().getHour(20001L, 9)
            assertEquals(450L, row?.sensorSteps)
            assertEquals(900L, row?.hcSteps)
            assertEquals("Asia/Kolkata", row?.zoneId)
        } finally {
            db.close()
        }
    }
}
