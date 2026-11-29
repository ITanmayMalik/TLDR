package com.tldr.workspace.feature.work.data

import com.tldr.workspace.core.workspace.value
import java.time.LocalDate
import org.json.JSONObject

internal data class BurndownPoint(val day: LocalDate, val remaining: Int)

internal data class Burndown(
    val start: LocalDate,
    val end: LocalDate,
    val baseline: BurndownPoint?,
    val points: List<BurndownPoint>,
    val scheduled: Boolean,
) {
    val maximum get() = maxOf(1, baseline?.remaining ?: 0, points.maxOfOrNull(BurndownPoint::remaining) ?: 0)
}

/**
 * Builds a daily burndown from the first known scope through today or the sprint end.
 * @param today Calendar date at which the actual series stops.
 * @param liveRemaining Current open issue count for an assigned sprint with no saved history.
 * @return Sprint dates, the dated baseline when known, and remaining work observations.
 */
internal fun JSONObject.burndown(today: LocalDate, liveRemaining: Int? = null): Burndown {
    val start = LocalDate.parse(value("start"))
    val end = LocalDate.parse(value("end"))
    val cutoff = minOf(end, today)
    val observations = optJSONObject("history").progressThrough(cutoff)
    val prior = observations.lastOrNull { it.day < start }
    val savedOpening = optInt("openingScope", -1).takeIf { it >= 0 && today >= start }
    val scheduled = today < start
    if (scheduled) {
        val planned = prior?.remaining ?: liveRemaining
        return Burndown(start, end, planned?.let { BurndownPoint(start, it) }, emptyList(), scheduled = true)
    }

    val inSprint = observations.filter { it.day >= start }.ifEmpty {
        if (prior == null && savedOpening == null && liveRemaining != null && today <= end) {
            listOf(BurndownPoint(today, liveRemaining))
        } else emptyList()
    }
    val first = inSprint.firstOrNull()
    val peaks = optJSONObject("dailyPeaks")
    val baselineDay = if (savedOpening != null || prior != null) start else first?.day
    val baseline = baselineDay?.let { day ->
        val dayEnd = first?.takeIf { it.day == day }?.remaining ?: 0
        val dayPeak = peaks?.optInt(day.toString()) ?: 0
        BurndownPoint(day, savedOpening ?: maxOf(prior?.remaining ?: 0, dayEnd, dayPeak))
    }
    val points = buildList {
        if (baseline != null) {
            add(baseline)
            for (observation in inSprint) {
                val peak = peaks?.optInt(observation.day.toString()) ?: 0
                if (peak > maxOf(last().remaining, observation.remaining)) {
                    add(BurndownPoint(observation.day, peak))
                }
                if (last() != observation) add(observation)
            }
            if (last().day < cutoff) add(BurndownPoint(cutoff, last().remaining))
        }
    }
    return Burndown(start, end, baseline, points, scheduled = false)
}

/**
 * Parses stored daily snapshots through the requested date in chronological order.
 * @param cutoff Latest day eligible for display.
 * @return Valid recorded observations.
 */
private fun JSONObject?.progressThrough(cutoff: LocalDate): List<BurndownPoint> {
    val history = this ?: return emptyList()
    return history.keys().asSequence().mapNotNull { key ->
        val day = runCatching { LocalDate.parse(key) }.getOrNull() ?: return@mapNotNull null
        val count = history.optInt(key, -1)
        if (day <= cutoff && count >= 0) BurndownPoint(day, count) else null
    }.sortedBy(BurndownPoint::day).toList()
}
