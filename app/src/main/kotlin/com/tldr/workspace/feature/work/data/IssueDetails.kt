package com.tldr.workspace.feature.work.data

import com.tldr.workspace.core.workspace.item
import com.tldr.workspace.core.workspace.items
import com.tldr.workspace.core.workspace.objects
import com.tldr.workspace.core.workspace.value
import com.tldr.workspace.data.IssuePriority
import com.tldr.workspace.data.WorkStatus
import com.tldr.workspace.feature.projects.data.Project
import java.time.Instant
import java.time.LocalDate
import java.util.Locale
import org.json.JSONObject

internal data class IssueDetails(
    val assignee: String = "",
    val priority: IssuePriority = IssuePriority.Normal,
    val due: LocalDate? = null,
    val labels: List<String> = emptyList(),
    val assigneeUid: String = "",
    val completedOn: LocalDate? = null,
)

internal data class IssueComment(val id: String, val author: String, val body: String, val at: Instant)
internal data class WorkActivity(
    val id: String, val issueId: String, val actor: String, val action: String, val at: Instant, val status: WorkStatus?,
)

private val issueWords = Regex("[A-Za-z0-9]+")

/**
 * Derives a compact issue-key prefix from the project title.
 * @return The project's uppercase issue prefix.
 */
internal fun Project.issuePrefix(): String {
    val words = issueWords.findAll(title).map { it.value }.take(4).toList()
    return (if (words.size == 1) words.single().take(4) else words.joinToString("") { it.take(1) })
        .uppercase(Locale.ROOT).ifBlank { "CTX" }
}

/**
 * Formats a stable work number with the project's issue prefix.
 * @param prefix The project prefix.
 * @return The displayed issue key.
 */
internal fun WorkItem.issueKey(prefix: String): String = "$prefix-$issueNumber"

/**
 * Matches work by key, title, description, labels, or assignee.
 * @param query Search text, blank to include every issue.
 * @param prefix Issue-key prefix of the owning project.
 * @return Whether this issue matches the search.
 */
internal fun WorkItem.matchesIssueQuery(query: String, prefix: String): Boolean =
    query.isBlank() || title.contains(query, ignoreCase = true) || issueKey(prefix).contains(query, ignoreCase = true) ||
        description.contains(query, ignoreCase = true) || details.assignee.contains(query, ignoreCase = true) ||
        details.labels.any { it.contains(query, ignoreCase = true) }

/**
 * Reads optional issue fields, including records saved before those fields were introduced.
 * @return Details with defaults for missing or unknown values.
 */
internal fun JSONObject.readIssueDetails(): IssueDetails = IssueDetails(
    assignee = value("assignee"),
    priority = IssuePriority.entries.firstOrNull { it.name == value("priority") } ?: IssuePriority.Normal,
    due = runCatching { LocalDate.parse(value("due")) }.getOrNull(),
    labels = value("labels").split(',').map(String::trim).filter(String::isNotEmpty),
    assigneeUid = value("assigneeUid"),
    completedOn = runCatching { LocalDate.parse(value("completedOn")) }.getOrNull(),
)

/**
 * Stores normalized issue fields when they change.
 * @param details The fields supplied by the editor.
 * @return Whether any fields changed.
 */
internal fun JSONObject.writeIssueDetails(details: IssueDetails): Boolean {
    val normalized = details.copy(
        assignee = details.assignee.trim().take(120),
        labels = details.labels.map { it.trim().replace(",", "").take(40) }
            .filter(String::isNotEmpty).distinctBy { it.lowercase() }.take(12),
    )
    if (normalized == readIssueDetails()) return false
    put("assignee", normalized.assignee)
    if (normalized.assigneeUid.isBlank()) remove("assigneeUid") else put("assigneeUid", normalized.assigneeUid)
    put("priority", normalized.priority.name)
    put("due", normalized.due?.toString().orEmpty())
    if (normalized.completedOn == null) remove("completedOn") else put("completedOn", normalized.completedOn.toString())
    put("labels", normalized.labels.joinToString(","))
    return true
}

/**
 * Checks account ownership of an assignment, including assignments saved by older app versions.
 * @param uid Signed-in account ID.
 * @param legacyName Display name used before assignments stored account IDs.
 * @return Whether the task is assigned to this account.
 */
internal fun IssueDetails.isAssignedTo(uid: String, legacyName: String): Boolean =
    if (assigneeUid.isNotBlank()) assigneeUid == uid else legacyName.isNotBlank() && assignee.equals(legacyName, ignoreCase = true)

/**
 * Appends a local issue comment.
 * @param author Local display name.
 * @param message Comment body.
 * @param now Posting time.
 */
internal fun JSONObject.writeIssueComment(author: String, message: String, now: Instant = Instant.now()) {
    val content = message.trim()
    require(content.isNotEmpty() && content.length <= 4_000)
    items("issueComments").put(item(content).put("author", localActor(author)).put("at", now.toEpochMilli()))
}

/**
 * Reads issue comments in chronological storage order.
 * @return Comments on this issue.
 */
internal fun JSONObject.readIssueComments(): List<IssueComment> = optJSONArray("issueComments")?.objects().orEmpty().map {
    IssueComment(it.value("id"), it.value("author"), it.value("name"), Instant.ofEpochMilli(it.optLong("at")))
}

/**
 * Appends a timestamped change to the project's recent work feed.
 * @param task Changed issue.
 * @param actor Local display name.
 * @param action Past-tense description of the change.
 * @param now Time of the change.
 */
internal fun JSONObject.recordWorkActivity(task: JSONObject, actor: String, action: String, now: Instant = Instant.now()) {
    val activity = items("workActivity")
    activity.put(item(action).put("issue", task.value("id")).put("actor", localActor(actor))
        .put("at", now.toEpochMilli()).put("status", task.readWorkStatus().storedValue))
    if (activity.length() > 100) activity.remove(0)
}

/**
 * Reads the project's recent work feed.
 * @return Events attached to this project.
 */
internal fun JSONObject.readWorkActivity(): List<WorkActivity> = optJSONArray("workActivity")?.objects().orEmpty().map {
    val action = it.value("name")
    val status = WorkStatus.entries.firstOrNull { status -> status.storedValue == it.value("status") }
        ?: legacyActivityStatus(action)
    WorkActivity(it.value("id"), it.value("issue"), it.value("actor"), action, Instant.ofEpochMilli(it.optLong("at")), status)
}

/**
 * Recovers an event's destination status from the original activity format when available.
 * @param action Saved activity description.
 * @return The status established by the event, or null when the description does not identify one.
 */
private fun legacyActivityStatus(action: String): WorkStatus? = when {
    action == "created this issue" -> WorkStatus.NotStarted
    action.startsWith("moved this issue from ") -> {
        val destination = action.substringAfterLast(" to ", "")
        WorkStatus.entries.firstOrNull { it.storedValue == destination }
    }
    else -> null
}

/**
 * Normalizes local attribution for issue updates and comments.
 * @param name Saved local display name.
 * @return A readable local actor label.
 */
private fun localActor(name: String): String = name.trim().take(120).ifBlank { "This device" }
