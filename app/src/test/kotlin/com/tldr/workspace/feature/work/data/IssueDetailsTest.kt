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
        assertTrue(issue.writeIssueDetails(IssueDetails(" Lee ", IssuePriority.High, due, listOf("Android", "android", "  "))))
        val stored = JSONObject(issue.toString()).readIssueDetails()
        assertEquals(IssueDetails("Lee", IssuePriority.High, due, listOf("Android")), stored)
        assertFalse(issue.writeIssueDetails(stored))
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
}
