package com.vythera.stride.data.db

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.Upsert
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "daily_summary")
data class DailySummaryEntity(
    @PrimaryKey val epochDay: Long,
    val steps: Long,
    val distanceMeters: Double,
    val calories: Double,
    val goal: Int,
    val source: String
)

@Entity(tableName = "achievements")
data class AchievementEntity(
    @PrimaryKey val id: String,
    val unlockedAtEpochDay: Long
)

@Entity(
    tableName = "hourly_steps",
    primaryKeys = ["epochDay", "hour"]
)
data class HourlyStepsEntity(
    val epochDay: Long,
    val hour: Int,
    val sensorSteps: Long = 0L,
    val hcSteps: Long = 0L,
    val zoneId: String = ""
)

@Dao
interface SummaryDao {
    @Upsert
    suspend fun upsert(entity: DailySummaryEntity)

    @Upsert
    suspend fun upsertAll(entities: List<DailySummaryEntity>)

    @Query("SELECT * FROM daily_summary WHERE epochDay = :epochDay")
    fun observeDay(epochDay: Long): Flow<DailySummaryEntity?>

    @Query("SELECT * FROM daily_summary WHERE epochDay BETWEEN :from AND :to ORDER BY epochDay ASC")
    fun observeRange(from: Long, to: Long): Flow<List<DailySummaryEntity>>

    @Query("SELECT * FROM daily_summary ORDER BY epochDay ASC")
    suspend fun getAll(): List<DailySummaryEntity>

    @Query("SELECT * FROM daily_summary WHERE epochDay BETWEEN :from AND :to ORDER BY epochDay ASC")
    suspend fun getRange(from: Long, to: Long): List<DailySummaryEntity>

    @Query("SELECT * FROM daily_summary WHERE epochDay = :epochDay")
    suspend fun getDay(epochDay: Long): DailySummaryEntity?
}

@Dao
interface AchievementDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun unlock(entity: AchievementEntity)

    @Query("SELECT * FROM achievements")
    fun observeAll(): Flow<List<AchievementEntity>>

    @Query("SELECT * FROM achievements")
    suspend fun getAll(): List<AchievementEntity>
}

@Dao
interface HourlyDao {
    @Upsert
    suspend fun upsert(entity: HourlyStepsEntity)

    @Upsert
    suspend fun upsertAll(entities: List<HourlyStepsEntity>)

    @Query("SELECT * FROM hourly_steps WHERE epochDay = :epochDay AND hour = :hour")
    suspend fun getHour(epochDay: Long, hour: Int): HourlyStepsEntity?

    @Query("SELECT * FROM hourly_steps WHERE epochDay = :epochDay ORDER BY hour ASC")
    fun observeDay(epochDay: Long): Flow<List<HourlyStepsEntity>>

    @Query("SELECT * FROM hourly_steps WHERE epochDay = :epochDay ORDER BY hour ASC")
    suspend fun getDay(epochDay: Long): List<HourlyStepsEntity>

    @Query("SELECT * FROM hourly_steps WHERE epochDay BETWEEN :from AND :to ORDER BY epochDay ASC, hour ASC")
    fun observeRange(from: Long, to: Long): Flow<List<HourlyStepsEntity>>

    @Query("SELECT * FROM hourly_steps ORDER BY epochDay ASC, hour ASC")
    suspend fun getAll(): List<HourlyStepsEntity>

    /** Adds [delta] to the sensor column without touching Health Connect data. */
    @Transaction
    suspend fun addSensorSteps(epochDay: Long, hour: Int, delta: Long, zoneId: String) {
        if (delta <= 0L || hour !in 0..23) return
        val existing = getHour(epochDay, hour)
        if (existing == null) {
            upsert(HourlyStepsEntity(epochDay, hour, sensorSteps = delta, hcSteps = 0L, zoneId = zoneId))
        } else {
            upsert(
                existing.copy(
                    sensorSteps = existing.sensorSteps + delta,
                    zoneId = zoneId.ifBlank { existing.zoneId }
                )
            )
        }
    }

    /** Replaces the Health Connect column for a day's buckets without touching sensor data. */
    @Transaction
    suspend fun replaceHcDay(epochDay: Long, buckets: List<Long>, zoneId: String) {
        val existing = getDay(epochDay).associateBy { it.hour }
        val toUpsert = buildList {
            for (hour in 0..23) {
                val hcValue = buckets.getOrNull(hour)?.coerceAtLeast(0L) ?: 0L
                val cur = existing[hour]
                if (hcValue > 0L || cur != null) {
                    add(
                        HourlyStepsEntity(
                            epochDay = epochDay,
                            hour = hour,
                            sensorSteps = cur?.sensorSteps ?: 0L,
                            hcSteps = hcValue,
                            zoneId = zoneId.ifBlank { cur?.zoneId.orEmpty() }
                        )
                    )
                }
            }
        }
        if (toUpsert.isNotEmpty()) upsertAll(toUpsert)
    }
}

@Database(
    entities = [DailySummaryEntity::class, AchievementEntity::class, HourlyStepsEntity::class],
    version = 2,
    exportSchema = true
)
abstract class StrideDatabase : RoomDatabase() {
    abstract fun summaryDao(): SummaryDao
    abstract fun achievementDao(): AchievementDao
    abstract fun hourlyDao(): HourlyDao

    companion object {
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `hourly_steps` (
                        `epochDay` INTEGER NOT NULL,
                        `hour` INTEGER NOT NULL,
                        `sensorSteps` INTEGER NOT NULL,
                        `hcSteps` INTEGER NOT NULL,
                        `zoneId` TEXT NOT NULL,
                        PRIMARY KEY(`epochDay`, `hour`)
                    )
                    """.trimIndent()
                )
            }
        }

        fun build(context: Context): StrideDatabase =
            Room.databaseBuilder(context, StrideDatabase::class.java, "stride.db")
                .addMigrations(MIGRATION_1_2)
                .build()
    }
}
