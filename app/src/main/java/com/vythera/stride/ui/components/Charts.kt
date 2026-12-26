package com.vythera.stride.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.delay
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.TextStyle as JavaTextStyle
import java.util.Locale

data class DayBar(
    val date: LocalDate,
    val steps: Long,
    val goal: Int
) {
    val goalMet: Boolean get() = goal > 0 && steps >= goal
}

/**
 * Zenith-style weekly chart: rounded pill bars, seal-check badge riding the
 * top of every goal-met bar, springy staggered height animation.
 */
@Composable
fun WeeklyBarChart(
    days: List<DayBar>,
    selected: LocalDate?,
    onSelect: (LocalDate) -> Unit,
    modifier: Modifier = Modifier,
    chartHeight: androidx.compose.ui.unit.Dp = 190.dp
) {
    val maxSteps = (days.maxOfOrNull { it.steps } ?: 0L)
        .coerceAtLeast(days.firstOrNull()?.goal?.toLong() ?: 1L)
        .coerceAtLeast(1L)
    val today = LocalDate.now()

    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(chartHeight + 44.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.Bottom
    ) {
        days.forEachIndexed { index, day ->
            val isSelected = day.date == selected
            val isToday = day.date == today
            // Staggered spring: bars rise one after another on entry and re-spring on data change
            val barAnim = remember(day.date) { Animatable(0.045f) }
            val target = (day.steps.toFloat() / maxSteps).coerceIn(0.045f, 1f)
            LaunchedEffect(target) {
                delay(index * 45L)
                barAnim.animateTo(
                    target,
                    spring(
                        dampingRatio = Spring.DampingRatioLowBouncy,
                        stiffness = Spring.StiffnessLow
                    )
                )
            }
            val fraction = barAnim.value
            val barColor = when {
                isSelected -> MaterialTheme.colorScheme.primary
                isToday -> MaterialTheme.colorScheme.primary.copy(alpha = 0.85f)
                day.goalMet -> MaterialTheme.colorScheme.secondaryContainer
                else -> MaterialTheme.colorScheme.surfaceContainerHighest
            }
            val interaction = remember { MutableInteractionSource() }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clickable(
                        interactionSource = interaction,
                        indication = null
                    ) { onSelect(day.date) },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Bottom
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(chartHeight),
                    contentAlignment = Alignment.BottomCenter
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(chartHeight * fraction)
                            .clip(RoundedCornerShape(50))
                            .background(barColor),
                        contentAlignment = Alignment.TopCenter
                    ) {
                        if (day.goalMet) {
                            Spacer(Modifier.height(4.dp))
                            SealBadge(
                                icon = Icons.Rounded.Check,
                                size = 26.dp,
                                background = if (isSelected || isToday)
                                    MaterialTheme.colorScheme.onPrimary
                                else MaterialTheme.colorScheme.surfaceContainerLow,
                                iconTint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier
                                    .padding(top = 5.dp)
                                    .align(Alignment.TopCenter)
                            )
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    text = day.date.dayOfWeek.getDisplayName(JavaTextStyle.NARROW, Locale.getDefault()),
                    style = MaterialTheme.typography.labelMedium,
                    color = if (isToday) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant
                )
                Box(
                    modifier = Modifier
                        .padding(top = 3.dp)
                        .size(width = 14.dp, height = 3.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(
                            if (isToday) MaterialTheme.colorScheme.primary
                            else androidx.compose.ui.graphics.Color.Transparent
                        )
                )
            }
        }
    }
}

