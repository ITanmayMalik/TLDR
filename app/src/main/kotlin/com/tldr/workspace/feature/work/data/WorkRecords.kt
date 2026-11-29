package com.tldr.workspace.feature.work.data

import com.tldr.workspace.core.workspace.items
import com.tldr.workspace.core.workspace.objects
import com.tldr.workspace.core.workspace.value
import com.tldr.workspace.data.WorkStatus
import java.time.LocalDate
import org.json.JSONObject

/**
 * Restores saved issues, activity fields, and attachment metadata.
 * @return Work records in their saved order.
 */
internal fun JSONObject.readTasks(): List<WorkItem> = items("tasks").objects().mapIndexed { index, record ->
    WorkItem(record.value("id"), record.value("name"), record.value("description"),
        if (record.value("type") == "Bug") WorkType.Bug else WorkType.Task,
        record.readWorkStatus(),
        record.value("sprint").ifEmpty { null },
        record.optJSONObject("attachment")?.let { file -> BugAttachment(file.value("id"), file.value("name"), file.value("mime")) },
        record.optInt("issueNumber", index + 1), record.readIssueDetails(), record.readIssueComments())
}

/**
 * Restores sprint reports with their current open issue totals.
 * @param tasks Work records in this project.
 * @return Sprint records in their saved order.
 */
internal fun JSONObject.readSprints(tasks: List<WorkItem>): List<Sprint> {
    val assigned = tasks.groupBy(WorkItem::sprintId)
    val today = LocalDate.now()
    return items("sprints").objects().map { record ->
        val id = record.value("id")
        val open = assigned[id]?.count { it.status != WorkStatus.Done }
        Sprint(id, record.value("name"), record.burndown(today, liveRemaining = open))
    }
}
