package com.tldr.workspace.feature.work.data

import java.util.Locale

internal enum class BurndownExportFormat(val extension: String, val mimeType: String, val label: String) {
    Png("png", "image/png", "PNG"),
    Pdf("pdf", "application/pdf", "PDF"),
}

internal data class BurndownAxisScale(val intervals: Int, val step: Long, val maximum: Long)

/**
 * Computes evenly spaced chart intervals covering [rawMaximum].
 * @param rawMaximum Peak story point or issue value on the chart.
 * @return Axis interval count, step size, and scaled ceiling.
 */
internal fun burndownAxisScale(rawMaximum: Int): BurndownAxisScale {
    val safeMax = rawMaximum.coerceAtLeast(1)
    val intervals = minOf(safeMax, 4)
    val step = (safeMax.toLong() + intervals - 1) / intervals
    return BurndownAxisScale(intervals, step, step * intervals)
}

/**
 * Formats the primary status summary line shared by the on-screen and exported burndown reports.
 * @param data Sprint dates, baseline, and remaining observations.
 * @return Human-readable status summary.
 */
internal fun burndownSummaryText(data: Burndown): String {
    val latest = data.points.lastOrNull()
    val baseline = data.baseline
    return when {
        data.scheduled && baseline != null -> "${baseline.remaining} pt planned · Sprint has not started"
        data.scheduled -> "Sprint has not started"
        latest == null || baseline == null -> "No story point history yet"
        baseline.day == data.start -> "${latest.remaining} pt remaining · ${baseline.remaining} at sprint start"
        else -> "${latest.remaining} pt remaining · ${baseline.remaining} when tracking began"
    }
}

/**
 * Builds a sanitized export filename for a sprint burndown chart.
 * @param sprintTitle Sprint display title.
 * @param format Requested image or document format.
 * @return Safe filename ending in `.png` or `.pdf`.
 */
internal fun burndownExportFileName(sprintTitle: String, format: BurndownExportFormat): String {
    val slug = sprintTitle.trim()
        .lowercase(Locale.ROOT)
        .replace(Regex("[^a-z0-9]+"), "-")
        .trim('-')
        .take(48)
        .trimEnd('-')
        .ifBlank { "sprint" }
    return "$slug-burndown.${format.extension}"
}
