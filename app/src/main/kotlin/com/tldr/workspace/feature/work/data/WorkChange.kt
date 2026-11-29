package com.tldr.workspace.feature.work.data

import com.tldr.workspace.core.workspace.value
import com.tldr.workspace.data.WorkStatus
import com.tldr.workspace.feature.projects.data.Project
import org.json.JSONObject

internal const val WORK_CHANGED = "changed"
internal const val WORK_STALE = "stale"

internal data class WorkChange(val projectId: String, val issueId: String, val edit: WorkEdit) {
    /**
     * Reverses this edit while requiring the original target value to still be present.
     * @return The inverse change for Undo.
     */
    fun reverse(): WorkChange = copy(edit = when (edit) {
        is WorkEdit.Status -> WorkEdit.Status(edit.after, edit.before)
        is WorkEdit.Sprint -> WorkEdit.Sprint(edit.after, edit.before)
    })
}

internal sealed interface WorkEdit {
    data class Status(val before: WorkStatus, val after: WorkStatus) : WorkEdit
    data class Sprint(val before: String?, val after: String?) : WorkEdit
}

/**
 * Produces an immediate workspace preview when the issue and expected value still match.
 * @param change Conditional edit to preview.
 * @return Project snapshot with the preview applied, or null if the edit is stale or a no-op.
 */
internal fun List<Project>.previewWork(change: WorkChange): List<Project>? {
    val project = firstOrNull { it.id == change.projectId } ?: return null
    val task = project.tasks.firstOrNull { it.id == change.issueId } ?: return null
    val updated = when (val edit = change.edit) {
        is WorkEdit.Status -> task.takeIf { it.status == edit.before && edit.before != edit.after }?.copy(status = edit.after)
        is WorkEdit.Sprint -> task.takeIf { it.sprintId == edit.before && edit.before != edit.after }?.copy(sprintId = edit.after)
    } ?: return null
    return map { item ->
        if (item.id == project.id) project.copy(tasks = project.tasks.map { if (it.id == task.id) updated else it })
        else item
    }
}

/**
 * Converts a persisted status into the workflow enum used by the board.
 * @return Saved status or the default workflow state for older entries.
 */
internal fun JSONObject.readWorkStatus(): WorkStatus =
    WorkStatus.entries.firstOrNull { it.storedValue == value("status") } ?: WorkStatus.NotStarted
