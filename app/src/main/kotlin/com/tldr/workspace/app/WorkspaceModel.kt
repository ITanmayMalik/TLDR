package com.tldr.workspace.app

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.tldr.workspace.core.preferences.AppearanceStore
import com.tldr.workspace.core.sync.WorkspaceSync
import com.tldr.workspace.core.sync.WorkspaceSyncPhase
import com.tldr.workspace.core.sync.WorkspaceSyncStatus
import com.tldr.workspace.core.workspace.Transaction
import com.tldr.workspace.core.workspace.WorkspaceOwner
import com.tldr.workspace.core.workspace.WorkspaceOwnerStore
import com.tldr.workspace.core.workspace.WorkspaceRepository
import com.tldr.workspace.feature.notes.data.ImportReport
import com.tldr.workspace.feature.notes.data.NoteImport
import com.tldr.workspace.feature.notes.data.importNotes
import com.tldr.workspace.feature.notes.data.setNoteAuthor
import com.tldr.workspace.feature.projects.data.Project
import com.tldr.workspace.feature.projects.data.ProjectAccessRepository
import com.tldr.workspace.feature.vault.data.Secret
import com.tldr.workspace.feature.vault.data.SecretDraft
import com.tldr.workspace.feature.vault.data.SecretEnvironment
import com.tldr.workspace.feature.vault.data.VaultUnlockKey
import com.tldr.workspace.feature.vault.data.createVault
import com.tldr.workspace.feature.vault.data.decodeSecret
import com.tldr.workspace.feature.vault.data.exportSecret
import com.tldr.workspace.feature.vault.data.parseDotEnv
import com.tldr.workspace.feature.vault.data.saveSecrets
import com.tldr.workspace.feature.vault.data.deleteSecret
import com.tldr.workspace.feature.work.data.BugAttachment
import com.tldr.workspace.feature.work.data.Sprint
import com.tldr.workspace.feature.work.data.WORK_CHANGED
import com.tldr.workspace.feature.work.data.WorkChange
import com.tldr.workspace.feature.work.data.WorkEdit
import com.tldr.workspace.feature.work.data.applyWorkChange
import com.tldr.workspace.feature.work.data.previewWork
import dagger.hilt.android.lifecycle.HiltViewModel
import java.io.File
import java.io.IOException
import java.security.GeneralSecurityException
import java.util.UUID
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal data class WorkspaceState(
    val projects: List<Project> = emptyList(), val loading: Boolean = true, val loadFailed: Boolean = false,
    val saving: Boolean = false, val importing: Boolean = false, val message: String? = null,
    val report: ImportReport? = null, val vault: OpenVault? = null, val vaultGeneration: Int = 0,
    val undo: WorkUndo? = null, val vaultFailure: VaultFailure? = null,
    val sync: WorkspaceSyncStatus = WorkspaceSyncStatus(),
)
internal data class WorkUndo(val key: String, val change: WorkChange, val actor: String, val message: String)
internal data class VaultFailure(val projectId: String, val attempt: String, val message: String)
internal data class OpenVault(val projectId: String, val secrets: List<Secret>)
internal sealed interface VaultWrite {
    data class Entry(val draft: SecretDraft) : VaultWrite
    class DotEnv(val text: String, val environment: SecretEnvironment) : VaultWrite
    class Transfer(val text: String, val password: CharArray, val environment: SecretEnvironment) : VaultWrite
}

