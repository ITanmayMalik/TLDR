package com.tldr.workspace.feature.projects.data

import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.MetadataChanges
import com.tldr.workspace.core.sync.ContextFirestore
import com.tldr.workspace.feature.chat.data.projectChatId
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await

/** Publishes a permanent, owner-authorized project closure before removing the private copy. */
@Singleton
internal class ProjectAccessRepository @Inject constructor() {
    private val database get() = ContextFirestore.database

    /**
     * Revokes project access and prevents stale invites from recreating it.
     * @param uid Owner's authenticated Firebase ID.
     * @param projectId Owner's project ID.
     * @param confirmation Exact project name entered by the owner.
     */
    suspend fun closeProject(uid: String, projectId: String, confirmation: String) {
        require(confirmation.isNotBlank())
        val record = closure(projectChatId(uid, projectId))
        database.runTransaction { transaction ->
            if (!transaction.get(record).exists()) {
                transaction.set(record, mapOf("ownerUid" to uid, "confirmedTitle" to confirmation.take(120),
                    "deletedAt" to FieldValue.serverTimestamp()))
            }
            Unit
        }.await()
    }

    /**
     * Observes whether a project was closed, including access revocation while the screen is open.
     * @param spaceId Shared project ID.
     * @return Whether the project's authoritative deletion record exists.
     */
    fun closed(spaceId: String): Flow<Result<Boolean>> = callbackFlow {
        val listener = closure(spaceId).addSnapshotListener(MetadataChanges.INCLUDE) { value, error ->
            if (error != null) trySend(Result.failure(error))
            else if (value != null && (value.exists() || !value.metadata.isFromCache)) {
                trySend(Result.success(value.exists()))
            }
        }
        awaitClose { listener.remove() }
    }

    /**
     * Resolves the stable deletion record used by Firestore rules.
     * @param spaceId Shared project ID.
     * @return Document reference.
     */
    internal fun closure(spaceId: String) = database.collection("contextProjectClosures").document(spaceId)
}