/** Month calendar heatmap: intensity = steps vs goal. */
@Composable
fun MonthHeatmap(
    month: YearMonth,
    stepsByDay: Map<LocalDate, DayBar>,
    selected: LocalDate?,
    onSelect: (LocalDate) -> Unit,
    modifier: Modifier = Modifier
) {
    val firstDay = month.atDay(1)
    val daysInMonth = month.lengthOfMonth()
    val leadingBlanks = (firstDay.dayOfWeek.value + 6) % 7 // Monday-first
    val today = LocalDate.now()

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            DayOfWeek.entries.forEach { dow ->
                Text(
                    text = dow.getDisplayName(JavaTextStyle.NARROW, Locale.getDefault()),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f)
                )
            }
        }
        val totalCells = leadingBlanks + daysInMonth
        val rows = (totalCells + 6) / 7
        var dayCursor = 1
        repeat(rows) { row ->
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                repeat(7) { col ->
                    val cellIndex = row * 7 + col
                    if (cellIndex < leadingBlanks || dayCursor > daysInMonth) {
                        Spacer(modifier = Modifier.weight(1f).aspectRatio(1f))
                    } else {
                        val date = month.atDay(dayCursor)
                        val bar = stepsByDay[date]
                        val intensity = bar?.let {
                            (it.steps.toFloat() / it.goal.coerceAtLeast(1)).coerceIn(0f, 1f)
                        } ?: 0f
                        val isFuture = date.isAfter(today)
                        val isSelected = date == selected
                        val cellColor = when {
                            isFuture -> MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.4f)
                            intensity <= 0.02f -> MaterialTheme.colorScheme.surfaceContainerHighest
                            else -> lerp(
                                MaterialTheme.colorScheme.primaryContainer,
                                MaterialTheme.colorScheme.primary,
                                intensity
                            )
                        }
                        val onCell = when {
                            isFuture -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                            intensity > 0.55f -> MaterialTheme.colorScheme.onPrimary
                            else -> MaterialTheme.colorScheme.onSurface
                        }
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .aspectRatio(1f)
                                .clip(RoundedCornerShape(if (isSelected) 50 else 30))
                                .background(cellColor)
                                .then(
                                    if (isSelected) Modifier.background(
                                        MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)
                                    ) else Modifier
                                )
                                .clickable(enabled = !isFuture) { onSelect(date) },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = dayCursor.toString(),
                                style = MaterialTheme.typography.labelMedium,
                                color = onCell
                            )
                        }
                        dayCursor++
                    }
                }
            }
        }
    }
}

/**
 * 24-bar hourly rhythm chart matching Stride's rounded pill bar aesthetic.
 * Uses theme tokens only; supports tap selection per hour.
 */
@Composable
fun HourlyBarChart(
    hourlySteps: List<Long>,
    peakHour: Int?,
    selectedHour: Int?,
    onSelectHour: (Int) -> Unit,
    modifier: Modifier = Modifier,
    chartHeight: androidx.compose.ui.unit.Dp = 128.dp
) {
    val maxSteps = (hourlySteps.maxOrNull() ?: 0L).coerceAtLeast(1L)

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(chartHeight),
            horizontalArrangement = Arrangement.spacedBy(3.dp),
            verticalAlignment = Alignment.Bottom
        ) {
            for (hour in 0..23) {
                val steps = hourlySteps.getOrNull(hour)?.coerceAtLeast(0L) ?: 0L
                val isSelected = hour == selectedHour
                val isPeak = hour == peakHour && steps > 0L
                val target = if (steps <= 0L) 0.05f else (steps.toFloat() / maxSteps).coerceIn(0.08f, 1f)
                val barAnim = remember(hour) { Animatable(0.05f) }
                LaunchedEffect(target) {
                    delay(hour * 14L)
                    barAnim.animateTo(
                        target,
                        spring(
                            dampingRatio = Spring.DampingRatioLowBouncy,
                            stiffness = Spring.StiffnessMediumLow
                        )
                    )
                }
                val barColor = when {
                    isSelected -> MaterialTheme.colorScheme.tertiary
                    isPeak -> MaterialTheme.colorScheme.primary
                    steps > 0L -> MaterialTheme.colorScheme.secondaryContainer
                    else -> MaterialTheme.colorScheme.surfaceContainerHighest
                }
                val interaction = remember { MutableInteractionSource() }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clickable(
                            interactionSource = interaction,
                            indication = null
                        ) { onSelectHour(hour) },
                    contentAlignment = Alignment.BottomCenter
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(chartHeight * barAnim.value)
                            .clip(
                                RoundedCornerShape(
                                    topStartPercent = 50,
                                    topEndPercent = 50,
                                    bottomStartPercent = 20,
                                    bottomEndPercent = 20
                                )
                            )
                            .background(barColor)
                    )
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            listOf(0, 6, 12, 18, 23).forEach { h ->
                Text(
                    text = formatCompactHour(h),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
            }
        }
    }
}

