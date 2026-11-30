package com.tldr.workspace.feature.work.data

import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.Transaction
import com.tldr.workspace.core.sync.ContextFirestore
import com.tldr.workspace.data.WorkStatus
import com.tldr.workspace.feature.chat.data.observe
import java.time.Instant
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
                    details = IssueDetails(
                        assigneeUid = item.getString("assigneeUid").orEmpty(),
                        completedOn = item.getLong("completedOn")?.let(LocalDate::ofEpochDay),
                    ),
                    storyPoints = storyPoints(item.get(STORY_POINTS)),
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
     * Observes committed point changes for the sprint currently being viewed.
     * @param spaceId Shared project ID.
     * @param sprintId Selected sprint ID.
     * @return Point contributions before and after each change.
     */
    fun pointHistory(spaceId: String, sprintId: String): Flow<Result<List<SharedPointEvent>>> =
        observePages(null) { cursor ->
            val query = collection(spaceId, POINT_EVENTS).whereArrayContains("sprints", sprintId).limit(PAGE_SIZE)
            (if (cursor == null) query else query.startAfter(cursor)).observe { documents ->
                SharedPage(documents.mapNotNull { record ->
                    val at = record.getTimestamp("at") ?: return@mapNotNull null
                    val sprints = record.get("sprints") as? List<*> ?: return@mapNotNull null
                    SharedPointEvent(Instant.ofEpochSecond(at.seconds, at.nanoseconds.toLong()),
                        PointScope(sprints[0] as String, checkNotNull(record.getLong("before")).toInt()),
                        PointScope(sprints[1] as String, checkNotNull(record.getLong("after")).toInt()))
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
     * @param points Optional story point estimate.
     */
    suspend fun addIssue(spaceId: String, uid: String, title: String, body: String, type: WorkType, sprintId: String?, points: Int? = null) {
        require(title.trim().length in 1..160 && body.length <= 8000)
        require(points == null || points in 1..MAX_STORY_POINTS)
        val issue = collection(spaceId, "workIssues").document(UUID.randomUUID().toString())
        val fields = mutableMapOf<String, Any?>(
            "title" to title.trim(), "body" to body, "type" to type.name, "status" to WorkStatus.NotStarted.storedValue,
            "sprintId" to sprintId.orEmpty(), "authorUid" to uid, "createdAt" to FieldValue.serverTimestamp(), "deleted" to false,
        )
        if (points != null) fields[STORY_POINTS] = points
        val scope = fields.pointScope()
        if (scope.points == 0) issue.set(fields).await()
        else {
            val event = collection(spaceId, POINT_EVENTS).document(UUID.randomUUID().toString())
            fields[POINT_EVENT_ID] = event.id
            database.runBatch { batch ->
                batch.set(issue, fields)
                batch.set(event, pointEventFields(issue.id, PointScope(), scope))
            }.await()
        }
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
        updatePointScope(spaceId, id, "status", status.storedValue) { current ->
            when {
                status == WorkStatus.Done && current["completedOn"] == null ->
                    mapOf("completedOn" to LocalDate.now().toEpochDay())
                current["status"] == WorkStatus.Done.storedValue && status != WorkStatus.Done && current["completedOn"] != null ->
                    mapOf("completedOn" to null)
                else -> emptyMap()
            }
        }
    }

    /**
     * Changes the sprint assignment of an issue.
     * @param spaceId Shared project ID.
     * @param id Issue ID.
     * @param sprintId Destination sprint, or null for backlog.
     */
    suspend fun assign(spaceId: String, id: String, sprintId: String?) {
        updatePointScope(spaceId, id, "sprintId", sprintId.orEmpty())
    }

    /**
     * Sets or clears an issue's estimate and records the effect on remaining sprint work.
     * @param spaceId Shared project ID.
     * @param id Issue ID.
     * @param points Estimate, or null to clear.
     */
    suspend fun estimate(spaceId: String, id: String, points: Int?) {
        require(points == null || points in 1..MAX_STORY_POINTS)
        updatePointScope(spaceId, id, STORY_POINTS, points?.toLong())
    }

    /**
     * Updates or clears the completion date of a shared issue.
     * @param spaceId Shared project ID.
     * @param id Issue ID.
     * @param date Completion calendar date, or null to clear.
     */
    suspend fun setCompletedOn(spaceId: String, id: String, date: LocalDate?) {
        collection(spaceId, "workIssues").document(id).update("completedOn", date?.toEpochDay()).await()
    }

    /**
     * Applies a change against the current issue and appends any required event in the same transaction.
     * @param spaceId Shared project ID.
     * @param id Issue ID.
     * @param field Status, sprint assignment, or estimate field.
     * @param value New stored value.
     * @param extraChanges Additional fields derived from the prior issue snapshot.
     */
    private suspend fun updatePointScope(
        spaceId: String,
        id: String,
        field: String,
        value: Any?,
        extraChanges: (Map<String, Any?>) -> Map<String, Any?> = { emptyMap() },
    ) {
        val reference = collection(spaceId, "workIssues").document(id)
        val eventId = UUID.randomUUID().toString()
        database.runTransaction { transaction ->
            val current = checkNotNull(transaction.get(reference).data)
            check(current["deleted"] == false)
            if (current[field] != value) {
                val changes = mapOf(field to value) + extraChanges(current)
                val event = recordPointEvent(transaction, spaceId, eventId, id, current.pointScope(), (current + changes).pointScope())
                transaction.update(reference, changes + event)
            }
        }.await()
    }

    /**
     * Assigns an issue to a current project member or clears its assignment.
     * @param spaceId Shared project ID.
     * @param id Issue ID.
     * @param uid Selected member's account ID, or null to unassign.
     */
    suspend fun assignMember(spaceId: String, id: String, uid: String?) {
        collection(spaceId, "workIssues").document(id).update("assigneeUid", uid.orEmpty()).await()
    }

    /**
     * Replaces an issue or sprint with an owner-only marker, preventing reuse of its ID.
     * @param spaceId Shared project ID.
     * @param id Record ID.
     * @param sprint Whether the record is a sprint.
     */
    suspend fun erase(spaceId: String, id: String, sprint: Boolean) {
        val reference = collection(spaceId, if (sprint) "workSprints" else "workIssues").document(id)
        val eventId = UUID.randomUUID().toString()
        database.runTransaction { transaction ->
            val current = transaction.get(reference)
            if (current.exists() && current.getBoolean("deleted") == false) {
                val event = if (sprint) emptyMap() else recordPointEvent(
                    transaction, spaceId, eventId, id, current.data.orEmpty().pointScope(), PointScope(),
                )
                transaction.set(reference, mapOf("deleted" to true) + event)
            }
            Unit
        }.await()
    }

    /**
     * Adds a scope change to an existing issue transaction when the totals change.
     * @param transaction Atomic issue write.
     * @param spaceId Shared project ID.
     * @param eventId Stable ID across Firestore transaction attempts.
     * @param id Issue ID.
     * @param before Previous contribution.
     * @param after Updated contribution.
     * @return Issue fields linking the write to its event.
     */
    private fun recordPointEvent(
        transaction: Transaction, spaceId: String, eventId: String, id: String, before: PointScope, after: PointScope,
    ): Map<String, String> {
        if (before == after) return emptyMap()
        transaction.set(collection(spaceId, POINT_EVENTS).document(eventId), pointEventFields(id, before, after))
        return mapOf(POINT_EVENT_ID to eventId)
    }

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

/**
 * Reads the sprint contribution from shared issue fields.
 * @return The unfinished estimate assigned to a sprint, if any.
 */
private fun Map<String, Any?>.pointScope(): PointScope =
    pointScope(this["sprintId"] as? String ?: "", this["status"] as? String ?: "Done", storyPoints(this[STORY_POINTS]))

/**
 * Creates the payload Firestore validates against the actual issue transition.
 * @param id Changed issue ID.
 * @param before Previous contribution.
 * @param after Updated contribution.
 * @return Event fields with a server timestamp.
 */
private fun pointEventFields(id: String, before: PointScope, after: PointScope): Map<String, Any> =
    mapOf("issueId" to id, "sprints" to listOf(before.sprint, after.sprint), "before" to before.points,
        "after" to after.points, "at" to FieldValue.serverTimestamp())
