package com.vythera.stride.domain

import com.vythera.stride.data.db.HourlyStepsEntity
import com.vythera.stride.model.StatSource
import com.vythera.stride.model.StepSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HourlyBucketsTest {

    @Test
    fun allocateSameHourSameZoneAllocatesDelta() {
        val result = HourlyBuckets.allocateSensorDelta(
            prevRaw = 1000L,
            currentRaw = 1250L,
            prevDayEpoch = 20000L,
            currentDayEpoch = 20000L,
            prevHour = 9,
            currentHour = 9,
            prevTimestampMs = 1_000_000L,
            currentTimestampMs = 1_600_000L,
            prevZoneId = "Asia/Kolkata",
            currentZoneId = "Asia/Kolkata"
        )
        assertNotNull(result)
        assertEquals(20000L, result?.epochDay)
        assertEquals(9, result?.hour)
        assertEquals(250L, result?.delta)
    }

    @Test
    fun allocateMultiHourGapLeavesUnallocated() {
        val result = HourlyBuckets.allocateSensorDelta(
            prevRaw = 1000L,
            currentRaw = 2500L,
            prevDayEpoch = 20000L,
            currentDayEpoch = 20000L,
            prevHour = 9,
            currentHour = 12,
            prevTimestampMs = 0L,
            currentTimestampMs = 3L * 3600_000L,
            prevZoneId = "Asia/Kolkata",
            currentZoneId = "Asia/Kolkata"
        )
        assertNull(result)
    }

    @Test
    fun allocateOver60MinutesSameHourNumberLeavesUnallocated() {
        val result = HourlyBuckets.allocateSensorDelta(
            prevRaw = 1000L,
            currentRaw = 1500L,
            prevDayEpoch = 20000L,
            currentDayEpoch = 20000L,
            prevHour = 9,
            currentHour = 9,
            prevTimestampMs = 1_000L,
            currentTimestampMs = 1_000L + HourlyBuckets.MAX_SAME_HOUR_GAP_MS + 1L,
            prevZoneId = "Asia/Kolkata",
            currentZoneId = "Asia/Kolkata"
        )
        assertNull(result)
    }

    @Test
    fun allocateRebootCounterResetLeavesUnallocated() {
        val result = HourlyBuckets.allocateSensorDelta(
            prevRaw = 5000L,
            currentRaw = 120L,
            prevDayEpoch = 20000L,
            currentDayEpoch = 20000L,
            prevHour = 9,
            currentHour = 9,
            prevTimestampMs = 1_000L,
            currentTimestampMs = 60_000L,
            prevZoneId = "Asia/Kolkata",
            currentZoneId = "Asia/Kolkata"
        )
        assertNull(result)
    }

    @Test
    fun allocateMidnightRolloverLeavesUnallocated() {
        val result = HourlyBuckets.allocateSensorDelta(
            prevRaw = 5000L,
            currentRaw = 5200L,
            prevDayEpoch = 19999L,
            currentDayEpoch = 20000L,
            prevHour = 23,
            currentHour = 0,
            prevTimestampMs = 1_000L,
            currentTimestampMs = 61_000L,
            prevZoneId = "Asia/Kolkata",
            currentZoneId = "Asia/Kolkata"
        )
        assertNull(result)
    }

    @Test
    fun allocateTimezoneChangeLeavesUnallocated() {
        val result = HourlyBuckets.allocateSensorDelta(
            prevRaw = 5000L,
            currentRaw = 5200L,
            prevDayEpoch = 20000L,
            currentDayEpoch = 20000L,
            prevHour = 9,
            currentHour = 9,
            prevTimestampMs = 1_000L,
            currentTimestampMs = 61_000L,
            prevZoneId = "Asia/Kolkata",
            currentZoneId = "UTC"
        )
        assertNull(result)
    }

    @Test
    fun allocateFirstReadingEverLeavesUnallocated() {
        val result = HourlyBuckets.allocateSensorDelta(
            prevRaw = -1L,
            currentRaw = 4000L,
            prevDayEpoch = -1L,
            currentDayEpoch = 20000L,
            prevHour = -1,
            currentHour = 14,
            prevTimestampMs = -1L,
            currentTimestampMs = 61_000L,
            prevZoneId = "",
            currentZoneId = "Asia/Kolkata"
        )
        assertNull(result)
    }

    @Test
    fun resolveDayFollowsDailySourceAndNeverSums() {
        val rows = listOf(
            HourlyStepsEntity(epochDay = 20000L, hour = 8, sensorSteps = 400L, hcSteps = 900L, zoneId = "UTC"),
            HourlyStepsEntity(epochDay = 20000L, hour = 9, sensorSteps = 600L, hcSteps = 100L, zoneId = "UTC")
        )

        val phone = HourlyBuckets.resolveDay(rows, StepSource.PHONE, StatSource.HEALTH_CONNECT)
        assertEquals(400L, phone[8])
        assertEquals(600L, phone[9])

        val hc = HourlyBuckets.resolveDay(rows, StepSource.HEALTH_CONNECT, StatSource.SENSOR)
        assertEquals(900L, hc[8])
        assertEquals(100L, hc[9])

        val autoHc = HourlyBuckets.resolveDay(rows, StepSource.AUTO, StatSource.HEALTH_CONNECT)
        assertEquals(900L, autoHc[8])
        assertEquals(100L, autoHc[9])

        val autoSensor = HourlyBuckets.resolveDay(rows, StepSource.AUTO, StatSource.SENSOR)
        assertEquals(400L, autoSensor[8])
        assertEquals(600L, autoSensor[9])
    }

    @Test
    fun summarizeDayComputesPeakTypicalAndEmptyState() {
        val empty = HourlyBuckets.summarizeDay(List(24) { 0L })
        assertFalse(empty.hasData)
        assertNull(empty.peakHour)
        assertEquals(0L, empty.typicalHourAverage)
        assertEquals(0L, empty.totalAllocated)

        val buckets = MutableList(24) { 0L }
        buckets[8] = 1000L
        buckets[13] = 2000L
        buckets[18] = 3000L

        val summary = HourlyBuckets.summarizeDay(buckets)
        assertTrue(summary.hasData)
        assertEquals(18, summary.peakHour)
        assertEquals(3000L, summary.peakSteps)
        assertEquals(2000L, summary.typicalHourAverage)
        assertEquals(6000L, summary.totalAllocated)
    }
}
