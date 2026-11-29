package com.tldr.workspace.feature.work.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.tldr.workspace.core.design.headingLabel
import com.tldr.workspace.feature.work.data.Burndown
import com.tldr.workspace.feature.work.data.BurndownPoint
import com.tldr.workspace.feature.work.data.Sprint
import java.time.LocalDate
import java.time.temporal.ChronoUnit.DAYS

/**
 * Displays sprint scope, actual work remaining, and the ideal trend.
 * @param data Ideal baseline and dated sprint history.
 * @param byPoints Whether values represent story points.
 * @param unestimated Number of open issues without an estimate.
 */
@Composable
internal fun SprintBurndown(data: Burndown, byPoints: Boolean, unestimated: Int = 0) {
    val colors = MaterialTheme.colorScheme
    val latest = data.points.lastOrNull()
    val baseline = data.baseline
    val ideal = baseline?.takeIf { it.remaining > 0 && it.day < data.end }
    val unit = if (byPoints) "Story points" else "Open issues"
    val remaining = if (byPoints) "pt remaining" else "open"

    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = colors.surfaceContainer,
        shape = MaterialTheme.shapes.large,
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("Sprint burndown", style = MaterialTheme.typography.titleMedium, modifier = Modifier.headingLabel())
            Text(
                text = when {
                    data.scheduled && baseline != null -> "${baseline.remaining} ${if (byPoints) "pt planned" else "planned"} · Sprint has not started"
                    data.scheduled -> "Sprint has not started"
                    (latest == null || baseline == null) && byPoints -> "No story point history yet"
                    latest == null || baseline == null -> "No sprint progress recorded"
                    baseline.day == data.start -> "${latest.remaining} $remaining · ${baseline.remaining} at sprint start"
                    else -> "${latest.remaining} $remaining · ${baseline.remaining} when tracking began"
                },
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant,
            )
            if (baseline != null && baseline.day > data.start) {
                Text("Tracking began ${baseline.day.displayDate()}.",
                    style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
            if (byPoints && unestimated > 0) {
                val issues = if (unestimated == 1) "issue" else "issues"
                Text("$unestimated open $issues without estimates", style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant)
            }
            if (latest != null || ideal != null) {
                BurndownPlot(data, ideal, unit)
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (latest != null) TrendLegend("$unit through ${latest.day.displayDate()}", colors.primary)
                    if (ideal != null) TrendLegend("Ideal burndown", colors.outline, dashed = true)
                }
            }
        }
    }
}

/**
 * Plots the full sprint date range with actual data beginning at its first known day.
 * @param data Sprint dates and observed counts.
 * @param ideal Baseline for the guideline, when there is positive work and time left.
 * @param unit Label for the vertical axis.
 */
@Composable
private fun BurndownPlot(data: Burndown, ideal: BurndownPoint?, unit: String) {
    val colors = MaterialTheme.colorScheme
    val style = MaterialTheme.typography.labelSmall
    val labelHeight = with(LocalDensity.current) { style.lineHeight.toDp() }
    val chartHeight = maxOf(156.dp, labelHeight * 6)
    val intervals = minOf(data.maximum, 4)
    val step = (data.maximum.toLong() + intervals - 1) / intervals
    val maximum = step * intervals
    val span = DAYS.between(data.start, data.end).coerceAtLeast(1).toFloat()

    Text(unit, style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(
            Modifier.height(chartHeight).widthIn(min = 20.dp).clearAndSetSemantics {},
            verticalArrangement = Arrangement.SpaceBetween,
            horizontalAlignment = Alignment.End,
        ) {
            for (tick in intervals downTo 0) Text((step * tick).toString(), style = style)
        }
        Column(Modifier.weight(1f)) {
            Canvas(Modifier.fillMaxWidth().height(chartHeight).padding(horizontal = 3.dp, vertical = labelHeight / 2)) {
                val x = { day: LocalDate -> size.width * (DAYS.between(data.start, day) / span) }
                val y = { count: Int -> size.height * (1f - count.toFloat() / maximum) }
                val dash = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx()))
                for (tick in 0..intervals) {
                    val gridY = size.height * tick / intervals
                    drawLine(colors.outlineVariant, Offset(0f, gridY), Offset(size.width, gridY), strokeWidth = 1.dp.toPx())
                }
                if (ideal != null) {
                    drawLine(colors.outline, Offset(x(ideal.day), y(ideal.remaining)), Offset(size.width, size.height),
                        strokeWidth = 1.5.dp.toPx(), pathEffect = dash)
                }
                var previous: Offset? = null
                for (entry in data.points) {
                    val point = Offset(x(entry.day), y(entry.remaining))
                    previous?.let { last ->
                        val corner = Offset(point.x, last.y)
                        drawLine(colors.primary, last, corner, strokeWidth = 2.dp.toPx())
                        drawLine(colors.primary, corner, point, strokeWidth = 2.dp.toPx())
                    }
                    previous = point
                }
                previous?.let { drawCircle(colors.primary, 3.dp.toPx(), it) }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(data.start.displayDate(), Modifier.weight(1f), style = style)
                Text(data.end.displayDate(), Modifier.weight(1f), style = style, textAlign = TextAlign.End)
            }
        }
    }
}

/**
 * Identifies a trend with a line sample and text that screen readers can read.
 * @param label Name or date range of the trend.
 * @param color Line color used in the plot.
 * @param dashed Whether the sample displays a dashed line.
 */
@Composable
private fun TrendLegend(label: String, color: Color, dashed: Boolean = false) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Canvas(Modifier.size(width = 22.dp, height = 10.dp)) {
            val dash = if (dashed) PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx())) else null
            drawLine(color, Offset(0f, center.y), Offset(size.width, center.y),
                strokeWidth = 2.dp.toPx(), pathEffect = dash)
        }
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
