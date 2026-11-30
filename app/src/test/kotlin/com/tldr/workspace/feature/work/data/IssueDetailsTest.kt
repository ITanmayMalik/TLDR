package com.tldr.workspace.feature.work.data

import com.tldr.workspace.core.workspace.item
import com.tldr.workspace.core.workspace.items
import com.tldr.workspace.core.workspace.value
import com.tldr.workspace.data.IssuePriority
import com.tldr.workspace.data.WorkStatus
import java.time.Instant
import java.time.LocalDate
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

internal class IssueDetailsTest {
    /** Verifies that older issue records open with defaults and save normalized details. */
    @Test
    fun legacyRecordRoundTripsIssueDetails() {
        val issue = item("Older issue")
        assertEquals(IssueDetails(), issue.readIssueDetails())
        assertFalse(issue.writeIssueDetails(IssueDetails()))
        val due = LocalDate.of(2026, 12, 2)
        val completed = LocalDate.of(2026, 11, 29)
        assertTrue(issue.writeIssueDetails(IssueDetails(" Lee ", IssuePriority.High, due, listOf("Android", "android", "  "), completedOn = completed)))
        val stored = JSONObject(issue.toString()).readIssueDetails()
        assertEquals(IssueDetails("Lee", IssuePriority.High, due, listOf("Android"), completedOn = completed), stored)
        assertFalse(issue.writeIssueDetails(stored))
        assertTrue(issue.writeIssueDetails(stored.copy(completedOn = null)))
        assertNull(JSONObject(issue.toString()).readIssueDetails().completedOn)
    }

    /** Keeps assignment identity stable across name changes and preserves matching for legacy issue records. */
    @Test
    fun assignmentUsesMemberIdWithLegacyNameFallback() {
        val issue = item("Assigned issue")
        issue.writeIssueDetails(IssueDetails(assignee = "Lee"))
        assertTrue(issue.readIssueDetails().isAssignedTo("older-account", "lee"))
        issue.writeIssueDetails(IssueDetails(assignee = "Lee", assigneeUid = "new-account"))
        val details = JSONObject(issue.toString()).readIssueDetails()
        assertTrue(details.isAssignedTo("new-account", "Changed display name"))
        assertFalse(details.isAssignedTo("different-account", "Lee"))
        issue.writeIssueDetails(IssueDetails())
        assertFalse(issue.has("assigneeUid"))
        assertFalse(issue.readIssueDetails().isAssignedTo("new-account", "Lee"))
    }

    /** Verifies that comments retain their text and attribution while the feed keeps event metadata. */
    @Test
    fun commentAndEventRetainAttributionOnReload() {
        val project = item("Project")
        val issue = item("Issue").put("status", WorkStatus.InProgress.storedValue)
        val now = Instant.parse("2026-11-28T12:30:00Z")
        issue.writeIssueComment(" Lee ", " Comment body ", now)
        project.recordWorkActivity(issue, " Lee ", "commented on this issue", now)
        issue.put("status", WorkStatus.Done.storedValue)
        val comment = JSONObject(issue.toString()).readIssueComments().single()
        val event = JSONObject(project.toString()).readWorkActivity().single()
        assertEquals("Lee", comment.author)
        assertEquals(now, comment.at)
        assertEquals("Comment body", comment.body)
        assertEquals("Lee", event.actor)
        assertEquals(now, event.at)
        assertEquals(issue.value("id"), event.issueId)
        assertEquals("commented on this issue", event.action)
        assertEquals(WorkStatus.InProgress, event.status)
    }

    /** Restores status transitions from older activity and leaves unrelated events available for fallback. */
    @Test
    fun restoresLegacyActivityStatuses() {
        val project = item("Project")
        val activity = project.items("workActivity")
        activity.put(item("created this issue"))
        activity.put(item("moved this issue from Done to In progress"))
        activity.put(item("moved this issue to In review"))
        val events = project.readWorkActivity()
        assertEquals(WorkStatus.NotStarted, events[0].status)
        assertEquals(WorkStatus.InProgress, events[1].status)
        assertNull(events[2].status)
    }

    /** Defaults completion dates when marked Done, keeps pre-selected dates, clears on reopen, and shifts burndown. */
    @Test
    fun completedOnDefaultsPreservesClearsAndShiftsBurndown() {
        val start = LocalDate.of(2026, 11, 20)
        val end = start.plusDays(6)
        val today = start.plusDays(4)
        val project = item("Project")
        val sprint = project.addSprint("Sprint", start, end)
        val first = project.writeTask(null, "Task", null, "First", "", points = 5)
        val second = project.writeTask(null, "Task", null, "Second", "", points = 3)
        project.moveTask(first, sprint, start.minusDays(1))
        project.moveTask(second, sprint, start.minusDays(1))

        // Auto-defaults completedOn to the completion date and clears if reopened.
        project.updateStatus(first, "Done", start.plusDays(3))
        assertEquals(start.plusDays(3), first.readIssueDetails().completedOn)
        project.updateStatus(first, "In review", today)
        assertNull(first.readIssueDetails().completedOn)

        // Preserves a pre-selected completion date when subsequently marked Done on a fresh sprint.
        val secondProject = item("Second Project")
        val secondSprint = secondProject.addSprint("Sprint", start, end)
        val taskA = secondProject.writeTask(null, "Task", null, "First", "", points = 5)
        val taskB = secondProject.writeTask(null, "Task", null, "Second", "", points = 3)
        secondProject.moveTask(taskA, secondSprint, start.minusDays(1))
        secondProject.moveTask(taskB, secondSprint, start.minusDays(1))

        val preselected = start.plusDays(1)
        assertTrue(secondProject.updateCompletedOn(taskA, preselected, today))
        secondProject.updateStatus(taskA, "Done", today)
        assertEquals(preselected, taskA.readIssueDetails().completedOn)

        val chartBeforeEdit = secondSprint.burndown(today, liveRemaining = 3, byPoints = true)
        assertEquals(listOf(8, 3, 3), chartBeforeEdit.points.map(BurndownPoint::remaining))

        // Changing completion date later and back adjusts burndown history cleanly without spikes.
        val shifted = start.plusDays(2)
        assertTrue(secondProject.updateCompletedOn(taskA, shifted, today))
        assertEquals(shifted, taskA.readIssueDetails().completedOn)
        assertEquals(
            listOf(8, 8, 3, 3),
            secondSprint.burndown(today, liveRemaining = 3, byPoints = true).points.map(BurndownPoint::remaining),
        )
        assertTrue(secondProject.updateCompletedOn(taskA, preselected, today))
        val restored = secondSprint.burndown(today, liveRemaining = 3, byPoints = true).points
        assertEquals(3, restored.first { it.day == preselected }.remaining)
        assertEquals(3, restored.last().remaining)
    }
}
