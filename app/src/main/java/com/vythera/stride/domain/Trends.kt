package com.vythera.stride.domain

import com.vythera.stride.data.db.DailySummaryEntity
import java.time.LocalDate
import kotlin.math.roundToInt

/**
 * Pure, testable calculations for 7 / 30 / 90-day step trends,
 * 7-day moving average, and period-over-period change.
 */
object Trends {

    data class TrendPoint(
        val date: LocalDate,
        val steps: Long,
        val goal: Int,
        val movingAvg: Double
    ) {
        val goalMet: Boolean get() = goal > 0 && steps >= goal
    }

    data class TrendSummary(
        val windowDays: Int,
        val points: List<TrendPoint>,
        val totalSteps: Long,
        val averageSteps: Long,
        val bestDaySteps: Long,
        val goalsMet: Int,
        val previousAverageSteps: Long?,
        /** Percent change vs previous period, or null if previous period has no data. */
        val changePercent: Int?
    )

    fun compute(
        summaries: List<DailySummaryEntity>,
        windowDays: Int,
        defaultGoal: Int,
        endDate: LocalDate = LocalDate.now(),
        movingAvgWindow: Int = 7
    ): TrendSummary {
        val safeWindow = windowDays.coerceAtLeast(1)
        val safeMa = movingAvgWindow.coerceAtLeast(1)
        val byDay = summaries.associateBy { it.epochDay }

        val endEpoch = endDate.toEpochDay()
        val startEpoch = endEpoch - (safeWindow - 1)
        val maFetchStart = startEpoch - (safeMa - 1)

        val extendedSteps = LongArray((endEpoch - maFetchStart + 1).toInt()) { idx ->
            byDay[maFetchStart + idx]?.steps?.coerceAtLeast(0L) ?: 0L
        }

        val points = buildList(safeWindow) {
            for (i in 0 until safeWindow) {
                val epoch = startEpoch + i
                val date = LocalDate.ofEpochDay(epoch)
                val row = byDay[epoch]
                val steps = row?.steps?.coerceAtLeast(0L) ?: 0L
                val goal = if (row != null && row.goal > 0) row.goal else defaultGoal

                val extIdx = i + (safeMa - 1)
                val windowStart = (extIdx - (safeMa - 1)).coerceAtLeast(0)
                var sum = 0L
                var count = 0
                for (j in windowStart..extIdx) {
                    sum += extendedSteps[j]
                    count++
                }
                val ma = if (count > 0) sum.toDouble() / count else 0.0
                add(TrendPoint(date = date, steps = steps, goal = goal, movingAvg = ma))
            }
        }

        val totalSteps = points.sumOf { it.steps }
        val avgSteps = totalSteps / safeWindow
        val bestDay = points.maxOfOrNull { it.steps } ?: 0L
        val goalsMet = points.count { it.goalMet }

        val prevEndEpoch = startEpoch - 1
        val prevStartEpoch = prevEndEpoch - (safeWindow - 1)
        var prevTotal = 0L
        var prevHasData = false
        for (epoch in prevStartEpoch..prevEndEpoch) {
            val s = byDay[epoch]?.steps ?: 0L
            if (s > 0L) prevHasData = true
            prevTotal += s.coerceAtLeast(0L)
        }
        val prevAvg = if (prevHasData) prevTotal / safeWindow else null
        val changePct = if (prevAvg != null && prevAvg > 0L) {
            (((avgSteps - prevAvg).toDouble() / prevAvg.toDouble()) * 100.0).roundToInt()
        } else {
            null
        }

        return TrendSummary(
            windowDays = safeWindow,
            points = points,
            totalSteps = totalSteps,
            averageSteps = avgSteps,
            bestDaySteps = bestDay,
            goalsMet = goalsMet,
            previousAverageSteps = prevAvg,
            changePercent = changePct
        )
    }
}