private fun formatCompactHour(hour: Int): String = when (hour) {
    0 -> "12a"
    12 -> "12p"
    in 1..11 -> "${hour}a"
    else -> "${hour - 12}p"
}

/**
 * 7/30/90-day trend chart: rounded bars for daily steps with a smooth
 * 7-day moving-average line overlay. Uses theme tokens only.
 */
@Composable
fun TrendChart(
    points: List<com.vythera.stride.domain.Trends.TrendPoint>,
    modifier: Modifier = Modifier,
    chartHeight: androidx.compose.ui.unit.Dp = 180.dp
) {
    if (points.isEmpty()) return
    val maxSteps = (points.maxOfOrNull { maxOf(it.steps.toDouble(), it.movingAvg) } ?: 0.0)
        .coerceAtLeast((points.firstOrNull()?.goal ?: 1).toDouble())
        .coerceAtLeast(1.0)

    val barGoalColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.72f)
    val barNormalColor = MaterialTheme.colorScheme.secondaryContainer
    val barZeroColor = MaterialTheme.colorScheme.surfaceContainerHighest
    val maLineColor = MaterialTheme.colorScheme.tertiary
    val goalLineColor = MaterialTheme.colorScheme.outlineVariant

    val dateFormatter = remember {
        java.time.format.DateTimeFormatter.ofPattern("d MMM", Locale.getDefault())
    }

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        androidx.compose.foundation.Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(chartHeight)
        ) {
            val count = points.size
            val slotW = size.width / count.toFloat()
            val gap = (slotW * 0.22f).coerceIn(1f, 6f)
            val barW = (slotW - gap).coerceAtLeast(1.5f)
            val corner = androidx.compose.ui.geometry.CornerRadius(barW / 2f, barW / 2f)

            // Subtle goal reference line
            val goal = points.lastOrNull()?.goal ?: 0
            if (goal > 0) {
                val goalY = size.height - ((goal.toDouble() / maxSteps).toFloat().coerceIn(0f, 1f) * size.height)
                drawLine(
                    color = goalLineColor,
                    start = androidx.compose.ui.geometry.Offset(0f, goalY),
                    end = androidx.compose.ui.geometry.Offset(size.width, goalY),
                    strokeWidth = 1.dp.toPx(),
                    pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(8f, 8f))
                )
            }

            // Daily bars
            points.forEachIndexed { i, pt ->
                val x = i * slotW + gap / 2f
                val frac = if (pt.steps <= 0L) 0.03f else (pt.steps.toDouble() / maxSteps).toFloat().coerceIn(0.04f, 1f)
                val barH = size.height * frac
                val top = size.height - barH
                val color = when {
                    pt.steps <= 0L -> barZeroColor
                    pt.goalMet -> barGoalColor
                    else -> barNormalColor
                }
                drawRoundRect(
                    color = color,
                    topLeft = androidx.compose.ui.geometry.Offset(x, top),
                    size = androidx.compose.ui.geometry.Size(barW, barH),
                    cornerRadius = corner
                )
            }

            // 7-day moving average line overlay
            if (points.size >= 2) {
                val path = androidx.compose.ui.graphics.Path()
                points.forEachIndexed { i, pt ->
                    val cx = i * slotW + slotW / 2f
                    val cy = size.height - ((pt.movingAvg / maxSteps).toFloat().coerceIn(0f, 1f) * size.height)
                    if (i == 0) path.moveTo(cx, cy) else path.lineTo(cx, cy)
                }
                drawPath(
                    path = path,
                    color = maLineColor,
                    style = androidx.compose.ui.graphics.drawscope.Stroke(
                        width = 2.5.dp.toPx(),
                        cap = androidx.compose.ui.graphics.StrokeCap.Round,
                        join = androidx.compose.ui.graphics.StrokeJoin.Round
                    )
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = points.first().date.format(dateFormatter),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
            if (points.size > 2) {
                Text(
                    text = points[points.size / 2].date.format(dateFormatter),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
            }
            Text(
                text = points.last().date.format(dateFormatter),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
        }
    }
}
