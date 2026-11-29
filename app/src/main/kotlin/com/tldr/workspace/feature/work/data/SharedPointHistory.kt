package com.tldr.workspace.feature.work.data

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

internal const val POINT_EVENT_ID = "pointEventId"
internal const val POINT_EVENTS = "workPointEvents"

internal data class PointScope(val sprint: String = "", val points: Int = 0)
internal data class SharedPointEvent(val time: Instant, val before: PointScope, val after: PointScope)

/**
 * Converts an issue snapshot into its contribution to an active sprint.
 * @param sprint Assigned sprint ID, or blank for the backlog.
 * @param status Stored workflow state.
 * @param points Optional estimate.
 * @return The scope that affects the chart, or an empty contribution.
 */
internal fun pointScope(sprint: String, status: String, points: Int?): PointScope =
    if (sprint.isNotBlank() && status != "Done" && points != null) PointScope(sprint, points) else PointScope()

/**
 * Replays shared issue changes in server time. All devices use UTC reporting days.
 * @param sprint Sprint whose chart is open.
 * @param events Committed scope changes affecting the sprint.
 * @param today Current UTC date.
 * @return Remaining point history and sprint baseline.
 */
internal fun SharedSprint.pointBurndown(events: List<SharedPointEvent>, today: LocalDate = LocalDate.now(ZoneOffset.UTC)): Burndown {
    val cutoff = minOf(today, end)
    var remaining = 0
    val daily = sortedMapOf<LocalDate, Int>()
    val peaks = mutableMapOf<LocalDate, Int>()
    for ((time, changes) in events.groupBy(SharedPointEvent::time).toSortedMap()) {
        val day = time.atOffset(ZoneOffset.UTC).toLocalDate()
        if (day > cutoff) break
        val prior = remaining
        remaining += changes.sumOf { event ->
            (if (event.after.sprint == id) event.after.points else 0) -
                (if (event.before.sprint == id) event.before.points else 0)
        }
        daily[day] = remaining
        peaks[day] = maxOf(peaks[day] ?: 0, prior, remaining)
    }
    val opening = daily.entries.lastOrNull { it.key < start }?.value
    return buildBurndown(start, end, today, daily.map { BurndownPoint(it.key, it.value) }, peaks, opening)
}
