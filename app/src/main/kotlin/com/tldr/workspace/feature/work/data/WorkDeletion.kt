package com.tldr.workspace.feature.work.data

import com.tldr.workspace.core.workspace.Transaction
import com.tldr.workspace.core.workspace.items
import com.tldr.workspace.core.workspace.objects
import com.tldr.workspace.core.workspace.removeItem
import com.tldr.workspace.core.workspace.value
import com.tldr.workspace.data.WorkStatus

/**
 * Deletes a task and records the revised sprint count in the private owner workspace.
 * @param projectId Owning project.
 * @param taskId Task or bug to remove.
 */
internal fun Transaction.deleteTask(projectId: String, taskId: String) {
    val project = project(projectId)
    val tasks = project.items("tasks")
    val task = tasks.objects().firstOrNull { it.value("id") == taskId } ?: return
    val sprintId = task.value("sprint")
    if (task.readWorkStatus() != WorkStatus.Done) project.captureProgressBeforeReduction(sprintId, java.time.LocalDate.now())
    tasks.removeItem(taskId)
    project.recordProgress(sprintId)
    val activity = project.items("workActivity")
    for (index in activity.length() - 1 downTo 0) {
        if (activity.optJSONObject(index).value("issue") == taskId) activity.remove(index)
    }
}

/**
 * Deletes a sprint and returns its assigned tasks to the backlog.
 * @param projectId Owning project.
 * @param sprintId Sprint to remove.
 */
internal fun Transaction.deleteSprint(projectId: String, sprintId: String) {
    val project = project(projectId)
    if (!project.items("sprints").removeItem(sprintId)) return
    project.items("tasks").objects().filter { it.value("sprint") == sprintId }.forEach { it.put("sprint", "") }
}
