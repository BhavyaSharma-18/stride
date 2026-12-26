package com.vythera.stride.data.db

import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class StrideMigrationTest {

    private fun loadSchema(version: Int): JSONObject {
        val relative = "com.vythera.stride.data.db.StrideDatabase/$version.json"
        val file = listOf(
            File("schemas/$relative"),
            File("app/schemas/$relative")
        ).firstOrNull { it.exists() }
            ?: error("Exported Room schema not found for version $version ($relative)")
        return JSONObject(file.readText(Charsets.UTF_8)).getJSONObject("database")
    }

    private fun createV1Database(dbName: String): SupportSQLiteDatabase {
        val schemaV1 = loadSchema(1)
        val callback = object : SupportSQLiteOpenHelper.Callback(1) {
            override fun onCreate(db: SupportSQLiteDatabase) {
                val entities = schemaV1.getJSONArray("entities")
                for (i in 0 until entities.length()) {
                    val entity = entities.getJSONObject(i)
                    val sql = entity.getString("createSql")
                        .replace("\${TABLE_NAME}", entity.getString("tableName"))
                    db.execSQL(sql)
                }
                val setupQueries = schemaV1.getJSONArray("setupQueries")
                for (i in 0 until setupQueries.length()) {
                    db.execSQL(setupQueries.getString(i))
                }
            }

            override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
        }
        val config = SupportSQLiteOpenHelper.Configuration.builder(
            ApplicationProvider.getApplicationContext()
        )
            .name(dbName)
            .callback(callback)
            .build()
        return FrameworkSQLiteOpenHelperFactory().create(config).writableDatabase
    }

    private fun assertMatchesSchemaV2(db: SupportSQLiteDatabase) {
        val schemaV2 = loadSchema(2)
        val entities = schemaV2.getJSONArray("entities")
        for (i in 0 until entities.length()) {
            val entity = entities.getJSONObject(i)
            val tableName = entity.getString("tableName")
            val fields = entity.getJSONArray("fields")
            val expectedCols = mutableMapOf<String, Pair<String, Boolean>>()
            for (j in 0 until fields.length()) {
                val f = fields.getJSONObject(j)
                expectedCols[f.getString("columnName")] =
                    f.getString("affinity") to f.getBoolean("notNull")
            }

            val actualCols = mutableMapOf<String, Pair<String, Boolean>>()
            val actualPk = mutableListOf<Pair<Int, String>>()
            db.query("PRAGMA table_info(`$tableName`)").use { c ->
                val nameIdx = c.getColumnIndexOrThrow("name")
                val typeIdx = c.getColumnIndexOrThrow("type")
                val notNullIdx = c.getColumnIndexOrThrow("notnull")
                val pkIdx = c.getColumnIndexOrThrow("pk")
                while (c.moveToNext()) {
                    val col = c.getString(nameIdx)
                    actualCols[col] = c.getString(typeIdx) to (c.getInt(notNullIdx) == 1)
                    val pkPos = c.getInt(pkIdx)
                    if (pkPos > 0) actualPk.add(pkPos to col)
                }
            }
            assertEquals("Column mismatch in $tableName", expectedCols, actualCols)

            val expectedPkJson = entity.getJSONObject("primaryKey").getJSONArray("columnNames")
            val expectedPk = List(expectedPkJson.length()) { expectedPkJson.getString(it) }
            val sortedActualPk = actualPk.sortedBy { it.first }.map { it.second }
            assertEquals("Primary key mismatch in $tableName", expectedPk, sortedActualPk)
        }
    }

    @Test
    fun migrate1To2PreservesDataAndAddsEmptyHourlyTable() = runTest {
        val dbName = "stride-migration-test.db"
        val context = ApplicationProvider.getApplicationContext<android.app.Application>()
        context.deleteDatabase(dbName)

        // 1. Create and populate real v1 database from exported 1.json
        createV1Database(dbName).apply {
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

        // 2. Open with Room v2 using real MIGRATION_1_2 and validate schema against exported 2.json
        val db = Room.databaseBuilder(context, StrideDatabase::class.java, dbName)
            .addMigrations(StrideDatabase.MIGRATION_1_2)
            .allowMainThreadQueries()
            .build()

        try {
            assertMatchesSchemaV2(db.openHelper.writableDatabase)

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
            context.deleteDatabase(dbName)
        }
    }
}
