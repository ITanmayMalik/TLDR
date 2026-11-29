package com.tldr.workspace.core.sync

import android.content.Context
import com.google.firebase.firestore.Blob
import com.google.firebase.firestore.CollectionReference
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.MetadataChanges
import com.google.firebase.firestore.Source
import com.tldr.workspace.core.workspace.WorkspaceOwner
import com.tldr.workspace.core.workspace.objects
import com.tldr.workspace.feature.work.data.bugAttachmentFile
import com.tldr.workspace.feature.work.data.move
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray

internal data class ServerWorkspace(
    val revision: String, val document: WorkspaceDocument, val conflicts: Int, val segmented: Boolean = false,
)

private const val CHUNK_BYTES = 512 * 1024
private const val MAX_WORKSPACE_BYTES = 128 * 1024 * 1024
private const val MAX_ATTACHMENT_BYTES = 15 * 1024 * 1024
private const val CHUNKS_PER_BATCH = 12

/** Exchanges account snapshots and immutable attachments through owner-scoped Firestore paths. */
@Singleton
internal class FirestoreWorkspaceSync @Inject constructor(@ApplicationContext private val context: Context) {
    private val database get() = ContextFirestore.database

    /**
     * Listens for published revisions and connectivity recovery without periodic database reads.
     * @param uid Active Firebase account ID.
     * @return Stream of server revision changes or reconnections.
     */
    fun revisions(uid: String): Flow<String> = callbackFlow {
        val registration = head(uid).addSnapshotListener(MetadataChanges.INCLUDE) { snapshot, error ->
            when {
                error != null -> close(error)
                snapshot != null && !snapshot.metadata.isFromCache && !snapshot.metadata.hasPendingWrites() ->
                    trySend(snapshot.getString("revision").orEmpty())
            }
        }
        awaitClose { registration.remove() }
    }

    /**
     * Loads the authoritative revision, downloading the payload only if it changed.
     * @param uid Active Firebase account ID.
     * @param known A previously acknowledged checkpoint, if available.
     * @return The current workspace, or null when this account has never uploaded data.
     */
    suspend fun read(uid: String, known: ServerWorkspace?): ServerWorkspace? {
        val snapshot = head(uid).get(Source.SERVER).await()
        if (!snapshot.exists()) return null
        val revision = validUuid(snapshot.getString("revision"))
        val inline = snapshot.getBlob("inline")
        if (known?.revision == revision) return known.copy(segmented = inline == null)
        val count = snapshot.getLong("conflicts")?.toInt() ?: 0
        val bytes = inline?.toBytes()
            ?: readBlob(blobs(uid).document("w-$revision"), MAX_WORKSPACE_BYTES)
        return ServerWorkspace(revision, decompressWorkspace(bytes), count, segmented = inline == null)
    }

    /**
     * Publishes a workspace only if no device has replaced the expected server revision.
     * @param uid Active Firebase account ID.
     * @param previous The expected server checkpoint, or null for the first write.
     * @param document Workspace to publish.
     * @param conflicts Count of competing fields found during this reconciliation.
     * @return New checkpoint, or null if another device committed first.
     */
    suspend fun publish(
        uid: String, previous: ServerWorkspace?, document: WorkspaceDocument, conflicts: Int,
    ): ServerWorkspace? {
        val revision = UUID.randomUUID().toString()
        val data = compressWorkspace(document)
        val reference = head(uid)
        val inline = data.size <= CHUNK_BYTES
        if (!inline) writeBlob(blobs(uid).document("w-$revision"), data)
        if (previous != null && conflicts > 0) {
            writeIfMissing(blobs(uid).document("c-${previous.revision}"), compressWorkspace(previous.document))
        }
        val total = (previous?.conflicts ?: 0).toLong().plus(conflicts).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        val accepted = database.runTransaction { transaction ->
            if (transaction.get(reference).getString("revision") != previous?.revision) false
            else {
                val fields = mutableMapOf<String, Any>("revision" to revision, "conflicts" to total)
                if (inline) fields["inline"] = Blob.fromBytes(data)
                transaction.set(reference, fields)
                true
            }
        }.await()
        if (accepted && previous?.segmented == true) retireWorkspaceBlob(uid, previous.revision)
        if (!accepted && !inline) retireWorkspaceBlob(uid, revision)
        return if (accepted) ServerWorkspace(revision, document, total, segmented = !inline) else null
    }

