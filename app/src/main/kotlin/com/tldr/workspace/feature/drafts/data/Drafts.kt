package com.tldr.workspace.feature.drafts.data

import com.tldr.workspace.core.workspace.item
import com.tldr.workspace.core.workspace.items
import com.tldr.workspace.feature.projects.data.Project
import org.json.JSONObject

/**
 * Gets or initializes the project group conversation.
 *
 * @return The local group conversation record.
 */
internal fun JSONObject.groupDrafts(): JSONObject =
    optJSONObject("group") ?: item("Project group").also { put("group", it) }

/**
 * Creates a local direct conversation for a named recipient.
 *
 * @param recipient Display name of the intended recipient.
 * @return The new local conversation.
 */
internal fun JSONObject.addDirectDraft(recipient: String): JSONObject =
    item(recipient.trim()).also { items("direct").put(it) }

/**
 * Adds a local message draft to a conversation.
 *
 * @param message Text of the message draft.
 */
internal fun JSONObject.addMessageDraft(message: String) {
    items("messages").put(item(message.trim()))
}
