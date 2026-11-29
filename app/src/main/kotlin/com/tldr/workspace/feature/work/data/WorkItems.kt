package com.tldr.workspace.feature.work.data

import com.tldr.workspace.core.workspace.item
import com.tldr.workspace.core.workspace.items
import com.tldr.workspace.core.workspace.objects
import com.tldr.workspace.core.workspace.value
import com.tldr.workspace.data.WorkStatus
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
 * @param points Optional estimate for a new issue.
 * @return The newly saved or updated work item.
 */
internal fun JSONObject.writeTask(
    task: JSONObject?, type: String, sprint: JSONObject?, title: String, description: String, points: Int? = null,
): JSONObject {
    require(points == null || points in 1..MAX_STORY_POINTS)
    val entry = task ?: item(title.trim())
    entry.put("name", title.trim()).put("description", description)
    if (task == null) {
        val sprintId = sprint.value("id")
        entry.put("type", type).put("status", "Not started").put("sprint", sprintId)
        entry.put(STORY_POINTS, points)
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
 * Records remaining work for a day through the sprint end.
 *
 * @param sprintId Identifier of the affected sprint, or an empty string for backlog work.
 * @param today Date of the work change.
 * @param pointsOnly Whether the mutation only affects estimates.
 */
internal fun JSONObject.recordProgress(sprintId: String, today: LocalDate = LocalDate.now(), pointsOnly: Boolean = false) {
    val sprint = findSprint(sprintId) ?: return
    if (today > LocalDate.parse(sprint.value("end"))) return
    val open = openIssues(sprintId)
    if (!pointsOnly) sprint.progressObject("history").put(today.toString(), open.size)
    val points = open.sumOf { storyPoints(it.opt(STORY_POINTS)) ?: 0 }
    if (points > 0 || sprint.has("pointHistory")) sprint.progressObject("pointHistory").put(today.toString(), points)
}

/**
 * Retains the remaining work before a reduction can overwrite the day's history.
 * @param sprintId Sprint losing unfinished work.
 * @param today Date of the change.
 * @param pointsOnly Whether the mutation only affects estimates.
 */
internal fun JSONObject.captureProgressBeforeReduction(sprintId: String, today: LocalDate, pointsOnly: Boolean = false) {
    val sprint = findSprint(sprintId) ?: return
    val start = LocalDate.parse(sprint.value("start"))
    if (today !in start..LocalDate.parse(sprint.value("end"))) return
    val day = today.toString()
    val open = openIssues(sprintId)
    if (!pointsOnly) sprint.capturePeak(day, today == start, open.size, "history", "dailyPeaks", "openingScope")
    val points = open.sumOf { storyPoints(it.opt(STORY_POINTS)) ?: 0 }
    if (points > 0) sprint.capturePeak(day, today == start, points, "pointHistory", "pointDailyPeaks", "pointOpeningScope")
}

/**
 * Stores the peak and first-day baseline for a sprint metric.
 * @param day ISO date of the observation.
 * @param firstDay Whether the observation is on the first sprint day.
 * @param remaining Work remaining before the change.
 * @param historyKey Field with previous daily snapshots.
 * @param peaksKey Field with peaks for each day.
 * @param openingKey Field with the first day's baseline.
 */
private fun JSONObject.capturePeak(
    day: String, firstDay: Boolean, remaining: Int, historyKey: String, peaksKey: String, openingKey: String,
) {
    val peaks = progressObject(peaksKey)
    if (remaining > peaks.optInt(day)) peaks.put(day, remaining)
    if (firstDay && !has(openingKey)) {
        val beforeStart = optJSONObject(historyKey)?.let { history ->
            history.keys().asSequence().filter { it < day }.maxOrNull()?.let(history::optInt)
        } ?: 0
        put(openingKey, maxOf(beforeStart, remaining))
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
 * Gets or initializes a sprint metric's daily records.
 * @param key History or peak field.
 * @return The nested JSON object.
 */
private fun JSONObject.progressObject(key: String): JSONObject = optJSONObject(key) ?: JSONObject().also { put(key, it) }

/**
 * Finds the unfinished issues that contribute to a sprint's metrics.
 * @param sprintId Sprint assignment to match.
 * @return The sprint's open issue records.
 */
private fun JSONObject.openIssues(sprintId: String): List<JSONObject> =
    items("tasks").objects().filter { it.value("sprint") == sprintId && it.readWorkStatus() != WorkStatus.Done }
