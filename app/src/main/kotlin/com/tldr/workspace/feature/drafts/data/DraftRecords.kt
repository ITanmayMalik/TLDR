package com.tldr.workspace.feature.drafts.data

import com.tldr.workspace.core.workspace.items
import com.tldr.workspace.core.workspace.objects
import com.tldr.workspace.core.workspace.value
import com.tldr.workspace.feature.projects.data.Project
import org.json.JSONObject

/**
 * Restores the group and direct conversations along with their saved message drafts.
 * @return Group conversation followed by the direct conversations.
 */
internal fun JSONObject.readConversations(): List<Conversation> =
    listOf(Conversation(GROUP_ID, "Project group", optJSONObject("group")?.items("messages")?.objects()
        .orEmpty().map { it.value("name") })) + items("direct").objects().map {
        Conversation(it.value("id"), it.value("name"), it.items("messages").objects().map { message -> message.value("name") })
    }
