package com.tldr.workspace.core.workspace

import android.content.Context
import android.net.Uri
import com.tldr.workspace.core.sync.ServerWorkspace
import com.tldr.workspace.core.sync.WorkspaceDocument
import com.tldr.workspace.core.sync.WorkspaceSyncApply
import com.tldr.workspace.core.sync.WorkspaceSyncFrame
import com.tldr.workspace.core.sync.attachmentIds
import com.tldr.workspace.core.sync.sameData
import com.tldr.workspace.data.database.OperationReceipt
import com.tldr.workspace.data.database.WorkspaceDatabase
import com.tldr.workspace.data.database.WorkspaceRoomStore
import com.tldr.workspace.data.database.WorkspaceSyncEntity
import com.tldr.workspace.feature.notes.data.NoteImport
import com.tldr.workspace.feature.projects.data.Project
import com.tldr.workspace.feature.vault.data.Secret
import com.tldr.workspace.feature.vault.data.VaultCrypto
import com.tldr.workspace.feature.vault.data.VaultStore
import com.tldr.workspace.feature.vault.data.VaultUnlockKey
import com.tldr.workspace.feature.vault.data.toSecret
import com.tldr.workspace.feature.work.data.BugAttachment
import com.tldr.workspace.feature.work.data.bugAttachmentFile
import com.tldr.workspace.feature.work.data.copyBugAttachment
import com.tldr.workspace.feature.work.data.migrateBugAttachments
import com.tldr.workspace.feature.work.data.reportBug
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.android.scopes.ViewModelScoped
import java.io.File
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray

/** Coordinates atomic mutations and projects the existing on-disk schema into immutable records. */
@ViewModelScoped
internal class WorkspaceRepository @Inject constructor(@ApplicationContext private val context: Context) {
    private val lock = Mutex()
    private val syncRequests = MutableSharedFlow<Unit>(replay = 1)
    val syncTriggers = syncRequests.asSharedFlow()
    private lateinit var owner: WorkspaceOwner
    private var database: WorkspaceDatabase? = null
    private val room by lazy {
        val db = WorkspaceDatabase.open(context, owner.databaseName)
        database = db
        WorkspaceRoomStore(db)
    }

    /**
     * Assigns this repository to one authenticated workspace before performing I/O.
     * @param account Local storage owner.
     */
    fun bind(account: WorkspaceOwner) {
        check(!::owner.isInitialized || owner == account)
        owner = account
    }

    /** Releases the database when its owning view model is cleared. */
    fun close() {
        database?.close()
    }

    /**
     * Loads the saved projects.
     * @return Projects in storage order.
     */
    suspend fun load(): List<Project> = withContext(Dispatchers.IO) {
        lock.withLock { readProjects().objects().map { it.toProject() } }
    }

    /**
     * Commits a transaction and returns its result and the resulting snapshot.
     * @param update Mutation applied to a private copy of the current disk state.
     * @return The mutation result and the committed projects.
     */
    suspend fun <T> commit(update: Transaction.() -> T): Pair<T, List<Project>> = withContext(Dispatchers.IO) {
        lock.withLock {
            val projects = readProjects()
            val result = Transaction(projects).update()
            val snapshot = projects.objects().map { it.toProject() }
            room.write(projects.toString())
            requestSync()
            result to snapshot
        }
    }

    /**
     * Applies a local mutation once and recovers the same result if its key is replayed.
     * @param key Stable ID for the logical operation.
     * @param update Transaction returning a record ID or a non-sensitive outcome.
     * @return Original result and the latest committed workspace.
     */
    suspend fun commitOnce(key: String, update: Transaction.() -> String): Pair<String, List<Project>> =
        withContext(Dispatchers.IO) {
            lock.withLock {
                val projects = readProjects()
                val prior = room.receipt(key)
                if (prior != null) return@withLock prior.result to projects.objects().map { it.toProject() }
                val receipt = OperationReceipt(key, Transaction(projects).update())
                val snapshot = projects.objects().map { it.toProject() }
                val duplicate = room.writeOnce(projects.toString(), receipt)
                if (duplicate == null) {
                    requestSync()
                    receipt.result to snapshot
                }
                else duplicate.result to readProjects().objects().map { it.toProject() }
            }
        }

