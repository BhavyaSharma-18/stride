package com.vythera.stride.domain

import com.vythera.stride.data.db.DailySummaryEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class TrendsTest {

    private fun entity(date: LocalDate, steps: Long, goal: Int = 8000) = DailySummaryEntity(
        epochDay = date.toEpochDay(),
        steps = steps,
        distanceMeters = 0.0,
        calories = 0.0,
        goal = goal,
        source = "SENSOR"
    )

    @Test
    fun compute7DayWindowWithPreviousPeriodDelta() {
        val end = LocalDate.of(2026, 12, 26)
        val rows = buildList {
            // Current 7 days: 10,000 steps each -> avg 10,000, all goals met
            for (i in 0..6) add(entity(end.minusDays(i.toLong()), 10_000L))
            // Previous 7 days: 5,000 steps each -> avg 5,000
            for (i in 7..13) add(entity(end.minusDays(i.toLong()), 5_000L))
        }

        val summary = Trends.compute(rows, windowDays = 7, defaultGoal = 8000, endDate = end)
        assertEquals(7, summary.points.size)
        assertEquals(70_000L, summary.totalSteps)
        assertEquals(10_000L, summary.averageSteps)
        assertEquals(10_000L, summary.bestDaySteps)
        assertEquals(7, summary.goalsMet)
        assertEquals(5_000L, summary.previousAverageSteps)
        assertEquals(100, summary.changePercent)
        // Last point moving average includes 7 days of 10,000
        assertEquals(10_000.0, summary.points.last().movingAvg, 0.01)
    }

    @Test
    fun computeNoPreviousPeriodReturnsNullChange() {
        val end = LocalDate.of(2026, 12, 26)
        val rows = listOf(entity(end, 8_000L), entity(end.minusDays(1), 6_000L))

        val summary = Trends.compute(rows, windowDays = 7, defaultGoal = 8000, endDate = end)
        assertEquals(14_000L, summary.totalSteps)
        assertEquals(2_000L, summary.averageSteps)
        assertEquals(8_000L, summary.bestDaySteps)
        assertEquals(1, summary.goalsMet)
        assertNull(summary.previousAverageSteps)
        assertNull(summary.changePercent)
    }

    @Test
    fun computeMovingAverageUsesDaysBeforeWindowStart() {
        val end = LocalDate.of(2026, 12, 26)
        val rows = buildList {
            for (i in 0L..13L) add(entity(end.minusDays(i), 7_000L))
        }

        val summary = Trends.compute(rows, windowDays = 7, defaultGoal = 8000, endDate = end)
        // Even the first day of the 7d window has a full 7d lookback of 7,000
        assertEquals(7_000.0, summary.points.first().movingAvg, 0.01)
    }

    @Test
    fun compute30And90DayLengths() {
        val end = LocalDate.of(2026, 12, 26)
        val s30 = Trends.compute(emptyList(), windowDays = 30, defaultGoal = 8000, endDate = end)
        val s90 = Trends.compute(emptyList(), windowDays = 90, defaultGoal = 8000, endDate = end)
        assertEquals(30, s30.points.size)
        assertEquals(90, s90.points.size)
    }
}
