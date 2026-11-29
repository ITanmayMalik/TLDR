package com.tldr.workspace.feature.work.data

import com.tldr.workspace.core.workspace.Transaction
import com.tldr.workspace.core.workspace.items
import com.tldr.workspace.core.workspace.requireItem
import com.tldr.workspace.core.workspace.value
import com.tldr.workspace.data.WorkStatus
import java.time.LocalDate
import org.json.JSONObject

internal const val MAX_STORY_POINTS = 999
internal const val STORY_POINTS = "storyPoints"

/**
 * Reads an optional estimate from either supported persistence format.
 * @param value Stored numeric value, if any.
 * @return A supported whole-number estimate or null for unestimated work.
 */
internal fun storyPoints(value: Any?): Int? = when (value) {
    is Int -> value.takeIf { it in 1..MAX_STORY_POINTS }
    is Long -> value.takeIf { it in 1L..MAX_STORY_POINTS.toLong() }?.toInt()
    else -> null
}

/**
 * Changes a private issue's estimate and records the effect on its sprint.
 * @param projectId Owning project.
 * @param taskId Issue to estimate.
 * @param points Estimate, or null to clear it.
 * @param actor Local editor's display name.
 */
internal fun Transaction.estimateTask(projectId: String, taskId: String, points: Int?, actor: String) {
    val project = project(projectId)
    val task = project.items("tasks").requireItem(taskId)
    if (project.updateStoryPoints(task, points)) {
        project.recordWorkActivity(task, actor, "updated the story points")
    }
}

/**
 * Changes an estimate and preserves the remaining points before a reduction.
 * @param task Existing issue JSON record.
 * @param points New estimate, or null to clear it.
 * @param today Local reporting date.
 * @return Whether the estimate changed.
 */
internal fun JSONObject.updateStoryPoints(task: JSONObject, points: Int?, today: LocalDate = LocalDate.now()): Boolean {
    require(points == null || points in 1..MAX_STORY_POINTS)
    val previous = storyPoints(task.opt(STORY_POINTS))
    if (previous == points) return false
    val sprintId = task.value("sprint")
    val open = task.readWorkStatus() != WorkStatus.Done
    if (open && (previous ?: 0) > (points ?: 0)) captureProgressBeforeReduction(sprintId, today, pointsOnly = true)
    task.put(STORY_POINTS, points)
    if (open) recordProgress(sprintId, today, pointsOnly = true)
    return true
}