    /**
     * Ships newly referenced attachments before their metadata is published.
     * @param uid Active Firebase account ID.
     * @param owner Account that owns the local files.
     * @param local Workspace containing the attachment references.
     * @param known Attachments present in the last acknowledged or current server workspace.
     */
    suspend fun uploadNewAttachments(uid: String, owner: WorkspaceOwner, local: WorkspaceDocument, known: Set<String>) {
        for (id in local.attachmentIds() - known) {
            val source = bugAttachmentFile(context, id, owner)
            if (!source.isFile) throw IOException("A saved attachment is unavailable.")
            val target = blobs(uid).document("a-$id")
            if (!target.get(Source.SERVER).await().exists()) {
                require(source.length() in 1L..MAX_ATTACHMENT_BYTES.toLong())
                writeBlob(target, source.readBytes())
            }
        }
    }

    /**
     * Downloads missing images before making their workspace records available offline.
     * @param uid Active Firebase account ID.
     * @param owner Account that owns the local files.
     * @param document Server workspace with attachment references.
     */
    suspend fun restoreAttachments(uid: String, owner: WorkspaceOwner, document: WorkspaceDocument) {
        for (id in document.attachmentIds()) {
            val file = bugAttachmentFile(context, id, owner)
            if (file.isFile) continue
            val content = readBlob(blobs(uid).document("a-$id"), MAX_ATTACHMENT_BYTES)
            val folder = checkNotNull(file.parentFile)
            folder.mkdirs()
            val temporary = File.createTempFile("download-", ".tmp", folder)
            try {
                temporary.writeBytes(content)
                Files.move(temporary.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            } finally {
                temporary.delete()
            }
        }
    }

    /**
     * Resolves the single revision pointer visible to this account's devices.
     * @param uid Active Firebase account ID.
     * @return Reference to the account's workspace head.
     */
    private fun head(uid: String): DocumentReference = database.collection("contextAccounts")
        .document(uid).collection("workspace").document("current")

    /**
     * Resolves the account-private collection of portable binary data.
     * @param uid Active Firebase account ID.
     * @return Immutable blobs and their associated parts.
     */
    private fun blobs(uid: String): CollectionReference = database.collection("contextAccounts")
        .document(uid).collection("blobs")

    /**
     * Archives a competing remote revision only once.
     * @param reference Deterministic archive ID.
     * @param data Sealed workspace data to preserve.
     */
    private suspend fun writeIfMissing(reference: DocumentReference, data: ByteArray) {
        if (!reference.get(Source.SERVER).await().exists()) writeBlob(reference, data)
    }

    /**
     * Removes an unreferenced workspace revision to keep large snapshots from accumulating.
     * @param uid Account that owns the blob.
     * @param revision Superseded revision or failed staging attempt.
     */
    private suspend fun retireWorkspaceBlob(uid: String, revision: String) {
        withTimeoutOrNull(5_000L) {
            try {
                val reference = blobs(uid).document("w-$revision")
                val count = reference.get(Source.SERVER).await().getLong("parts")?.toInt() ?: return@withTimeoutOrNull
                for (start in 0 until count step CHUNKS_PER_BATCH) {
                    val batch = database.batch()
                    for (part in start until minOf(start + CHUNKS_PER_BATCH, count)) {
                        batch.delete(reference.collection("parts").document(part.toString()))
                    }
                    batch.commit().await()
                }
                reference.delete().await()
            } catch (error: Exception) {
                if (error is CancellationException) throw error
            }
        }
    }

    /**
     * Stages a blob as bounded Firestore documents before publishing its complete descriptor.
     * @param reference Blob descriptor path.
     * @param data Compressed workspace or attachment bytes.
     */
    private suspend fun writeBlob(reference: DocumentReference, data: ByteArray) {
        require(data.size in 1..MAX_WORKSPACE_BYTES)
        val parts = (data.size + CHUNK_BYTES - 1) / CHUNK_BYTES
        for (start in 0 until parts step CHUNKS_PER_BATCH) {
            val batch = database.batch()
            for (index in start until minOf(start + CHUNKS_PER_BATCH, parts)) {
                val offset = index * CHUNK_BYTES
                val part = data.copyOfRange(offset, minOf(offset + CHUNK_BYTES, data.size))
                batch.set(reference.collection("parts").document(index.toString()), mapOf("data" to Blob.fromBytes(part)))
            }
            batch.commit().await()
        }
        reference.set(mapOf("bytes" to data.size, "parts" to parts)).await()
    }

    /**
     * Reads and verifies the announced binary length and complete set of ordered parts.
     * @param reference Completed blob descriptor.
     * @param limit Maximum allowed size in bytes.
     * @return Exact transferred content.
     */
    private suspend fun readBlob(reference: DocumentReference, limit: Int): ByteArray {
        val metadata = reference.get(Source.SERVER).await()
        val size = metadata.getLong("bytes")?.takeIf { it in 1L..limit.toLong() }?.toInt()
            ?: throw IOException("Invalid account sync data size.")
        val expected = (size + CHUNK_BYTES - 1) / CHUNK_BYTES
        if (metadata.getLong("parts") != expected.toLong()) throw IOException("Incomplete account sync data.")
        val parts = reference.collection("parts").limit(expected.toLong() + 1).get(Source.SERVER).await().documents
        if (parts.size != expected) throw IOException("Incomplete account sync data.")
        val byIndex = parts.associateBy(DocumentSnapshot::getId)
        val output = ByteArray(size)
        for (index in 0 until expected) {
            val part = byIndex[index.toString()]?.getBlob("data")?.toBytes()
                ?: throw IOException("A sync data part is missing.")
            val offset = index * CHUNK_BYTES
            if (part.size != minOf(CHUNK_BYTES, size - offset)) throw IOException("Invalid sync data length.")
            part.copyInto(output, offset)
        }
        return output
    }
}

/**
 * Extracts the identifiers of portable bug attachments from saved projects.
 * @return Set of validated image IDs.
 */
internal fun WorkspaceDocument.attachmentIds(): Set<String> = buildSet {
    JSONArray(projects).objects().forEach { project ->
        project.optJSONArray("tasks")?.objects()?.forEach { task ->
            task.optJSONObject("attachment")?.optString("id")?.takeIf(String::isNotBlank)?.let { add(validUuid(it)) }
        }
    }
}

/**
 * Encodes the workspace as a bounded compressed payload.
 * @param document Account data to encode.
 * @return Gzip-compressed UTF-8 bytes.
 */
private fun compressWorkspace(document: WorkspaceDocument): ByteArray {
    val source = document.json().toString().toByteArray(Charsets.UTF_8)
    if (source.size > MAX_WORKSPACE_BYTES) throw IOException("This workspace exceeds the supported sync size.")
    return ByteArrayOutputStream().apply { GZIPOutputStream(this).use { it.write(source) } }.toByteArray()
}

/**
 * Restores a workspace without allowing compressed data to exceed the supported size.
 * @param bytes Compressed content read from the account.
 * @return Validated account workspace.
 */
private fun decompressWorkspace(bytes: ByteArray): WorkspaceDocument {
    val output = ByteArrayOutputStream()
    GZIPInputStream(bytes.inputStream()).use { stream ->
        val buffer = ByteArray(8_192)
        while (true) {
            val read = stream.read(buffer)
            if (read < 0) break
            if (output.size() + read > MAX_WORKSPACE_BYTES) throw IOException("The account workspace exceeds the supported sync size.")
            output.write(buffer, 0, read)
        }
    }
    return WorkspaceDocument.decode(output.toString(Charsets.UTF_8.name()))
}

/**
 * Accepts a canonical UUID before using an ID in a local or remote path.
 * @param value The stored identifier.
 * @return Validated identifier.
 */
private fun validUuid(value: String?): String {
    val id = value ?: throw IOException("The synced record is missing its identifier.")
    if (runCatching { UUID.fromString(id).toString() }.getOrNull() != id) throw IOException("Invalid synced record ID.")
    return id
}
