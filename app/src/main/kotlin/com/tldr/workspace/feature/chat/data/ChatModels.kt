package com.tldr.workspace.feature.chat.data

import com.google.firebase.firestore.DocumentSnapshot
import java.time.Instant

internal data class ChatIdentity(val uid: String, val name: String)
internal data class ChatLink(val id: String, val title: String, val owner: Boolean)
internal data class ChatMember(val uid: String, val name: String, val owner: Boolean)
internal data class DirectChat(val id: String, val peer: String)
internal data class ChatMessage(val id: String, val sender: String, val body: String, val time: Instant?, val pending: Boolean)
internal data class ChatPage(val messages: List<ChatMessage>, val oldest: DocumentSnapshot?, val hasMore: Boolean)

internal const val CHAT_BODY_LIMIT = 4_000

/**
 * Provides a stable, account-scoped space ID for a local project.
 * @param uid Workspace owner's Firebase ID.
 * @param projectId Stable private project ID.
 * @return ID of that project's shared chat.
 */
internal fun projectChatId(uid: String, projectId: String): String = "${uid}_$projectId"

/**
 * Produces the same conversation ID whichever participant opens the DM first.
 * @param first Firebase ID of one participant.
 * @param second Firebase ID of the other participant.
 * @return Ordered pair of participant IDs.
 */
internal fun directChatId(first: String, second: String): String = listOf(first, second).sorted().joinToString("~")
