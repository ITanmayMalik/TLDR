package com.tldr.workspace.feature.work.data

import com.tldr.workspace.core.workspace.item
import java.time.LocalDate
import java.time.ZoneOffset
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StoryPointBurndownTest {
    private val start = LocalDate.of(2026, 11, 20)
    private val end = start.plusDays(5)

    /** Weights completion by estimates across every status and never assigns points to unestimated work. */
    @Test
    fun completionTotalsUseStoryPointsAcrossWorkflowStates() {
        val project = item("Project")
        val tasks = listOf(
            project.writeTask(null, "Task", null, "Done", "", points = 8).put("status", "Done"),
            project.writeTask(null, "Task", null, "Not started", "", points = 5),
            project.writeTask(null, "Task", null, "In progress", "", points = 3).put("status", "In progress"),
            project.writeTask(null, "Task", null, "In review", "", points = 2).put("status", "In review"),
            project.writeTask(null, "Task", null, "Unestimated", ""),
        )
        val issues = project.readTasks()
        assertEquals(5, tasks.size)
        assertEquals(StoryPointTotals(8, 10, 1), storyPointTotals(issues))
        assertEquals(18, storyPointTotals(issues).total)
        val reopened = issues.map { if (it.title == "Done") it.copy(status = com.tldr.workspace.data.WorkStatus.InProgress) else it }
        assertEquals(StoryPointTotals(0, 18, 1), storyPointTotals(reopened))
        assertEquals(StoryPointTotals(0, 0, 0), storyPointTotals(emptyList()))
    }

    /** Persists story points and keeps the legacy issue metric and original baseline independent. */
    @Test
    fun privatePointsBurnByEstimateAndTrackScopeChanges() {
        val project = item("Project")
        val sprint = project.addSprint("Sprint", start, end)
        val first = project.writeTask(null, "Task", null, "First", "", points = 5)
        val second = project.writeTask(null, "Task", null, "Second", "", points = 2)
        val unestimated = project.writeTask(null, "Task", null, "Unestimated", "")
        for (task in listOf(first, second, unestimated)) project.moveTask(task, sprint, start.minusDays(1))
        project.updateStatus(first, "Done", start)
        project.updateStoryPoints(second, 4, start.plusDays(1))
        project.updateStatus(first, "In review", start.plusDays(2))
        project.updateStoryPoints(first, null, start.plusDays(3))
        project.moveTask(second, null, start.plusDays(4))
        project.moveTask(second, sprint, end.plusDays(1))

        val saved = JSONObject(project.toString())
        assertEquals(listOf(null, 4, null), saved.readTasks().map(WorkItem::storyPoints))
        val chart = sprint.burndown(end.plusDays(2), liveRemaining = 4, byPoints = true)
        assertEquals(BurndownPoint(start, 7), chart.baseline)
        assertEquals(listOf(7, 2, 4, 9, 4, 0, 0), chart.points.map(BurndownPoint::remaining))
        assertEquals(end, chart.points.last().day)
        assertEquals(3, sprint.burndown(start).baseline?.remaining)
    }

    /** Never interprets an older sprint's saved issue counts as story points. */
    @Test
    fun legacyHistoryRemainsIssueCounts() {
        val project = item("Project")
        val sprint = project.addSprint("Sprint", start, end)
        project.moveTask(project.writeTask(null, "Task", null, "Older task", ""), sprint, start)
        assertEquals(1, sprint.burndown(start).points.last().remaining)
        assertNull(sprint.burndown(start, byPoints = true).baseline)
    }

    /** Replays estimates, moves, reopenings, and removals in server time without changing opening scope. */
    @Test
    fun sharedHistoryUsesTheSprintContributionAndCutoff() {
        val sprint = SharedSprint("one", "First", start, end)
        val other = SharedSprint("two", "Second", start, end)
        val before = PointScope("one", 5)
        val updated = PointScope("one", 8)
        val moved = PointScope("two", 8)
        val empty = PointScope()
        val history = listOf(
            event(-1, empty, before), event(0, before, updated), event(1, updated, moved),
            event(2, empty, before), event(3, before, empty), event(6, empty, before),
        )
        val chart = sprint.pointBurndown(history.reversed(), end.plusDays(1))
        assertEquals(5, chart.baseline?.remaining)
        assertEquals(listOf(5, 8, 0, 5, 0, 0), chart.points.map(BurndownPoint::remaining))
        assertEquals(8, other.pointBurndown(history, end).points.last().remaining)
    }

    /**
     * Places a synthetic event at a UTC date relative to sprint start.
     * @param offset Day offset.
     * @param before Previous point contribution.
     * @param after Updated point contribution.
     * @return Dated event.
     */
    private fun event(offset: Long, before: PointScope, after: PointScope): SharedPointEvent =
        SharedPointEvent(start.plusDays(offset).atStartOfDay().toInstant(ZoneOffset.UTC), before, after)
}
