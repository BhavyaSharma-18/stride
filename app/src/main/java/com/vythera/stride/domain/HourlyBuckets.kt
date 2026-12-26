package com.vythera.stride.domain

import com.vythera.stride.data.db.HourlyStepsEntity
import com.vythera.stride.model.StatSource
import com.vythera.stride.model.StepSource

/**
 * Pure, testable helpers for hourly step bucketing, source resolution,
 * and day-level hourly summaries.
 */
object HourlyBuckets {

    /** Maximum gap allowed before a sensor delta is treated as unallocated. */
    const val MAX_SAME_HOUR_GAP_MS = 60L * 60L * 1000L

    data class SensorAllocation(
        val epochDay: Long,
        val hour: Int,
        val delta: Long
    )

    data class HourSummary(
        /** Exactly 24 entries for hours 0..23. */
        val hourlySteps: List<Long>,
        val peakHour: Int?,
        val peakSteps: Long,
        /** Average steps across non-zero (active) hours, or 0 if no active hours. */
        val typicalHourAverage: Long,
        val totalAllocated: Long,
        val hasData: Boolean
    )

    /**
     * Decides whether a hardware sensor delta may be attributed to [currentHour].
     *
     * Returns `null` (leaving the steps unallocated while the daily total still
     * counts them) when:
     * - there is no valid delta (`delta <= 0`)
     * - there is no previous reading (`prevRaw < 0`)
     * - the device rebooted (`currentRaw < prevRaw`)
     * - the day rolled over (`prevDayEpoch != currentDayEpoch`)
     * - the timezone changed (`prevZoneId` non-blank and differs from `currentZoneId`)
     * - the delta spans across hour boundaries (`prevHour != currentHour`)
     * - more than 60 minutes passed since the last reading
     */
    fun allocateSensorDelta(
        prevRaw: Long,
        currentRaw: Long,
        prevDayEpoch: Long,
        currentDayEpoch: Long,
        prevHour: Int,
        currentHour: Int,
        prevTimestampMs: Long,
        currentTimestampMs: Long,
        prevZoneId: String,
        currentZoneId: String
    ): SensorAllocation? {
        if (currentHour !in 0..23) return null
        if (prevRaw < 0L) return null
        if (currentRaw < prevRaw) return null
        val delta = currentRaw - prevRaw
        if (delta <= 0L) return null
        if (prevDayEpoch != currentDayEpoch) return null
        if (prevZoneId.isNotBlank() && prevZoneId != currentZoneId) return null
        if (prevHour !in 0..23) return null
        if (prevHour != currentHour) return null
        if (prevTimestampMs > 0L && (currentTimestampMs - prevTimestampMs) > MAX_SAME_HOUR_GAP_MS) {
            return null
        }
        return SensorAllocation(
            epochDay = currentDayEpoch,
            hour = currentHour,
            delta = delta
        )
    }

    /**
     * Picks the single source to display for a day's hourly buckets so it matches
     * daily source selection ([StepSource.AUTO], [StepSource.PHONE],
     * [StepSource.HEALTH_CONNECT]). Never sums or mixes sources.
     */
    fun resolveSourceForDay(
        stepSource: StepSource,
        dailySource: StatSource
    ): StatSource = when (stepSource) {
        StepSource.PHONE -> StatSource.SENSOR
        StepSource.HEALTH_CONNECT -> StatSource.HEALTH_CONNECT
        StepSource.AUTO -> when (dailySource) {
            StatSource.HEALTH_CONNECT -> StatSource.HEALTH_CONNECT
            StatSource.SENSOR -> StatSource.SENSOR
            StatSource.NONE -> StatSource.NONE
        }
    }

    /**
     * Resolves 24 hourly values (0..23) from separate sensor/HC columns using
     * the same source choice as the daily summary.
     */
    fun resolveDay(
        rows: List<HourlyStepsEntity>,
        stepSource: StepSource,
        dailySource: StatSource
    ): List<Long> {
        val chosen = resolveSourceForDay(stepSource, dailySource)
        val effective = if (chosen == StatSource.NONE) {
            when {
                rows.any { it.hcSteps > 0L } -> StatSource.HEALTH_CONNECT
                rows.any { it.sensorSteps > 0L } -> StatSource.SENSOR
                else -> StatSource.NONE
            }
        } else {
            chosen
        }

        val buckets = LongArray(24)
        rows.forEach { row ->
            if (row.hour in 0..23) {
                buckets[row.hour] = when (effective) {
                    StatSource.HEALTH_CONNECT -> row.hcSteps
                    StatSource.SENSOR -> row.sensorSteps
                    StatSource.NONE -> 0L
                }
            }
        }
        return buckets.toList()
    }

    /** Summarizes a 24-hour bucket list into peak hour, typical-hour avg, and empty flag. */
    fun summarizeDay(hourlySteps: List<Long>): HourSummary {
        val normalized = List(24) { idx -> hourlySteps.getOrNull(idx)?.coerceAtLeast(0L) ?: 0L }
        val total = normalized.sum()
        if (total <= 0L) {
            return HourSummary(
                hourlySteps = normalized,
                peakHour = null,
                peakSteps = 0L,
                typicalHourAverage = 0L,
                totalAllocated = 0L,
                hasData = false
            )
        }
        var peakHour = 0
        var peakSteps = 0L
        var activeHours = 0
        normalized.forEachIndexed { hour, steps ->
            if (steps > 0L) activeHours++
            if (steps > peakSteps) {
                peakSteps = steps
                peakHour = hour
            }
        }
        val typical = if (activeHours > 0) total / activeHours else 0L
        return HourSummary(
            hourlySteps = normalized,
            peakHour = peakHour,
            peakSteps = peakSteps,
            typicalHourAverage = typical,
            totalAllocated = total,
            hasData = true
        )
    }
}
