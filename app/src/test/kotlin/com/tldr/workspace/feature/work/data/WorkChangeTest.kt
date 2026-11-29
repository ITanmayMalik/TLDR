package com.tldr.workspace.feature.work.data

import com.tldr.workspace.core.workspace.Transaction
import com.tldr.workspace.core.workspace.item
import com.tldr.workspace.core.workspace.value
import com.tldr.workspace.data.WorkStatus
import com.tldr.workspace.feature.projects.data.Project
import java.time.LocalDate
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WorkChangeTest {
    /** Previews the new issue status without editing the original workspace snapshot. */
    @Test
    fun previewIsIsolatedAndReverseRequiresTheExpectedStatus() {
        val issue = WorkItem("issue", "Title", "", WorkType.Task, WorkStatus.NotStarted, null)
        val project = Project("project", "Project", emptyList(), listOf(issue), emptyList(), emptyList(), false)
        val workspace = listOf(project)
        val change = WorkChange(project.id, issue.id, WorkEdit.Status(WorkStatus.NotStarted, WorkStatus.Done))
        val preview = requireNotNull(workspace.previewWork(change))

        assertEquals(WorkStatus.NotStarted, workspace.single().tasks.single().status)
        assertEquals(WorkStatus.Done, preview.single().tasks.single().status)
        assertNull(workspace.previewWork(change.reverse()))
        assertEquals(workspace, preview.previewWork(change.reverse()))
    }

    /** An old undo cannot replace a later sprint assignment or log an extra activity event. */
    @Test
    fun staleSprintUndoLeavesLaterAssignmentIntact() {
        val project = item("Project")
        val projectId = project.value("id")
        val start = LocalDate.now()
        val first = project.addSprint("First", start, start.plusDays(5))
        val second = project.addSprint("Second", start, start.plusDays(5))
        val issue = project.writeTask(null, WorkType.Task.name, null, "Issue", "")
        val change = WorkChange(projectId, issue.value("id"), WorkEdit.Sprint(null, first.value("id")))
        val transaction = Transaction(JSONArray().put(project))

        assertEquals(WORK_CHANGED, transaction.applyWorkChange(change, "Casey"))
        transaction.move(projectId, issue.value("id"), second.value("id"), "Casey")
        assertEquals(WORK_STALE, transaction.applyWorkChange(change.reverse(), "Casey"))
        assertEquals(second.value("id"), issue.value("sprint"))
        assertEquals(2, project.readWorkActivity().size)
    }
}
