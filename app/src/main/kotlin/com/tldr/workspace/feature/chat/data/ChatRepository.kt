package com.tldr.workspace.feature.chat.data

import com.google.firebase.Timestamp
import com.google.firebase.firestore.CollectionReference
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.MetadataChanges
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.Source
import com.tldr.workspace.core.sync.ContextFirestore
import com.tldr.workspace.feature.projects.data.ProjectAccessRepository
import java.util.Date
import java.util.Locale
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

private const val PAGE_SIZE = 40

/** Drives project membership and real-time conversations through Firestore. */
@Singleton
internal class ChatRepository @Inject constructor(private val access: ProjectAccessRepository) {
    private val database get() = ContextFirestore.database

    /**
     * Observes the current account's joined chats.
     * @param uid Signed-in Firebase ID.
     * @return Project chat links and any subscription failure.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun links(uid: String): Flow<Result<List<ChatLink>>> = linksFor(uid).limit(100).observe { documents ->
        documents.mapNotNull(DocumentSnapshot::toLink).sortedBy { it.title.lowercase() }
    }.flatMapLatest { result ->
        val links = result.getOrElse { return@flatMapLatest flowOf(Result.failure(it)) }
        if (links.isEmpty()) flowOf(Result.success(emptyList()))
        else combine(links.map(::visibleLink)) { active ->
            active.firstOrNull { it.isFailure }?.exceptionOrNull()?.let { Result.failure(it) }
                ?: Result.success(active.mapNotNull { it.getOrNull() })
        }
    }

    /**
     * Observes access to one chat, including membership removal.
     * @param uid Signed-in Firebase ID.
     * @param spaceId Shared project chat ID.
     * @return The account's link, which is null before setup or after removal.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun link(uid: String, spaceId: String): Flow<Result<ChatLink?>> = rawLink(uid, spaceId).flatMapLatest { result ->
        val link = result.getOrElse { return@flatMapLatest flowOf(Result.failure(it)) }
        if (link == null) flowOf(Result.success(null)) else visibleLink(link)
    }

    /**
     * Observes a private membership index entry before project closure is applied.
     * @param uid Signed-in Firebase ID.
     * @param spaceId Shared chat ID.
     * @return The link, if one is stored.
     */
    private fun rawLink(uid: String, spaceId: String): Flow<Result<ChatLink?>> = callbackFlow {
        val registration = linksFor(uid).document(spaceId).addSnapshotListener(MetadataChanges.INCLUDE) { value, error ->
            if (error != null) trySend(Result.failure(error))
            else if (value != null && (value.exists() || !value.metadata.isFromCache || value.metadata.hasPendingWrites())) {
                trySend(runCatching { value.toLink() })
            }
        }
        awaitClose { registration.remove() }
    }

    /**
     * Excludes links to closed projects as soon as the closure is received.
     * @param link Existing member link.
     * @return Visible link or null after closure.
     */
    private fun visibleLink(link: ChatLink): Flow<Result<ChatLink?>> =
        access.closed(link.id).map { result -> result.map { closed -> link.takeUnless { closed } } }

    /**
     * Enables a project's shared chat once and seats its owner.
     * @param identity Account enabling chat.
     * @param projectId Local project this chat belongs to.
     * @param title Display title shared with members.
     * @return Shared chat ID.
     */
    suspend fun createSpace(identity: ChatIdentity, projectId: String, title: String): String {
        val id = projectChatId(identity.uid, projectId)
        val link = linksFor(identity.uid).document(id)
        val name = title.trim().take(120)
        require(name.isNotBlank())
        database.runTransaction { transaction ->
            require(!transaction.get(access.closure(id)).exists()) { "This project was deleted." }
            if (!transaction.get(link).exists()) {
                transaction.set(space(id), mapOf("title" to name, "ownerUid" to identity.uid, "createdAt" to FieldValue.serverTimestamp()))
                transaction.set(member(id, identity.uid), memberRecord(identity, true, null))
                transaction.set(link, linkRecord(name, true))
            }
            id
        }.await()
        return id
    }

    /**
     * Creates an expiring invitation restricted to one verified email address.
     * @param spaceId Chat the owner is inviting someone to.
     * @param email The account address the recipient signs in with.
     * @return Single-use invite code.
     */
    suspend fun createInvite(spaceId: String, email: String): String {
        val address = email.trim().lowercase(Locale.ROOT)
        require(address.length in 3..254 && address.contains('@')) { "Enter the teammate's sign-in email." }
        val title = requireNotNull(space(spaceId).get(Source.SERVER).await().getString("title"))
        val code = UUID.randomUUID().toString()
        val expiry = Timestamp(Date(System.currentTimeMillis() + 6L * 24L * 60L * 60L * 1000L))
        invite(code).set(
            mapOf("spaceId" to spaceId, "title" to title, "email" to address, "expiresAt" to expiry, "usedBy" to null)
        ).await()
        return code
    }

