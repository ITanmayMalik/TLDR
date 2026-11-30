package com.tldr.workspace.feature.chat.data

import com.google.firebase.firestore.DocumentSnapshot
import java.security.MessageDigest
import java.time.Duration
import java.time.Instant
import kotlin.math.abs

internal data class ChatIdentity(val uid: String, val name: String)
internal data class ChatLink(
    val id: String, val title: String, val owner: Boolean,
    val lastMessageAt: Instant? = null, val lastSender: String? = null,
)
internal data class ChatMember(val uid: String, val name: String, val owner: Boolean)
internal data class DirectChat(
    val id: String, val peer: String,
    val lastMessageAt: Instant? = null, val lastSender: String? = null,
)
internal data class MessageReply(val messageId: String, val sender: String, val preview: String)
internal data class ChatMessage(
    val id: String, val sender: String, val body: String, val time: Instant?, val pending: Boolean,
    val unsent: Boolean = false, val replyTo: MessageReply? = null,
)
internal data class ChatPage(val messages: List<ChatMessage>, val oldest: DocumentSnapshot?, val hasMore: Boolean)
internal data class UserChatState(
    val spaceId: String, val directId: String?, val archivedAt: Instant?, val deletedAt: Instant?,
)
internal enum class ChatVisibility { Active, Archived, Deleted }
internal data class ThreadPresence(val uid: String, val typingAt: Instant?, val readAt: Instant?)
internal sealed interface MessageReceipt {
    data object Sending : MessageReceipt
    data object Sent : MessageReceipt
    data class ReadSome(val readerUids: List<String>) : MessageReceipt
    data class ReadAll(val readerUids: List<String>) : MessageReceipt
}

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

/**
 * Produces a stable 64-character hex document ID for per-user archive/delete state of a thread.
 * @param spaceId Project chat space ID.
 * @param directId Direct thread ID, or null for the project group chat.
 * @return Lowercase SHA-256 hex digest.
 */
internal fun chatStateId(spaceId: String, directId: String?): String =
    MessageDigest.getInstance("SHA-256")
        .digest("$spaceId\u0000${directId.orEmpty()}".toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it.toInt() and 0xff) }

/**
 * Determines whether a conversation is active, archived, or deleted for the signed-in user.
 * A conversation deleted on the user's side stays hidden until a newer message arrives;
 * an archived conversation reopens automatically when another participant sends a newer message.
 * @param state User's per-thread archive/delete timestamps.
 * @param lastMessageAt Timestamp of the latest message in the thread.
 * @param lastSender Sender UID of the latest message.
 * @param currentUid Signed-in user's UID.
 * @return Resolved visibility bucket for this account.
 */
internal fun resolveChatVisibility(
    state: UserChatState?,
    lastMessageAt: Instant?,
    lastSender: String?,
    currentUid: String,
): ChatVisibility {
    val deletedAt = state?.deletedAt
    if (deletedAt != null && (lastMessageAt == null || !lastMessageAt.isAfter(deletedAt))) {
        return ChatVisibility.Deleted
    }
    val archivedAt = state?.archivedAt
    if (archivedAt != null) {
        val reopenedByPeer = lastMessageAt != null && lastMessageAt.isAfter(archivedAt) && lastSender != currentUid
        if (!reopenedByPeer) return ChatVisibility.Archived
    }
    return ChatVisibility.Active
}

/**
 * Filters message history to items sent after this account's local clear timestamp.
 * Pending local writes are always preserved.
 * @param clearedBefore Account's delete-for-me timestamp, or null when history is intact.
 * @return Messages visible to this user.
 */
internal fun List<ChatMessage>.visibleAfter(clearedBefore: Instant?): List<ChatMessage> =
    if (clearedBefore == null) this
    else filter { it.pending || it.time == null || it.time.isAfter(clearedBefore) }

/**
 * Returns sorted peer UIDs currently typing within the freshness window.
 * @param presence Map of UID to thread presence.
 * @param currentUid Signed-in user UID (excluded).
 * @param now Reference timestamp.
 * @param staleSeconds Freshness window in seconds.
 * @return Sorted UIDs of active typers.
 */
internal fun activeTypers(
    presence: Map<String, ThreadPresence>,
    currentUid: String,
    now: Instant,
    staleSeconds: Long = 7L,
): List<String> =
    presence.values.filter { entry ->
        entry.uid != currentUid && entry.typingAt != null &&
            abs(Duration.between(entry.typingAt, now).seconds) <= staleSeconds
    }.map(ThreadPresence::uid).sorted()

/**
 * Computes delivery and read status for an outgoing message from peer presence timestamps.
 * @param message Outgoing message.
 * @param peerIds Other participant UIDs in the thread.
 * @param presence Latest presence map keyed by UID.
 * @return Resolved receipt state.
 */
internal fun resolveMessageReceipt(
    message: ChatMessage,
    peerIds: Set<String>,
    presence: Map<String, ThreadPresence>,
): MessageReceipt {
    val sentAt = message.time
    if (message.pending || sentAt == null) return MessageReceipt.Sending
    val readers = peerIds.filter { uid ->
        val readAt = presence[uid]?.readAt
        readAt != null && !readAt.isBefore(sentAt)
    }.sorted()
    if (readers.isEmpty()) return MessageReceipt.Sent
    return if (peerIds.isNotEmpty() && readers.size >= peerIds.size) MessageReceipt.ReadAll(readers)
    else MessageReceipt.ReadSome(readers)
}

/**
 * Formats a concise human-readable receipt string for an outgoing message.
 * @param receipt Resolved receipt state.
 * @param isGroup Whether the conversation is a group chat.
 * @param resolveName Resolves a participant UID to a display name.
 * @return Label such as "Sending…", "Sent", "Read", "Read by Alex", or "Read by all".
 */
internal fun formatReceiptLabel(
    receipt: MessageReceipt,
    isGroup: Boolean,
    resolveName: (String) -> String,
): String = when (receipt) {
    MessageReceipt.Sending -> "Sending…"
    MessageReceipt.Sent -> "Sent"
    is MessageReceipt.ReadAll -> if (isGroup) "Read by all" else "Read"
    is MessageReceipt.ReadSome -> when (receipt.readerUids.size) {
        1 -> "Read by ${resolveName(receipt.readerUids[0])}"
        2 -> "Read by ${resolveName(receipt.readerUids[0])}, ${resolveName(receipt.readerUids[1])}"
        else -> "Read by ${resolveName(receipt.readerUids[0])} and ${receipt.readerUids.size - 1} others"
    }
}

/**
 * Formats an animated typing indicator label for active peer typers.
 * @param typerUids Active peer UIDs currently typing.
 * @param isGroup Whether the conversation is a group chat.
 * @param resolveName Resolves a participant UID to a display name.
 * @return Label such as "Typing" or "Alex is typing".
 */
internal fun formatTypingLabel(
    typerUids: List<String>,
    isGroup: Boolean,
    resolveName: (String) -> String,
): String = when {
    typerUids.isEmpty() -> ""
    !isGroup -> "Typing"
    typerUids.size == 1 -> "${resolveName(typerUids[0])} is typing"
    typerUids.size == 2 -> "${resolveName(typerUids[0])} and ${resolveName(typerUids[1])} are typing"
    else -> "${resolveName(typerUids[0])} and ${typerUids.size - 1} others are typing"
}