    /**
     * Recovers an operation after an uncertain save outcome without applying it again.
     * @param key Stable ID used when attempting the write.
     * @return Committed outcome and workspace, or null when there is no receipt.
     */
    suspend fun recoverCommit(key: String): Pair<String, List<Project>>? = withContext(Dispatchers.IO) {
        lock.withLock {
            val receipt = room.receipt(key) ?: return@withLock null
            receipt.result to readProjects().objects().map { it.toProject() }
        }
    }

    /** Requests a sync while leaving any saved edits in Room until acknowledged. */
    fun requestSync() {
        syncRequests.tryEmit(Unit)
    }

    /**
     * Resolves the local attribution preference and imports the previous device value once.
     * @param legacyName Attribution setting from older versions.
     * @return Saved account display name.
     */
    suspend fun prepareSync(legacyName: String): String = withContext(Dispatchers.IO) {
        lock.withLock {
            val current = room.syncState() ?: WorkspaceSyncEntity(
                displayName = legacyName, remoteRevision = null, remoteDocument = null, conflicts = 0,
            ).also {
                val legacy = WorkspaceDocument(readProjects().toString(), legacyName)
                migrateBugAttachments(context, owner, legacy.attachmentIds())
                room.writeSyncState(it)
            }
            current.displayName
        }
    }

    /**
     * Saves attribution alongside the workspace so it can be merged offline.
     * @param name New account display name.
     * @return Normalized value committed to Room.
     */
    suspend fun saveDisplayName(name: String): String = withContext(Dispatchers.IO) {
        lock.withLock {
            val current = checkNotNull(room.syncState())
            val trimmed = name.trim()
            if (current.displayName != trimmed) {
                room.writeSyncState(current.copy(displayName = trimmed))
                requestSync()
            }
            trimmed
        }
    }

    /**
     * Reads the current local state and the last common server version under the mutation lock.
     * @return Frame used to reconcile an account.
     */
    suspend fun syncFrame(): WorkspaceSyncFrame = lock.withLock {
        val state = checkNotNull(room.syncState())
        val baseline = state.remoteRevision?.let { revision ->
            ServerWorkspace(revision, WorkspaceDocument.decode(checkNotNull(state.remoteDocument)), state.conflicts)
        }
        WorkspaceSyncFrame(owner, WorkspaceDocument(readProjects().toString(), state.displayName), baseline)
    }

    /**
     * Applies an acknowledged server version when there has been no intervening local edit.
     * @param original Device data used for the network reconciliation.
     * @param committed Server version acknowledged by Firestore.
     * @return Result indicating a retry or a resolved local update.
     */
    suspend fun applySync(original: WorkspaceDocument, committed: ServerWorkspace): WorkspaceSyncApply = lock.withLock {
        val checkpoint = checkNotNull(room.syncState())
        val local = WorkspaceDocument(readProjects().toString(), checkpoint.displayName)
        if (!local.sameData(original)) return@withLock WorkspaceSyncApply.Retry
        val target = committed.document
        val different = !target.sameData(local)
        val state = checkpoint.copy(
            displayName = target.displayName, remoteRevision = committed.revision,
            remoteDocument = target.json().toString(), conflicts = committed.conflicts,
        )
        if (different) room.reconcile(target.projects, state)
        else if (state != checkpoint) room.writeSyncState(state)
        WorkspaceSyncApply.Applied(different)
    }

    /**
     * Reads one selected document.
     * @param uri URI supplied by the Android document provider.
     * @return Extracted document title and body.
     */
    suspend fun readDocument(uri: Uri): NoteImport.Document = withContext(Dispatchers.IO) {
        NoteImport.read(context.contentResolver, uri)
    }