    /**
     * Redeems a target-bound code and creates membership and the account's chat link atomically.
     * @param identity The invitee's authenticated account.
     * @param code Invitation code received from the owner.
     * @return Joined chat ID.
     */
    suspend fun join(identity: ChatIdentity, code: String): String {
        val normalized = code.trim().lowercase(Locale.ROOT)
        require(runCatching { UUID.fromString(normalized).toString() }.getOrNull() == normalized) { "Enter a valid invite code." }
        val reference = invite(normalized)
        return database.runTransaction { transaction ->
            val current = transaction.get(reference)
            val id = requireNotNull(current.getString("spaceId")) { "That invitation is unavailable." }
            val link = linksFor(identity.uid).document(id)
            if (transaction.get(link).exists()) return@runTransaction id
            require(current.getString("usedBy") == null) { "That code has already been used." }
            require(current.getTimestamp("expiresAt")?.toDate()?.after(Date()) == true) { "That invitation expired." }
            val title = requireNotNull(current.getString("title"))
            transaction.update(reference, "usedBy", identity.uid)
            transaction.set(member(id, identity.uid), memberRecord(identity, false, normalized))
            transaction.set(link, linkRecord(title, false))
            id
        }.await()
    }

    /**
     * Observes the participant list for a project chat.
     * @param spaceId Shared chat ID.
     * @return Participants in display order.
     */
    fun members(spaceId: String): Flow<Result<List<ChatMember>>> =
        memberPages(spaceId).map { result -> result.map { members -> members.sortedBy { it.name.lowercase() } } }

    /**
     * Follows bounded pages of a project's roster and refreshes later pages after membership changes.
     * @param spaceId Shared chat ID.
     * @param after Last member on the previous page.
     * @return Members from this page onward.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    private fun memberPages(spaceId: String, after: DocumentSnapshot? = null): Flow<Result<List<ChatMember>>> =
        space(spaceId).collection("members").limit(100).let { query ->
            if (after == null) query else query.startAfter(after)
        }.observe { it }.flatMapLatest { result ->
            val documents = result.getOrElse { return@flatMapLatest flowOf(Result.failure(it)) }
            val members = documents.mapNotNull { member ->
                member.getString("name")?.let { ChatMember(member.id, it, member.getBoolean("owner") == true) }
            }
            if (documents.size < 100) flowOf(Result.success(members))
            else memberPages(spaceId, documents.last()).map { later -> later.map { members + it } }
        }

    /**
     * Removes a member's chat access and joined-chat entry together.
     * @param spaceId Shared chat being left or managed.
     * @param uid Member leaving or being removed by the owner.
     */
    suspend fun removeMember(spaceId: String, uid: String) {
        val membership = member(spaceId, uid)
        database.runTransaction { transaction ->
            if (transaction.get(membership).exists()) {
                transaction.delete(membership)
                transaction.delete(linksFor(uid).document(spaceId))
            }
            Unit
        }.await()
    }

    /**
     * Lists private conversations containing the active account.
     * @param spaceId Project the conversations belong to.
     * @param uid Signed-in Firebase ID.
     * @return Direct chats visible to this member.
     */
    fun directs(spaceId: String, uid: String): Flow<Result<List<DirectChat>>> =
        space(spaceId).collection("direct").whereArrayContains("participants", uid).limit(100).observe { documents ->
            documents.mapNotNull { document ->
                val other = (document.get("participants") as? List<*>)?.firstOrNull { it != uid } as? String
                other?.let { DirectChat(document.id, it) }
            }
        }

    /**
     * Opens or creates the unique DM between two project members.
     * @param spaceId Shared project chat ID.
     * @param uid Signed-in participant.
     * @param peer Intended recipient.
     * @return Private conversation ID.
     */
    suspend fun openDirect(spaceId: String, uid: String, peer: String): String {
        require(uid != peer)
        val id = directChatId(uid, peer)
        val reference = space(spaceId).collection("direct").document(id)
        return database.runTransaction { transaction ->
            if (!transaction.get(reference).exists()) {
                transaction.set(reference, mapOf("participants" to listOf(uid, peer).sorted(), "createdAt" to FieldValue.serverTimestamp()))
            }
            id
        }.await()
    }

    /**
     * Observes recent messages and the delivery state of local writes.
     * @param spaceId Shared project chat ID.
     * @param directId Private conversation ID, or null for the group.
     * @return Newest page of messages in reading order.
     */
    fun messages(spaceId: String, directId: String?): Flow<Result<ChatPage>> =
        thread(spaceId, directId).orderBy("sentAt", Query.Direction.DESCENDING).limit(PAGE_SIZE.toLong())
            .observe { it.toPage() }

    /**
     * Loads the previous page without maintaining a listener on old messages.
     * @param spaceId Shared project chat ID.
     * @param directId Private conversation ID, or null for the group.
     * @param before Cursor of the oldest displayed message.
     * @return The previous page of messages.
     */
    suspend fun older(spaceId: String, directId: String?, before: DocumentSnapshot): ChatPage =
        thread(spaceId, directId).orderBy("sentAt", Query.Direction.DESCENDING).startAfter(before)
            .limit(PAGE_SIZE.toLong()).get(Source.SERVER).await().documents.toPage()

