package com.tldr.workspace.feature.work.data

import com.tldr.workspace.core.workspace.item
import com.tldr.workspace.core.workspace.value
import com.tldr.workspace.feature.projects.data.Project
import java.time.LocalDate
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SprintBurndownTest {
    private val start = LocalDate.of(2026, 11, 20)
    private val end = start.plusDays(6)

    /** Preserves opening scope when issues close on the first day. */
    @Test
    fun firstDayCompletionDoesNotLowerIdealBaseline() {
        val project = item("Project")
        val sprint = project.addSprint("Sprint", start, end)
        val first = project.writeTask(null, "Task", null, "First", "")
        val second = project.writeTask(null, "Task", null, "Second", "")
        project.moveTask(first, sprint, start)
        project.moveTask(second, sprint, start)
        project.updateStatus(first, "Done", start)

        val chart = sprint.burndown(start)
        assertEquals(BurndownPoint(start, 2), chart.baseline)
        assertEquals(listOf(BurndownPoint(start, 2), BurndownPoint(start, 1)), chart.points)
    }

    /** Reflects scope changes and reopened issues without rewriting the ideal line. */
    @Test
    fun movingAndReopeningChangeActualCounts() {
        val project = item("Project")
        val sprint = project.addSprint("Sprint", start, end)
        val nextSprint = project.addSprint("Next", start, end)
        val first = project.writeTask(null, "Task", null, "First", "")
        val second = project.writeTask(null, "Task", null, "Second", "")
        project.moveTask(first, sprint, start.minusDays(1))
        project.moveTask(second, sprint, start.minusDays(1))
        project.updateStatus(first, "Done", start.plusDays(1))
        project.moveTask(second, nextSprint, start.plusDays(2))
        project.updateStatus(first, "In review", start.plusDays(3))

        val chart = sprint.burndown(start.plusDays(5))
        assertEquals(BurndownPoint(start, 2), chart.baseline)
        assertEquals(listOf(2, 1, 0, 1, 1), chart.points.map(BurndownPoint::remaining))
        assertEquals(start.plusDays(5), chart.points.last().day)
        assertEquals(1, nextSprint.burndown(start.plusDays(5)).points.last().remaining)
    }

    /** Stops the actual trend at the sprint end despite later changes to its issues. */
    @Test
    fun completedSprintIgnoresLaterChanges() {
        val project = item("Project")
        val sprint = project.addSprint("Sprint", start, end)
        val task = project.writeTask(null, "Task", null, "First", "")
        project.moveTask(task, sprint, start)
        project.updateStatus(task, "Done", end.plusDays(1))

        val chart = sprint.burndown(end.plusDays(2))
        assertEquals(BurndownPoint(end, 1), chart.points.last())
        assertFalse(sprint.getJSONObject("history").has(end.plusDays(1).toString()))
    }

    /** Uses prior planning scope for old records and leaves future dates unplotted. */
    @Test
    fun legacyAndFutureSprintsUseKnownHistory() {
        val sprint = JSONObject()
            .put("start", start.toString()).put("end", end.toString())
            .put("history", JSONObject()
                .put(start.minusDays(1).toString(), 4)
                .put(start.toString(), 2)
                .put(end.toString(), 0))
        val scheduled = sprint.burndown(start.minusDays(1))
        assertEquals(BurndownPoint(start, 4), scheduled.baseline)
        assertTrue(scheduled.points.isEmpty())
        val current = sprint.burndown(start.plusDays(2))
        assertEquals(BurndownPoint(start, 4), current.baseline)
        assertEquals(BurndownPoint(start.plusDays(2), 2), current.points.last())
    }

    /** Starts an older late-tracked sprint at its first observation without inventing earlier counts. */
    @Test
    fun legacyLateTrackingDoesNotDrawFakeZeroHistory() {
        val firstDay = start.plusDays(3)
        val sprint = item("Backdated").put("start", start.toString()).put("end", end.toString())
            .put("history", JSONObject().put(firstDay.toString(), 1))
        val chart = sprint.burndown(firstDay.plusDays(1), liveRemaining = 1)

        assertEquals(BurndownPoint(firstDay, 1), chart.baseline)
        assertEquals(listOf(BurndownPoint(firstDay, 1), BurndownPoint(firstDay.plusDays(1), 1)), chart.points)
    }

    /** Retains the first recorded scope when tasks are added and closed after a backdated start. */
    @Test
    fun lateFirstDayRetainsScopeBeforeSameDayCompletion() {
        val project = item("Project")
        val sprint = project.addSprint("Backdated", start, end)
        val observed = start.plusDays(3)
        val tasks = List(4) { project.writeTask(null, "Task", null, "Issue ${it + 1}", "") }
        tasks.forEach { project.moveTask(it, sprint, observed) }
        tasks.take(3).forEach { project.updateStatus(it, "Done", observed) }

        val chart = JSONObject(sprint.toString()).burndown(observed)
        assertEquals(BurndownPoint(observed, 4), chart.baseline)
        assertEquals(listOf(BurndownPoint(observed, 4), BurndownPoint(observed, 1)), chart.points)
    }

    /** Keeps a known zero baseline and shows work that is added and closed on a later day. */
    @Test
    fun laterSameDayWorkIsVisibleFromKnownZero() {
        val project = item("Project")
        val sprint = project.addSprint("Sprint", start, end)
        project.recordProgress(sprint.value("id"), start)
        val observed = start.plusDays(2)
        val task = project.writeTask(null, "Task", null, "Issue", "")
        project.moveTask(task, sprint, observed)
        project.updateStatus(task, "Done", observed)

        val chart = sprint.burndown(observed)
        assertEquals(BurndownPoint(start, 0), chart.baseline)
        assertEquals(listOf(BurndownPoint(start, 0), BurndownPoint(observed, 1), BurndownPoint(observed, 0)), chart.points)
    }

    /** Shows current data for older active sprints while leaving unknown closed periods blank. */
    @Test
    fun undatedIssuesProvideLiveCountOnlyWhileSprintIsOpen() {
        val sprint = item("Old sprint").put("start", start.toString()).put("end", end.toString())
        val activeDay = start.plusDays(3)

        assertEquals(listOf(BurndownPoint(activeDay, 2)), sprint.burndown(activeDay, liveRemaining = 2).points)
        val closed = sprint.burndown(end.plusDays(1), liveRemaining = 2)
        assertNull(closed.baseline)
        assertTrue(closed.points.isEmpty())
    }
}