    /**
     * Saves a bug and copies its image into app-private storage when present.
     * @param projectId Bug destination project.
     * @param title Bug title.
     * @param description Reproduction details and device information.
     * @param image Optional Android share URI.
     * @return The successfully committed projects.
     */
    suspend fun reportSharedBug(
        projectId: String, title: String, description: String, image: Uri?,
    ): List<Project> = withContext(Dispatchers.IO) {
        val attachment = image?.let { copyBugAttachment(context, it, owner) }
        try {
            commit { reportBug(projectId, null, title, description, attachment) }.second
        } catch (error: Exception) {
            if (error !is kotlin.coroutines.cancellation.CancellationException) {
                attachment?.let { attachmentFile(it).delete() }
            }
            throw error
        }
    }

    /**
     * Resolves a saved image only in the active account's private cache.
     * @param attachment Record saved in the current workspace.
     * @return Account-scoped path for the image.
     */
    fun attachmentFile(attachment: BugAttachment): File = bugAttachmentFile(context, attachment.id, owner)

    /**
     * Unlocks the committed vault without writing the workspace.
     * @param projectId Project that owns the vault.
     * @param password Vault password.
     * @return Decrypted entries.
     */
    suspend fun unlock(projectId: String, password: CharArray): List<Secret> = withContext(Dispatchers.IO) {
        lock.withLock {
            val project = readProjects().requireItem(projectId)
            VaultStore.unlock(projectId, project.value("vault"), password).entries.map { it.toSecret() }
        }
    }

    /**
     * Verifies the password and returns a credential for this unlocked session.
     * @param projectId Owning project.
     * @param password Submitted vault password.
     * @return Key and authenticated entries. The caller must close the key.
     */
    suspend fun vaultSession(projectId: String, password: CharArray): Pair<VaultUnlockKey, List<Secret>> = withContext(Dispatchers.IO) {
        lock.withLock {
            val envelope = readProjects().requireItem(projectId).value("vault")
            val key = VaultCrypto.deriveForVault(password, envelope)
            try { key to VaultStore.unlock(projectId, envelope, key).entries.map { it.toSecret() } }
            catch (error: Exception) { key.close(); throw error }
        }
    }

    /**
     * Opens the committed vault with a credential released by device biometrics.
     * @param projectId Project that owns the vault.
     * @param key Live vault credential.
     * @return The authenticated secret entries.
     */
    suspend fun unlock(projectId: String, key: VaultUnlockKey): List<Secret> = withContext(Dispatchers.IO) {
        lock.withLock {
            val envelope = readProjects().requireItem(projectId).value("vault")
            VaultStore.unlock(projectId, envelope, key).entries.map { it.toSecret() }
        }
    }

    /**
     * Verifies the password before allowing a local Keystore enrollment.
     * @param projectId Project that owns the vault.
     * @param password Password supplied for enrollment.
     * @param enroll Operation using the verified credential.
     * @return Whether local enrollment succeeded.
     */
    suspend fun enrollVaultKey(
        projectId: String, password: CharArray, enroll: suspend (VaultUnlockKey) -> Boolean,
    ): Boolean = withContext(Dispatchers.IO) {
        val envelope = lock.withLock { readProjects().requireItem(projectId).value("vault") }
        VaultCrypto.deriveForVault(password, envelope).use { key ->
            VaultStore.unlock(projectId, envelope, key)
            enroll(key)
        }
    }

    /**
     * Imports the original workspace once and leaves its file available for recovery.
     * @return A private mutable copy of the committed projects.
     */
    private suspend fun readProjects(): JSONArray {
        room.read()?.let { return JSONArray(it) }
        val legacy = if (owner.usesLegacyFiles) Workspace(context).projects else JSONArray()
        room.write(legacy.toString())
        return legacy
    }
}