    /**
     * Creates one text message using a unique write ID and a server-assigned time.
     * @param spaceId Shared project chat ID.
     * @param directId Private conversation ID, or null for the group.
     * @param uid Authenticated sender.
     * @param body Message to send.
     */
    suspend fun send(spaceId: String, directId: String?, uid: String, body: String) {
        val content = body.trim()
        require(content.isNotEmpty() && content.length <= CHAT_BODY_LIMIT)
        thread(spaceId, directId).document(UUID.randomUUID().toString()).set(
            mapOf("sender" to uid, "body" to content, "sentAt" to FieldValue.serverTimestamp())
        ).await()
    }

    /**
     * Delivers a member's request to the project's current owner in a private conversation.
     * @param spaceId Shared project ID.
     * @param uid Signed-in member.
     * @param body Message to deliver.
     */
    suspend fun sendToOwner(spaceId: String, uid: String, body: String) {
        val owner = checkNotNull(space(spaceId).get(Source.SERVER).await().getString("ownerUid"))
        val direct = openDirect(spaceId, uid, owner)
        send(spaceId, direct, uid, body)
    }

    /**
     * Resolves the metadata document for a shared chat.
     * @param id Shared chat ID.
     * @return Firestore document reference.
     */
    private fun space(id: String): DocumentReference = database.collection("contextChatSpaces").document(id)

    /**
     * Resolves the membership record that grants access.
     * @param id Shared chat ID.
     * @param uid Firebase account ID.
     * @return Membership document reference.
     */
    private fun member(id: String, uid: String): DocumentReference = space(id).collection("members").document(uid)

    /**
     * Resolves an account-private index of joined chats.
     * @param uid Firebase account ID.
     * @return Collection of that account's chat links.
     */
    private fun linksFor(uid: String): CollectionReference =
        database.collection("contextAccounts").document(uid).collection("chatLinks")

    /**
     * Resolves a single invitation by code.
     * @param code Opaque invitation code.
     * @return Invitation document reference.
     */
    private fun invite(code: String): DocumentReference = database.collection("contextChatInvites").document(code)

    /**
     * Resolves the message collection for a group or DM.
     * @param id Shared chat ID.
     * @param directId Private conversation ID, or null for the group.
     * @return The selected message collection.
     */
    private fun thread(id: String, directId: String?): CollectionReference =
        if (directId == null) space(id).collection("groupMessages")
        else space(id).collection("direct").document(directId).collection("directMessages")
}

/**
 * Subscribes to a bounded query and stops the listener with the collector.
 * @param decode Converts the received documents into feature records.
 * @return Lifecycle-friendly stream of snapshots and errors.
 */
internal fun <T> Query.observe(decode: (List<DocumentSnapshot>) -> T): Flow<Result<T>> = callbackFlow {
    val registration = addSnapshotListener(MetadataChanges.INCLUDE) { value, error ->
        if (error != null) trySend(Result.failure(error))
        else if (value != null) trySend(runCatching { decode(value.documents) })
    }
    awaitClose { registration.remove() }
}

/**
 * Builds the protected participant record for a new member.
 * @param identity Member's active account.
 * @param owner Whether the account is the project chat owner.
 * @param inviteCode Code used by an invited member.
 * @return Firestore membership fields.
 */
private fun memberRecord(identity: ChatIdentity, owner: Boolean, inviteCode: String?): Map<String, Any?> =
    mapOf("name" to identity.name.trim().take(120).ifBlank { "Bulletin user" }, "owner" to owner,
        "inviteCode" to inviteCode, "joinedAt" to FieldValue.serverTimestamp())

/**
 * Builds a private navigation entry for a joined chat.
 * @param title Display title of the chat.
 * @param owner Whether the member created the chat.
 * @return Firestore link fields.
 */
private fun linkRecord(title: String, owner: Boolean): Map<String, Any> =
    mapOf("title" to title, "owner" to owner, "joinedAt" to FieldValue.serverTimestamp())

/**
 * Reads a private link from its Firestore snapshot.
 * @return Chat link, or null when absent.
 */
private fun DocumentSnapshot.toLink(): ChatLink? =
    getString("title")?.let { ChatLink(id, it, getBoolean("owner") == true) }

/**
 * Converts documents fetched newest first into a chronological message page.
 * @return Messages and pagination cursor.
 */
private fun List<DocumentSnapshot>.toPage(): ChatPage {
    val messages = asReversed().mapNotNull { document ->
        val body = document.getString("body") ?: return@mapNotNull null
        val sender = document.getString("sender") ?: return@mapNotNull null
        val time = document.getTimestamp("sentAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)?.toDate()?.toInstant()
        ChatMessage(document.id, sender, body, time, document.metadata.hasPendingWrites())
    }
    val oldest = lastOrNull()?.takeUnless { it.metadata.hasPendingWrites() }
    return ChatPage(messages, oldest, size == PAGE_SIZE && oldest != null)
}