@HiltViewModel
internal class WorkspaceModel @Inject constructor(
    private val repository: WorkspaceRepository, private val appearance: AppearanceStore,
    private val owners: WorkspaceOwnerStore, private val cloud: WorkspaceSync,
    private val projectAccess: ProjectAccessRepository,
) : ViewModel() {
    private val mutable = MutableStateFlow(WorkspaceState())
    val state = mutable.asStateFlow()
    private var accountId: String? = null
    private var owner: WorkspaceOwner? = null
    private var accountActive = false
    private var cloudJob: Job? = null
    private var vaultKey: VaultUnlockKey? = null
    private val authoredBy = MutableStateFlow("")
    val noteAuthor = authoredBy.asStateFlow()

    /**
     * Opens the account workspace and resumes background sync for the current session.
     * @param uid Firebase account ID.
     */
    fun openAccount(uid: String) {
        val previous = accountId
        check(previous == null || previous == uid)
        accountId = uid
        accountActive = true
        if (owner == null || mutable.value.loadFailed) reload() else startCloudSync(uid)
    }

    /** Stops work for the previous account before Firebase credentials are changed. */
    fun pauseCloudSync() {
        accountActive = false
        cloudJob?.cancel()
        cloudJob = null
    }

    /** Requests a sync pass while the authenticated account is open. */
    fun syncNow() {
        repository.requestSync()
    }

    /**
     * Starts exactly one cloud sync job for the open account.
     * @param uid Firebase identity bound to this local workspace.
     */
    private fun startCloudSync(uid: String) {
        if (!accountActive || cloudJob?.isActive == true) return
        cloudJob = viewModelScope.launch {
            try {
                refreshFromCloud()
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                mutable.update { it.copy(sync = WorkspaceSyncStatus(WorkspaceSyncPhase.Pending)) }
            }
            cloud.run(uid, repository, { status -> mutable.update { it.copy(sync = status) } }, ::refreshFromCloud)
        }
    }

    /** Reads the latest reconciled Room snapshot without replacing an in-progress edit preview. */
    private suspend fun refreshFromCloud() {
        while (true) {
            val previous = state.first { !it.saving && !it.importing }
            val priorName = authoredBy.value
            val projects = repository.load()
            val name = repository.prepareSync("")
            val now = mutable.value
            if (now.saving || now.importing || now.projects !== previous.projects || authoredBy.value != priorName) continue
            authoredBy.value = name
            val vaultProject = now.vault?.projectId
            val beforeVault = now.projects.firstOrNull { it.id == vaultProject }
            val afterVault = projects.firstOrNull { it.id == vaultProject }
            val keepVault = beforeVault != null && afterVault?.hasVault == true &&
                beforeVault.vaultRevision == afterVault.vaultRevision
            if (!keepVault) { vaultKey?.close(); vaultKey = null }
            mutable.update { current ->
                if (current.vault == null || keepVault) current.copy(projects = projects)
                else current.copy(projects = projects, vault = null, vaultFailure = null, vaultGeneration = current.vaultGeneration + 1)
            }
            return
        }
    }

    /** Releases this account's underlying Room database. */
    override fun onCleared() {
        vaultKey?.close()
        pauseCloudSync()
        repository.close()
    }

    /**
     * Saves the account attribution name for future notes and syncs it on other devices.
     * @param name The display name to save.
     * @param done Called after the preference has been saved.
     */
    fun setNoteAuthor(name: String, done: () -> Unit = {}) {
        if (owner == null) return
        viewModelScope.launch {
            try {
                authoredBy.value = repository.saveDisplayName(name)
                done()
            } catch (_: IOException) {
                mutable.update { it.copy(message = "The display name could not be saved.") }
            }
        }
    }

    /** Reads or retries opening the local workspace. */
    fun reload() {
        val uid = accountId ?: return
        mutable.update { it.copy(loading = true, loadFailed = false) }
        viewModelScope.launch {
            try {
                if (owner == null) {
                    val account = owners.open(uid)
                    repository.bind(account)
                    authoredBy.value = repository.prepareSync(appearance.noteAuthor(account).first())
                    owner = account
                }
                val projects = repository.load()
                mutable.update { it.copy(projects = projects, loading = false) }
                startCloudSync(uid)
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                mutable.update { it.copy(loading = false, loadFailed = true) }
            }
        }
    }

    /** Clears feedback after it has been consumed. */
    fun clearMessage() { mutable.update { it.copy(message = null) } }

    /** Clears the batch import report. */
    fun clearReport() { mutable.update { it.copy(report = null) } }

    /**
     * Resolves an image in the signed-in account's private cache.
     * @param attachment Bug attachment from the current workspace.
     * @return Account-scoped image file.
     */
    fun attachmentFile(attachment: BugAttachment): File = repository.attachmentFile(attachment)

    /**
     * Saves a prefilled bug report in the selected project backlog.
     * @param projectId Target project.
     * @param title Bug title.
     * @param details Bug reproduction and device details.
     * @param image Optional shared image URI.
     * @param done Called after the report has been written.
     */
    fun reportSharedBug(projectId: String, title: String, details: String, image: Uri?, done: () -> Unit) = runSave {
        val projects = repository.reportSharedBug(projectId, title, details, image)
        mutable.update { it.copy(projects = projects, message = "Bug report saved to the backlog.") }
        done()
    }

    /**
     * Commits a workspace edit once and publishes the saved state.
     * @param change Transaction to run off the main thread.
     * @param done Callback after a successful write.
     */
    fun save(change: Transaction.() -> Unit, done: () -> Unit = {}) {
        saveRecord({ change(); "" }) { done() }
    }

    /**
     * Commits a record write once and returns its stable identifier.
     * @param change Transaction producing a record ID.
     * @param done Callback receiving the original committed result.
     */
    fun saveRecord(change: Transaction.() -> String, done: (String) -> Unit = {}) = runSave {
        val (result, projects) = persistOnce(UUID.randomUUID().toString(), change)
        mutable.update { it.copy(projects = projects) }
        done(result)
    }

    /**
     * Revokes shared access first, then removes the owner’s private project and closes its vault.
     * @param projectId Project whose owner is deleting it.
     * @param confirmation Exact name entered by the owner.
     * @param done Runs after both the server and local save have completed.
     */
    fun deleteProject(projectId: String, confirmation: String, done: () -> Unit) = runSave {
        val project = mutable.value.projects.firstOrNull { it.id == projectId } ?: return@runSave
        require(project.title == confirmation) { "Type the exact project name to confirm." }
        try {
            projectAccess.closeProject(checkNotNull(accountId), projectId, confirmation)
        } catch (error: com.google.firebase.firestore.FirebaseFirestoreException) {
            throw IllegalArgumentException("Could not confirm deletion with Firebase. Check your connection and access.", error)
        }
        val (_, projects) = persistOnce(UUID.randomUUID().toString()) { deleteProject(projectId, confirmation); projectId }
        if (mutable.value.vault?.projectId == projectId) lockVault()
        mutable.update { it.copy(projects = projects, undo = null, message = "Project deleted.") }
        done()
    }

    /**
     * Previews a workflow edit immediately and offers Undo after a successful write.
     * @param change Issue and expected transition.
     * @param actor Local name attached to its history event.
     * @param committed Callback after the saved transition is published.
     * @return Whether the edit was accepted for saving.
     */
    fun updateWork(change: WorkChange, actor: String, committed: () -> Unit = {}): Boolean =
        submitWork(change, actor, offerUndo = true, committed = committed)

    /**
     * Reverses the current undoable edit if it still matches the issue.
     * @param key ID of the displayed Undo action.
     */
    fun undoWork(key: String) {
        viewModelScope.launch {
            state.first { !it.saving && !it.importing }
            val pending = mutable.value.undo?.takeIf { it.key == key } ?: return@launch
            if (!submitWork(pending.change, pending.actor, offerUndo = false)) {
                mutable.update { it.copy(undo = null, message = "This issue has changed. Undo is no longer available.") }
            }
        }
    }

    /**
     * Retires the completed or dismissed Undo action.
     * @param key ID of the snackbar that closed.
     */
    fun dismissUndo(key: String) {
        mutable.update { if (it.undo?.key == key) it.copy(undo = null) else it }
    }

    /**
     * Applies a reversible change to the UI, then reconciles it with storage.
     * @param change Issue and expected transition.
     * @param actor Local author of the change.
     * @param offerUndo Whether success should create an inverse action.
     * @param committed Callback after the change is committed.
     * @return Whether the operation was scheduled.
     */
    private fun submitWork(change: WorkChange, actor: String, offerUndo: Boolean, committed: () -> Unit = {}): Boolean {
        val previous = mutable.value.projects
        val preview = previous.previewWork(change) ?: return false
        val key = UUID.randomUUID().toString()
        return runSave(
            onStart = { mutable.update { it.copy(projects = preview, undo = null) } },
            onFail = { mutable.update { if (it.projects === preview) it.copy(projects = previous) else it } },
        ) {
            val (outcome, projects) = persistOnce(key) { applyWorkChange(change, actor) }
            val wasApplied = outcome == WORK_CHANGED
            val undo = if (wasApplied && offerUndo) {
                val message = when (val edit = change.edit) {
                    is WorkEdit.Status -> "Moved to ${edit.after.storedValue}"
                    is WorkEdit.Sprint -> "Sprint assignment updated"
                }
                WorkUndo(key, change.reverse(), actor, message)
            } else null
            mutable.update {
                it.copy(projects = projects, undo = undo, message = when {
                    !wasApplied -> "This issue has changed. The update could not be applied."
                    !offerUndo -> "Change undone"
                    else -> it.message
                })
            }
            if (wasApplied) committed()
        }
    }

    /**
     * Saves a local operation or reconciles its receipt when the write outcome is uncertain.
     * @param key Stable identity for the operation.
     * @param change Workspace mutation returning a non-sensitive result.
     * @return The original outcome and the committed workspace.
     */
    private suspend fun persistOnce(key: String, change: Transaction.() -> String): Pair<String, List<Project>> {
        try {
            return repository.commitOnce(key, change)
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            val recovered = try {
                repository.recoverCommit(key)
            } catch (recovery: Exception) {
                if (recovery is CancellationException) throw recovery
                error.addSuppressed(recovery)
                null
            }
            return recovered ?: throw error
        }
    }

    /**
     * Imports selected files or shared text into a captured destination.
     * @param projectId Project that requested the import.
     * @param files Document provider URIs.
     * @param text Shared text, when supplied instead of files.
     * @param addedBy Display name of the person adding the notes.
     */
    fun import(projectId: String, files: List<Uri>, text: NoteImport.Document? = null, addedBy: String) {
        if (mutable.value.importing || mutable.value.loading) return
        mutable.update { it.copy(importing = true) }
        viewModelScope.launch {
            try {
                val failures = mutableListOf<String>()
                val documents = files.mapIndexedNotNull { index, uri ->
                    try {
                        repository.readDocument(uri)
                    } catch (error: Exception) {
                        if (error is CancellationException) throw error
                        val reason = when (error) {
                            is SecurityException -> "Access expired. Select the file again."
                            is java.nio.charset.CharacterCodingException -> "Use UTF-8 text."
                            is org.xmlpull.v1.XmlPullParserException -> "The Word document could not be read."
                            is IOException -> error.message ?: "The file could not be opened."
                            else -> "The file could not be read."
                        }
                        failures.add("File ${index + 1}: $reason")
                        null
                    }
                } + listOfNotNull(text)
                if (documents.isNotEmpty()) {
                    val (_, projects) = persistOnce(UUID.randomUUID().toString()) {
                        importNotes(projectId, documents, addedBy)
                        ""
                    }
                    mutable.update { it.copy(projects = projects) }
                }
                mutable.update { it.copy(report = ImportReport(documents.size, failures)) }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                mutable.update { it.copy(report = ImportReport(0, listOf("Unable to save the imported notes."))) }
            } finally {
                mutable.update { it.copy(importing = false) }
            }
        }
    }

    /** Drops unlocked data and invalidates results from vault work already in flight. */
    fun lockVault() {
        vaultKey?.close()
        vaultKey = null
        mutable.update { it.copy(vault = null, vaultFailure = null, vaultGeneration = it.vaultGeneration + 1) }
    }

    /**
     * Clears rejected-input feedback when the user tries a new vault entry.
     * @param projectId Owner of the displayed failure.
     */
    fun clearVaultFailure(projectId: String) {
        mutable.update { if (it.vaultFailure?.projectId == projectId) it.copy(vaultFailure = null) else it }
    }

    /**
     * Reports a biometric or password setup failure within the vault.
     * @param projectId Project that owns the vault.
     * @param message Recovery guidance for the user.
     */
    fun showVaultFailure(projectId: String, message: String) {
        mutable.update { it.copy(vaultFailure = VaultFailure(projectId, UUID.randomUUID().toString(), message)) }
    }

    /**
     * Confirms the vault password and hands a short-lived key to local biometric enrollment.
     * @param projectId Project with an unlocked vault.
     * @param password Password entered for enrollment.
     * @param enroll Function that wraps the verified key.
     * @return Whether enrollment completed in the current session.
     */
    suspend fun enrollVaultBiometrics(
        projectId: String, password: CharArray, enroll: suspend (VaultUnlockKey) -> Boolean,
    ): Boolean {
        val generation = mutable.value.vaultGeneration
        return try {
            if (mutable.value.vault?.projectId != projectId) return false
            repository.enrollVaultKey(projectId, password) { key ->
                if (mutable.value.vaultGeneration == generation) enroll(key) else false
            } && mutable.value.vaultGeneration == generation
        } finally {
            password.fill('\u0000')
        }
    }

    /**
     * Verifies a biometrically released vault key before opening the vault or disclosing an entry.
     * @param projectId Project that owns the vault.
     * @param key Live biometric unlock credential.
     * @param generation Vault session captured before opening the system prompt.
     * @param disclose Callback for an already unlocked vault, or null to open it.
     * @return Whether the credential was applied to the active session.
     */
    suspend fun openVaultWithBiometrics(
        projectId: String, key: VaultUnlockKey, generation: Int, disclose: (() -> Unit)? = null,
    ): Boolean {
        if (mutable.value.vaultGeneration != generation) return false
        val entries = repository.unlock(projectId, key)
        val now = mutable.value
        if (now.vaultGeneration != generation) return false
        if (disclose == null) {
            vaultKey?.close()
            vaultKey = key.copyCredential()
            mutable.update { it.copy(vault = OpenVault(projectId, entries)) }
        }
        else if (now.vault?.projectId == projectId) disclose() else return false
        return true
    }

    /**
     * Creates or unlocks a vault.
     * @param project Project that owns the vault.
     * @param password Password characters owned by this operation.
     */
    fun unlock(project: Project, password: CharArray) {
        val generation = mutable.value.vaultGeneration
        runSave(cleanup = { password.fill('\u0000') }, vaultProject = project.id) {
            if (!project.hasVault) {
                val (_, projects) = repository.commit { createVault(project.id, password) }
                mutable.update { it.copy(projects = projects) }
            }
            val (key, entries) = repository.vaultSession(project.id, password)
            if (mutable.value.vaultGeneration == generation) {
                vaultKey?.close()
                vaultKey = key
                mutable.update { it.copy(vault = OpenVault(project.id, entries)) }
            } else key.close()
        }
    }

    /**
     * Confirms possession of the project vault password before exposing a secret.
     * @param projectId Vault owner.
     * @param password Vault password characters owned by this operation.
     * @param done Callback dispatched only while the vault session is current.
     */
    fun authorizeVault(projectId: String, password: CharArray, done: () -> Unit) {
        val generation = mutable.value.vaultGeneration
        runSave(cleanup = { password.fill('\u0000') }, vaultProject = projectId) {
            repository.unlock(projectId, password)
            if (mutable.value.vaultGeneration == generation && mutable.value.vault?.projectId == projectId) done()
        }
    }

    /**
     * Saves secrets using the current session key.
     * @param projectId Unlocked project.
     * @param input Add, edit, or import operation.
     * @param done Called after the encrypted save succeeds.
     */
    fun writeOpenSecrets(projectId: String, input: VaultWrite, done: () -> Unit) {
        val key = vaultKey?.takeIf { mutable.value.vault?.projectId == projectId }?.copyCredential() ?: return
        val generation = mutable.value.vaultGeneration
        runSave(cleanup = { key.close(); if (input is VaultWrite.Transfer) input.password.fill('\u0000') }, vaultProject = projectId) {
            val drafts = withContext(Dispatchers.Default) {
                when (input) {
                    is VaultWrite.Entry -> listOf(input.draft)
                    is VaultWrite.DotEnv -> parseDotEnv(input.text, input.environment)
                    is VaultWrite.Transfer -> decodeSecret(input.text, input.password).let {
                        listOf(SecretDraft(null, it.label, it.value, input.environment))
                    }
                }
            }
            check(mutable.value.vaultGeneration == generation)
            val (entries, projects) = repository.commit { saveSecrets(projectId, key, drafts) }
            mutable.update { it.copy(projects = projects) }
            if (mutable.value.vaultGeneration == generation) {
                mutable.update { it.copy(vault = OpenVault(projectId, entries)) }
                done()
            }
        }
    }

    /**
     * Deletes a secret only after a new password verification.
     * @param projectId Unlocked project.
     * @param secretId Secret to remove.
     * @param password Vault password for this deletion.
     * @param done Called after the encrypted removal succeeds.
     */
    fun deleteVaultSecret(projectId: String, secretId: String, password: CharArray, done: () -> Unit) {
        val generation = mutable.value.vaultGeneration
        runSave(cleanup = { password.fill('\u0000') }, vaultProject = projectId) {
            val (key, _) = repository.vaultSession(projectId, password)
            val (entries, projects) = key.use { repository.commit { deleteSecret(projectId, it, secretId) } }
            mutable.update { it.copy(projects = projects) }
            if (mutable.value.vaultGeneration == generation && mutable.value.vault?.projectId == projectId) {
                mutable.update { it.copy(vault = OpenVault(projectId, entries)) }
                done()
            }
        }
    }

    /**
     * Encrypts a secret for sharing using a transfer password.
     * @param secret Entry to share.
     * @param password Transfer password characters.
     * @param share Callback receiving only encrypted transfer text.
     */
    fun shareSecret(secret: Secret, password: CharArray, share: (String) -> Unit) {
        val generation = mutable.value.vaultGeneration
        runSave(cleanup = { password.fill('\u0000') }) {
            val transfer = withContext(Dispatchers.Default) { exportSecret(secret, password) }
            if (mutable.value.vaultGeneration == generation) share(transfer)
        }
    }

    /**
     * Runs one interactive mutation and exposes any error to the screen.
     * @param cleanup Erases sensitive arguments when the operation ends.
     * @param onStart Runs synchronously when the write has been accepted.
     * @param onFail Restores any preview after a failed write.
     * @param vaultProject Project receiving private, transient vault feedback.
     * @param action Suspended operation to execute.
     * @return Whether the write was accepted.
     */
    private fun runSave(
        cleanup: () -> Unit = {}, onStart: () -> Unit = {}, onFail: () -> Unit = {}, vaultProject: String? = null,
        action: suspend () -> Unit,
    ): Boolean {
        if (mutable.value.saving || mutable.value.importing || mutable.value.loading || mutable.value.loadFailed) {
            cleanup()
            return false
        }
        mutable.update { it.copy(saving = true) }
        val generation = mutable.value.vaultGeneration
        if (vaultProject != null) clearVaultFailure(vaultProject)
        onStart()
        viewModelScope.launch {
            try {
                action()
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                onFail()
                val message = when (error) {
                    is GeneralSecurityException -> "Could not unlock the encrypted data. Check the password and try again."
                    is IllegalArgumentException -> error.message?.takeIf { it.length < 120 }
                    else -> null
                }
                val text = message ?: "Could not save. Your previous data is still available."
                mutable.update {
                    when {
                        vaultProject == null -> it.copy(message = text)
                        it.vaultGeneration != generation -> it
                        else -> it.copy(vaultFailure = VaultFailure(vaultProject, UUID.randomUUID().toString(), text))
                    }
                }
            } finally {
                cleanup()
                mutable.update { it.copy(saving = false) }
            }
        }
        return true
    }
}
