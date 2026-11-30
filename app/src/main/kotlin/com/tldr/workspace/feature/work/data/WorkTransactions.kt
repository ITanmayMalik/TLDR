package com.tldr.workspace.feature.work.data

import com.tldr.workspace.core.workspace.Transaction
import com.tldr.workspace.core.workspace.items
import com.tldr.workspace.core.workspace.requireItem
import com.tldr.workspace.core.workspace.value
import com.tldr.workspace.data.WorkStatus
import java.time.LocalDate
import org.json.JSONObject

/**
 * Saves a sprint.
 * @param projectId Owning project ID.
 * @param name Sprint title.
 * @param start First day.
 * @param end Last day.
 * @return Stable sprint ID.
 */
internal fun Transaction.createSprint(projectId: String, name: String, start: LocalDate, end: LocalDate): String {
    require(end > start && end <= start.plusDays(366))
    return project(projectId).addSprint(name, start, end).value("id")
}

/**
 * Saves work item details.
 * @param projectId Owning project ID.
 * @param taskId Existing work item ID, or null for a new item.
 * @param sprintId Destination sprint ID, or null for backlog.
 * @param type Task or bug.
 * @param title Work item title.
 * @param description Work item details.
 * @param actor Display name of the local author.
 * @param points Optional estimate for a new issue.
 * @return Stable work item ID.
 */
internal fun Transaction.saveTask(
    projectId: String, taskId: String?, sprintId: String?, type: WorkType, title: String, description: String,
    actor: String = "", points: Int? = null,
): String {
    val project = project(projectId)
    val task = taskId?.let { project.items("tasks").requireItem(it) }
    val sprint = sprintId?.let { project.items("sprints").requireItem(it) }
    val changed = task == null || task.value("name") != title.trim() || task.value("description") != description
    val saved = project.writeTask(task, type.name, sprint, title, description, points)
    if (changed) project.recordWorkActivity(saved, actor, if (task == null) "created this issue" else "edited the description or title")
    return saved.value("id")
}

/**
 * Stores a bug report with its optional private attachment metadata.
 * @param projectId Owning project ID.
 * @param sprintId Sprint ID, or null for backlog.
 * @param title Bug title.
 * @param description Bug details.
 * @param attachment Copied attachment metadata.
 * @param actor Display name of the local reporter.
 * @return Stable bug ID.
 */
internal fun Transaction.reportBug(projectId: String, sprintId: String?, title: String, description: String, attachment: BugAttachment?, actor: String = ""): String {
    val id = saveTask(projectId, null, sprintId, WorkType.Bug, title, description, actor)
    if (attachment != null) {
        project(projectId).items("tasks").requireItem(id).put("attachment",
            JSONObject().put("id", attachment.id).put("name", attachment.name).put("mime", attachment.mime))
    }
    return id
}

/**
 * Changes a task's status and updates sprint progress.
 * @param projectId Owning project ID.
 * @param taskId Work item ID.
 * @param status New status.
 * @param actor Display name of the local editor.
 */
internal fun Transaction.setStatus(projectId: String, taskId: String, status: WorkStatus, actor: String = "") {
    val project = project(projectId)
    val task = project.items("tasks").requireItem(taskId)
    val previous = task.value("status").ifBlank { WorkStatus.NotStarted.storedValue }
    if (previous == status.storedValue) return
    project.updateStatus(task, status.storedValue)
    project.recordWorkActivity(task, actor, "moved this issue from $previous to ${status.storedValue}")
}

/**
 * Moves a task between the backlog and sprints.
 * @param projectId Owning project ID.
 * @param taskId Work item ID.
 * @param sprintId Destination sprint ID, or null for backlog.
 * @param actor Display name of the local editor.
 */
internal fun Transaction.move(projectId: String, taskId: String, sprintId: String?, actor: String = "") {
    val project = project(projectId)
    val task = project.items("tasks").requireItem(taskId)
    if (task.value("sprint") == sprintId.orEmpty()) return
    val sprint = sprintId?.let { project.items("sprints").requireItem(it) }
    project.moveTask(task, sprint)
    project.recordWorkActivity(task, actor, "moved this issue to ${sprint?.value("name") ?: "the backlog"}")
}

/**
 * Applies a status or sprint change only when the issue is still in the expected state.
 * @param update Issue and expected state transition.
 * @param actor Local author of the timeline event.
 * @return Recorded outcome for safe operation replay.
 */
internal fun Transaction.applyWorkChange(update: WorkChange, actor: String): String {
    val project = project(update.projectId)
    val task = project.items("tasks").requireItem(update.issueId)
    val edit = update.edit
    when (edit) {
        is WorkEdit.Status -> {
            val current = task.readWorkStatus()
            if (current != edit.before) return WORK_STALE
            setStatus(update.projectId, update.issueId, edit.after, actor)
        }
        is WorkEdit.Sprint -> {
            if (task.value("sprint").ifEmpty { null } != edit.before) return WORK_STALE
            move(update.projectId, update.issueId, edit.after, actor)
        }
    }
    return WORK_CHANGED
}

/**
 * Sets or clears a task's completion date and updates sprint history when completed.
 * @param projectId Owning project ID.
 * @param taskId Work item ID.
 * @param completedOn Selected completion date, or null to clear.
 * @param actor Display name of the local editor.
 */
internal fun Transaction.setCompletedOn(projectId: String, taskId: String, completedOn: LocalDate?, actor: String) {
    val project = project(projectId)
    val task = project.items("tasks").requireItem(taskId)
    if (project.updateCompletedOn(task, completedOn)) {
        project.recordWorkActivity(task, actor, "updated the completion date")
    }
}

/**
 * Updates the issue's assignment, priority, due date, completion date, and labels.
 * @param projectId Owning project ID.
 * @param taskId Work item ID.
 * @param details Updated issue fields.
 * @param actor Display name of the local editor.
 */
internal fun Transaction.saveIssueDetails(projectId: String, taskId: String, details: IssueDetails, actor: String) {
    val project = project(projectId)
    val task = project.items("tasks").requireItem(taskId)
    val dateChanged = project.updateCompletedOn(task, details.completedOn)
    val fieldsChanged = task.writeIssueDetails(details)
    if (dateChanged || fieldsChanged) project.recordWorkActivity(task, actor, "updated the issue fields")
}

/**
 * Posts a local comment on an issue.
 * @param projectId Owning project ID.
 * @param taskId Work item ID.
 * @param author Display name of the local author.
 * @param message Comment body.
 */
internal fun Transaction.addIssueComment(projectId: String, taskId: String, author: String, message: String) {
    val project = project(projectId)
    val task = project.items("tasks").requireItem(taskId)
    task.writeIssueComment(author, message)
    project.recordWorkActivity(task, author, "commented on this issue")
}
