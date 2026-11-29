package com.tldr.workspace.feature.work.data

import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.Source
import com.tldr.workspace.core.sync.ContextFirestore
import com.tldr.workspace.data.WorkStatus
import com.tldr.workspace.feature.chat.data.observe
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

internal data class SharedSprint(val id: String, val title: String, val start: LocalDate, val end: LocalDate)
internal data class SharedPage<T>(val records: List<T>, val last: DocumentSnapshot?)

/** Reads and writes the shared board without accessing any member’s private workspace. */
internal class SharedWorkRepository {
    private val database get() = ContextFirestore.database

    /**
     * Observes one page of active shared issues.
     * @param spaceId Shared project ID.
     * @param after Cursor for the previous page, or null for the first page.
     * @return Active issues and the next-page cursor.
     */
    fun issues(spaceId: String, after: DocumentSnapshot? = null): Flow<Result<SharedPage<WorkItem>>> =
        pageQuery(spaceId, "workIssues", after).observe { documents ->
            SharedPage(documents.map { item ->
                WorkItem(
                    item.id, item.getString("title").orEmpty(), item.getString("body").orEmpty(),
                    if (item.getString("type") == "Bug") WorkType.Bug else WorkType.Task,
                    WorkStatus.entries.firstOrNull { it.storedValue == item.getString("status") } ?: WorkStatus.NotStarted,
                    item.getString("sprintId")?.ifBlank { null },
                )
            }, documents.lastOrNull()?.takeIf { documents.size.toLong() == PAGE_SIZE })
        }

    /**
     * Reads the complete shared issue list via bounded subscriptions.
     * @param spaceId Shared project ID.
     * @return Shared issues across pages.
     */
    fun allIssues(spaceId: String): Flow<Result<List<WorkItem>>> =
        observePages(null) { cursor -> issues(spaceId, cursor) }

    /**
     * Returns all active shared sprints in bounded pages for assignment and backlog resolution.
     * @param spaceId Shared project ID.
     * @return Current sprint records and subsequent updates.
     */
    fun sprints(spaceId: String): Flow<Result<List<SharedSprint>>> =
        observePages(null) { cursor ->
            pageQuery(spaceId, "workSprints", cursor).observe { documents ->
                SharedPage(documents.map { item ->
                    SharedSprint(item.id, item.getString("title").orEmpty(), LocalDate.ofEpochDay(checkNotNull(item.getLong("start"))),
                        LocalDate.ofEpochDay(checkNotNull(item.getLong("end"))))
                }, documents.lastOrNull()?.takeIf { documents.size.toLong() == PAGE_SIZE })
            }
        }

    /**
     * Observes each bounded page in order, rebuilding subsequent cursors after changes.
     * @param after Last document on the previous page.
     * @param load Loads one page.
     * @return Active records from this page onward.
     */
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private fun <T> observePages(
        after: DocumentSnapshot?, load: (DocumentSnapshot?) -> Flow<Result<SharedPage<T>>>,
    ): Flow<Result<List<T>>> = load(after).flatMapLatest { result ->
            val page = result.getOrElse { return@flatMapLatest flowOf(Result.failure(it)) }
            val next = page.last ?: return@flatMapLatest flowOf(Result.success(page.records))
            observePages(next, load).map { rest -> rest.map { page.records + it } }
        }

    /**
     * Adds an issue using a fresh ID and the authenticated member’s identity.
     * @param spaceId Shared project ID.
     * @param uid Creator’s authenticated ID.
     * @param title Short issue title.
     * @param body Issue description.
     * @param type Task or bug.
     * @param sprintId Optional sprint assignment.
     */
    suspend fun addIssue(spaceId: String, uid: String, title: String, body: String, type: WorkType, sprintId: String?) {
        require(title.trim().length in 1..160 && body.length <= 8000)
        collection(spaceId, "workIssues").document(UUID.randomUUID().toString()).set(mapOf(
            "title" to title.trim(), "body" to body, "type" to type.name, "status" to WorkStatus.NotStarted.storedValue,
            "sprintId" to sprintId.orEmpty(), "authorUid" to uid, "createdAt" to FieldValue.serverTimestamp(), "deleted" to false,
        )).await()
    }

    /**
     * Adds a dated sprint to the shared board.
     * @param spaceId Shared project ID.
     * @param uid Creator’s authenticated ID.
     * @param title Sprint title.
     * @param start First calendar day.
     * @param end Last calendar day.
     */
    suspend fun addSprint(spaceId: String, uid: String, title: String, start: LocalDate, end: LocalDate) {
        require(title.trim().length in 1..160 && end > start && end <= start.plusDays(366))
        collection(spaceId, "workSprints").document(UUID.randomUUID().toString()).set(mapOf(
            "title" to title.trim(), "start" to start.toEpochDay(), "end" to end.toEpochDay(),
            "authorUid" to uid, "createdAt" to FieldValue.serverTimestamp(), "deleted" to false,
        )).await()
    }

    /**
     * Updates an issue’s workflow status.
     * @param spaceId Shared project ID.
     * @param id Issue ID.
     * @param status Destination status.
     */
    suspend fun status(spaceId: String, id: String, status: WorkStatus) {
        collection(spaceId, "workIssues").document(id).update("status", status.storedValue).await()
    }

    /**
     * Changes the sprint assignment of an issue.
     * @param spaceId Shared project ID.
     * @param id Issue ID.
     * @param sprintId Destination sprint, or null for backlog.
     */
    suspend fun assign(spaceId: String, id: String, sprintId: String?) {
        collection(spaceId, "workIssues").document(id).update("sprintId", sprintId.orEmpty()).await()
    }

    /**
     * Replaces an issue or sprint with an owner-only marker, preventing reuse of its ID.
     * @param spaceId Shared project ID.
     * @param id Record ID.
     * @param sprint Whether the record is a sprint.
     */
    suspend fun erase(spaceId: String, id: String, sprint: Boolean) {
        val reference = collection(spaceId, if (sprint) "workSprints" else "workIssues").document(id)
        database.runTransaction { transaction ->
            val current = transaction.get(reference)
            if (current.exists() && current.getBoolean("deleted") == false) {
                transaction.set(reference, mapOf("deleted" to true))
            }
            Unit
        }.await()
    }

    /**
     * Finds the authenticated owner for deletion requests.
     * @param spaceId Shared project ID.
     * @return Owner UID protected by the project's existing membership rules.
     */
    suspend fun ownerUid(spaceId: String): String = checkNotNull(
        database.collection("contextChatSpaces").document(spaceId).get(Source.SERVER).await().getString("ownerUid"),
    )

    /**
     * Creates a bounded query of active records.
     * @param spaceId Shared project ID.
     * @param name Work collection.
     * @param after Last document from the prior page.
     * @return A query within Firebase's allowed read limit.
     */
    private fun pageQuery(spaceId: String, name: String, after: DocumentSnapshot?) =
        collection(spaceId, name).whereEqualTo("deleted", false).limit(PAGE_SIZE)
            .let { query -> if (after == null) query else query.startAfter(after) }

    /**
     * Resolves a work collection within the protected project namespace.
     * @param spaceId Shared project ID.
     * @param name Work collection.
     * @return Firestore collection reference.
     */
    private fun collection(spaceId: String, name: String) =
        database.collection("contextChatSpaces").document(spaceId).collection(name)

    private companion object { const val PAGE_SIZE = 100L }
}
