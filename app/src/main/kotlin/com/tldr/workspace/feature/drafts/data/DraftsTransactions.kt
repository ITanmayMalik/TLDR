package com.tldr.workspace.feature.drafts.data

import com.tldr.workspace.core.workspace.Transaction
import com.tldr.workspace.core.workspace.items
import com.tldr.workspace.core.workspace.requireItem
import com.tldr.workspace.core.workspace.value

/**
 * Creates a local direct conversation.
 * @param projectId Owning project ID.
 * @param recipient Recipient display name.
 * @return Stable conversation ID.
 */
internal fun Transaction.createConversation(projectId: String, recipient: String): String =
    project(projectId).addDirectDraft(recipient).value("id")

/**
 * Saves a message draft locally.
 * @param projectId Owning project ID.
 * @param conversationId Group or direct conversation ID.
 * @param message Draft body.
 */
internal fun Transaction.saveDraft(projectId: String, conversationId: String, message: String) {
    val project = project(projectId)
    val channel = if (conversationId == GROUP_ID) project.groupDrafts() else project.items("direct").requireItem(conversationId)
    channel.addMessageDraft(message)
}
