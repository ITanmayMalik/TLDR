package com.tldr.workspace.feature.work.data

import com.tldr.workspace.core.workspace.item
import com.tldr.workspace.core.workspace.items
import com.tldr.workspace.core.workspace.objects
import com.tldr.workspace.core.workspace.value
import java.time.LocalDate
import org.json.JSONObject

/**
 * Adds a dated sprint to the project.
 *
 * @param name Display name of the sprint.
 * @param start First calendar day of the sprint.
 * @param end Final calendar day of the sprint.
 * @return The new sprint record.
 */
internal fun JSONObject.addSprint(name: String, start: LocalDate, end: LocalDate): JSONObject {
    val sprint = item(name.trim()).put("start", start.toString()).put("end", end.toString())
    items("sprints").put(sprint)
    return sprint
}

/**
 * Creates a work item or edits an existing item's title and description.
 *
 * @param task Existing work item, when editing.
 * @param type Work item type, either task or bug.
 * @param sprint Sprint assignment, or null for the backlog.
 * @param title Display title of the work item.
 * @param description Details of the task or reproduction steps for a bug.
 * @return The newly saved or updated work item.
 */
internal fun JSONObject.writeTask(task: JSONObject?, type: String, sprint: JSONObject?, title: String, description: String): JSONObject {
    val entry = task ?: item(title.trim())
    entry.put("name", title.trim()).put("description", description)
    if (task == null) {
        val sprintId = sprint.value("id")
        entry.put("type", type).put("status", "Not started").put("sprint", sprintId)
        val tasks = items("tasks")
        val lastIssue = tasks.objects().mapIndexed { index, item -> item.optInt("issueNumber", index + 1) }
            .maxOrNull() ?: 0
        tasks.put(entry.put("issueNumber", lastIssue + 1))
        recordProgress(sprintId)
    }
    return entry
}

/**
 * Updates a work item's workflow status and records remaining sprint work.
 *
 * @param task Work item whose status changed.
 * @param status New workflow status.
 * @param today Date used to record sprint progress.
 */
internal fun JSONObject.updateStatus(task: JSONObject, status: String, today: LocalDate = LocalDate.now()) {
    val old = task.value("status")
    if (old == status) return
    val sprintId = task.value("sprint")
    if (status == "Done") captureProgressBeforeReduction(sprintId, today)
    task.put("status", status)
    recordProgress(sprintId, today)
}

/**
 * Moves a work item and records remaining work for the affected sprints.
 *
 * @param task Work item to move.
 * @param sprint Destination sprint, or null for the backlog.
 * @param today Date used to record both sprint counts.
 */
internal fun JSONObject.moveTask(task: JSONObject, sprint: JSONObject?, today: LocalDate = LocalDate.now()) {
    val previous = task.value("sprint")
    val next = sprint.value("id")
    if (previous == next) return
    if (task.value("status") != "Done") captureProgressBeforeReduction(previous, today)
    task.put("sprint", next)
    recordProgress(previous, today)
    recordProgress(next, today)
}

/**
 * Records the latest count of unfinished work for a day through the sprint end.
 *
 * @param sprintId Identifier of the affected sprint, or an empty string for backlog work.
 * @param today Date of the work change.
 */
internal fun JSONObject.recordProgress(sprintId: String, today: LocalDate = LocalDate.now()) {
    val sprint = findSprint(sprintId) ?: return
    if (today > LocalDate.parse(sprint.value("end"))) return
    val history = sprint.optJSONObject("history") ?: JSONObject().also { sprint.put("history", it) }
    history.put(today.toString(), remainingIn(sprintId))
}

/**
 * Retains the count before a reduction can overwrite that day's history entry.
 * @param sprintId Sprint losing unfinished work.
 * @param today Date of the change.
 */
internal fun JSONObject.captureProgressBeforeReduction(sprintId: String, today: LocalDate) {
    val sprint = findSprint(sprintId) ?: return
    val start = LocalDate.parse(sprint.value("start"))
    if (today !in start..LocalDate.parse(sprint.value("end"))) return
    val day = today.toString()
    val remaining = remainingIn(sprintId)
    val peaks = sprint.optJSONObject("dailyPeaks") ?: JSONObject().also { sprint.put("dailyPeaks", it) }
    if (remaining > peaks.optInt(day)) peaks.put(day, remaining)
    if (today == start && !sprint.has("openingScope")) {
        val beforeStart = sprint.optJSONObject("history")?.let { history ->
            history.keys().asSequence().filter { it < day }.maxOrNull()?.let(history::optInt)
        } ?: 0
        sprint.put("openingScope", maxOf(beforeStart, remaining))
    }
}

/**
 * Finds a sprint by ID.
 * @param sprintId Sprint ID, or empty for the backlog.
 * @return The sprint record when available.
 */
private fun JSONObject.findSprint(sprintId: String): JSONObject? =
    if (sprintId.isEmpty()) null else items("sprints").objects().firstOrNull { it.value("id") == sprintId }

/**
 * Counts unfinished issues in a sprint.
 * @param sprintId Sprint assignment to count.
 * @return Number of issues whose workflow status is open.
 */
private fun JSONObject.remainingIn(sprintId: String): Int =
    items("tasks").objects().count { it.value("sprint") == sprintId && it.value("status") != "Done" }
