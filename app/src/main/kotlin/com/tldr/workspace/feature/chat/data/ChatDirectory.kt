package com.tldr.workspace.feature.chat.data

import com.google.firebase.firestore.FirebaseFirestoreException
import java.time.Instant
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf

internal data class ChatContact(
    val space: String, val project: String, val uid: String, val name: String, val direct: String?,
    val lastMessageAt: Instant? = null, val lastSender: String? = null,
)
internal data class ChatDirectory(val contacts: List<ChatContact>, val failedProjects: List<String> = emptyList())

/**
 * Builds the DM directory without subscribing to every conversation's messages.
 * @param uid Signed-in participant.
 * @param links Accessible project chats.
 * @return Live contacts, existing DM IDs, and projects whose roster could not load.
 */
internal fun ChatRepository.directDirectory(uid: String, links: List<ChatLink>): Flow<ChatDirectory> {
    if (links.isEmpty()) return flowOf(ChatDirectory(emptyList()))
    return combine(links.map { link ->
        combine(members(link.id), directs(link.id, uid)) { roster, threads ->
            val rosterError = roster.exceptionOrNull()
            val threadsError = threads.exceptionOrNull()
            when {
                rosterError == null && threadsError == null ->
                    ChatDirectory(chatContacts(uid, link, roster.getOrThrow(), threads.getOrThrow()))
                (rosterError == null || rosterError.isPermissionDenied()) &&
                    (threadsError == null || threadsError.isPermissionDenied()) ->
                    ChatDirectory(emptyList())
                else -> ChatDirectory(emptyList(), listOf(link.title))
            }
        }
    }) { projects -> ChatDirectory(projects.flatMap { it.contacts }, projects.flatMap { it.failedProjects }) }
}

internal fun Throwable?.isPermissionDenied(): Boolean =
    (this as? FirebaseFirestoreException)?.code == FirebaseFirestoreException.Code.PERMISSION_DENIED

/**
 * Resolves private threads against current membership while keeping project boundaries intact.
 * @param uid Signed-in participant, excluded from the contact list.
 * @param link Project membership containing the conversations.
 * @param members Current authorized roster.
 * @param directs Existing private threads visible to this participant.
 * @return Alphabetical contacts with their existing thread, if any.
 */
internal fun chatContacts(uid: String, link: ChatLink, members: List<ChatMember>, directs: List<DirectChat>): List<ChatContact> {
    val byPeer = directs.associateBy { it.peer }
    return members.filter { it.uid != uid }.map { member ->
        val thread = byPeer[member.uid]
        ChatContact(link.id, link.title, member.uid, member.name, thread?.id, thread?.lastMessageAt, thread?.lastSender)
    }.sortedBy { it.name.lowercase() }
}
