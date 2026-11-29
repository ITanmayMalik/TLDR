package com.tldr.workspace.feature.work.data

import com.tldr.workspace.core.workspace.Transaction
import com.tldr.workspace.core.workspace.items
import com.tldr.workspace.feature.projects.data.createProject
import java.time.LocalDate
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class WorkDeletionTest {
    /** Keeps assigned tasks when their sprint is deleted and requires an exact case-sensitive project name. */
    @Test
    fun removesOnlyConfirmedRecords() {
        val transaction = Transaction(JSONArray())
        val project = transaction.createProject("Example Project")
        val start = LocalDate.of(2026, 11, 20)
        val sprint = transaction.createSprint(project, "First sprint", start, start.plusDays(5))
        val task = transaction.saveTask(project, null, sprint, WorkType.Task, "One issue", "")
        assertThrows(IllegalArgumentException::class.java) { transaction.deleteProject(project, "example project") }
        transaction.deleteSprint(project, sprint)
        val saved = transaction.project(project)
        assertEquals(0, saved.items("sprints").length())
        assertNull(saved.readTasks().single().sprintId)
        transaction.deleteTask(project, task)
        assertEquals(0, saved.readTasks().size)
        assertEquals(0, saved.readWorkActivity().size)
        transaction.deleteProject(project, "Example Project")
        transaction.deleteProject(project, "Example Project")
        assertFalse(transaction.hasProject(project))
    }
}
