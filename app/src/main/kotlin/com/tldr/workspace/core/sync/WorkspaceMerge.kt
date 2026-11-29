package com.tldr.workspace.core.sync

import com.tldr.workspace.core.workspace.objects
import org.json.JSONArray
import org.json.JSONObject

internal class WorkspaceDocument(val projects: String, val displayName: String) {
    /**
     * Encodes only application data intended for the signed-in account.
     * @return JSON containing saved projects and the attribution preference.
     */
    fun json(): JSONObject = JSONObject().put("projects", JSONArray(projects)).put("displayName", displayName)

    companion object {
        /**
         * Reads a document and validates the project array and attribution value.
         * @param json Encoded account workspace.
         * @return Account document with the complete project snapshot.
         */
        fun decode(json: String): WorkspaceDocument {
            val document = JSONObject(json)
            return WorkspaceDocument(document.getJSONArray("projects").toString(), document.getString("displayName"))
        }
    }
}

internal data class WorkspaceMerge(val document: WorkspaceDocument, val conflicts: Int)

/**
 * Rebases saved local edits over the latest account copy, independently merging records and object fields.
 * @param base Last server version observed by this device.
 * @param local Current data on this device.
 * @param remote Current data on the server.
 * @return Merged data and the number of competing fields that require preserving a backup.
 */
internal fun mergeWorkspace(base: WorkspaceDocument?, local: WorkspaceDocument, remote: WorkspaceDocument): WorkspaceMerge {
    var conflicts = 0
    val ancestor = base ?: WorkspaceDocument("[]", "")
    val merged = mergeValue(ancestor.json(), local.json(), remote.json()) { conflicts++ } as JSONObject
    merged.getJSONArray("projects").objects().forEach { project ->
        project.repairIssueNumbers()
        project.repairCommentAnchors()
        project.repairSprintAssignments()
    }
    return WorkspaceMerge(WorkspaceDocument.decode(merged.toString()), conflicts)
}

/** Returns tasks to the backlog when another device removed their sprint. */
private fun JSONObject.repairSprintAssignments() {
    val sprintIds = optJSONArray("sprints")?.objects().orEmpty().map { it.optString("id") }.toSet()
    optJSONArray("tasks")?.objects().orEmpty().forEach { task ->
        val sprint = task.optString("sprint")
        if (sprint.isNotEmpty() && sprint !in sprintIds) task.put("sprint", "")
    }
}

/** Allocates unique issue keys for work items created independently on two devices. */
private fun JSONObject.repairIssueNumbers() {
    val issues = optJSONArray("tasks")?.objects().orEmpty()
    val numbers = issues.mapIndexed { index, issue -> issue.optInt("issueNumber", index + 1) }
    var next = numbers.maxOrNull() ?: return
    val used = mutableSetOf<Int>()
    issues.forEachIndexed { index, issue ->
        if (!used.add(numbers[index])) issue.put("issueNumber", ++next)
    }
}

/** Preserves a selected passage when text and its anchored comment arrived from different devices. */
private fun JSONObject.repairCommentAnchors() {
    for (note in optJSONArray("notes")?.objects().orEmpty()) {
        val body = note.optString("body")
        for (comment in note.optJSONArray("comments")?.objects().orEmpty()) {
            val quote = comment.optString("quote")
            val start = comment.optInt("start", -1)
            if (quote.isEmpty() || start < 0 || body.startsWith(quote, start)) continue
            val match = body.indexOf(quote)
            comment.put("start", if (match >= 0 && body.indexOf(quote, match + 1) < 0) match else -1)
        }
    }
}

/**
 * Compares a document's contents independently of JSON object property order.
 * @param other Document to compare.
 * @return Whether both documents carry the same saved data.
 */
internal fun WorkspaceDocument.sameData(other: WorkspaceDocument): Boolean = sameValue(json(), other.json())

/**
 * Applies a three-way merge to JSON while treating opaque values such as vault ciphertext as indivisible.
 * @param base Common ancestor or null when the value did not exist.
 * @param local Locally committed value.
 * @param remote Remotely committed value.
 * @param conflict Records a conflicting edit before the local value is chosen.
 * @param keepDeletion Whether a deleted project, note, task, or sprint may override a competing update.
 * @return Merged value or null for a removed field.
 */
private fun mergeValue(base: Any?, local: Any?, remote: Any?, keepDeletion: Boolean = false, conflict: () -> Unit): Any? {
    if (sameValue(local, remote) || sameValue(base, remote)) return local
    if (sameValue(base, local)) return remote
    if (keepDeletion && base != null && (local == null || remote == null)) {
        conflict()
        return null
    }
    if (local is JSONObject && remote is JSONObject && (base == null || base is JSONObject)) {
        return JSONObject().apply {
            (remote.keys().asSequence().toSet() + local.keys().asSequence()).forEach { key ->
                val protectRemoval = key in setOf("projects", "notes", "tasks", "sprints")
                mergeValue(base?.opt(key), local.opt(key), remote.opt(key), protectRemoval, conflict)?.let { put(key, it) }
            }
        }
    }
    if (local is JSONArray && remote is JSONArray && (base == null || base is JSONArray)) {
        val oldItems = base?.identifiedItems() ?: if (base == null) emptyMap() else null
        val localItems = local.identifiedItems()
        val remoteItems = remote.identifiedItems()
        if (oldItems != null && localItems != null && remoteItems != null) {
            return JSONArray().apply {
                (remoteItems.keys + localItems.keys).forEach { id ->
                    mergeValue(oldItems[id], localItems[id], remoteItems[id], keepDeletion, conflict)?.let { put(it) }
                }
            }
        }
    }
    conflict()
    return local
}

/**
 * Indexes stable-ID arrays so additions and edits to distinct records can be combined.
 * @return The indexed records, or null for an array that must be treated as a single value.
 */
private fun JSONArray.identifiedItems(): Map<String, JSONObject>? {
    val items = linkedMapOf<String, JSONObject>()
    for (index in 0 until length()) {
        val record = optJSONObject(index) ?: return null
        val id = record.optString("id").takeIf(String::isNotBlank) ?: return null
        if (items.put(id, record) != null) return null
    }
    return items
}

/**
 * Compares raw JSON values without relying on reference or object property order.
 * @param left First JSON value.
 * @param right Second JSON value.
 * @return Whether both values represent identical data.
 */
private fun sameValue(left: Any?, right: Any?): Boolean = when {
    left is JSONObject && right is JSONObject ->
        left.length() == right.length() && left.keys().asSequence().all { right.has(it) && sameValue(left.opt(it), right.opt(it)) }
    left is JSONArray && right is JSONArray ->
        left.length() == right.length() && (0 until left.length()).all { sameValue(left.opt(it), right.opt(it)) }
    left == null || right == null -> left === right
    else -> left == right
}
