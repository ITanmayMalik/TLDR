package com.tldr.workspace.feature.work.data

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Test

class BurndownExportTest {
    /** Sanitizes sprint titles into safe PNG and PDF file names with a length limit and blank fallback. */
    @Test
    fun fileNamesSanitizeAndRespectFormatExtensions() {
        assertEquals(
            "mobile-launch-burndown.pdf",
            burndownExportFileName("Mobile Launch!", BurndownExportFormat.Pdf),
        )
        assertEquals(
            "q4-sprint-2-alpha-burndown.png",
            burndownExportFileName("  Q4 / Sprint #2: Alpha  ", BurndownExportFormat.Png),
        )
        assertEquals(
            "sprint-burndown.pdf",
            burndownExportFileName("   ///   ", BurndownExportFormat.Pdf),
        )
        val longName = burndownExportFileName("a".repeat(80), BurndownExportFormat.Png)
        assertEquals("${"a".repeat(48)}-burndown.png", longName)
    }

    /** Chooses neat evenly spaced vertical ticks covering 1, small, and 371-point sprints. */
    @Test
    fun axisScaleCoversPeakValuesEvenly() {
        assertEquals(BurndownAxisScale(intervals = 1, step = 1, maximum = 1), burndownAxisScale(1))
        assertEquals(BurndownAxisScale(intervals = 4, step = 1, maximum = 4), burndownAxisScale(4))
        assertEquals(BurndownAxisScale(intervals = 4, step = 93, maximum = 372), burndownAxisScale(371))
    }

    /** Produces matching summary strings across scheduled, empty, start-day, and late-tracking states. */
    @Test
    fun summaryTextMatchesChartLifecycleStates() {
        val start = LocalDate.of(2026, 11, 9)
        val end = LocalDate.of(2026, 11, 30)

        assertEquals(
            "371 pt planned · Sprint has not started",
            burndownSummaryText(
                Burndown(start, end, BurndownPoint(start, 371), emptyList(), scheduled = true),
            ),
        )
        assertEquals(
            "Sprint has not started",
            burndownSummaryText(Burndown(start, end, null, emptyList(), scheduled = true)),
        )
        assertEquals(
            "No story point history yet",
            burndownSummaryText(Burndown(start, end, null, emptyList(), scheduled = false)),
        )
        assertEquals(
            "26 pt remaining · 371 at sprint start",
            burndownSummaryText(
                Burndown(
                    start,
                    end,
                    BurndownPoint(start, 371),
                    listOf(BurndownPoint(start, 371), BurndownPoint(end.minusDays(1), 26)),
                    scheduled = false,
                ),
            ),
        )
        assertEquals(
            "18 pt remaining · 50 when tracking began",
            burndownSummaryText(
                Burndown(
                    start,
                    end,
                    BurndownPoint(start.plusDays(3), 50),
                    listOf(BurndownPoint(start.plusDays(3), 50), BurndownPoint(end.minusDays(1), 18)),
                    scheduled = false,
                ),
            ),
        )
    }
}
