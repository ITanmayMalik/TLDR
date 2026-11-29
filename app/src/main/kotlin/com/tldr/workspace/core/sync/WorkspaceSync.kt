package com.tldr.workspace.core.sync

import com.tldr.workspace.core.workspace.WorkspaceOwner
import com.tldr.workspace.core.workspace.WorkspaceRepository
import java.io.IOException
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

internal enum class WorkspaceSyncPhase { Connecting, Syncing, Synced, Pending }
internal data class WorkspaceSyncStatus(val phase: WorkspaceSyncPhase = WorkspaceSyncPhase.Connecting, val conflicts: Int = 0)
internal data class WorkspaceSyncFrame(val owner: WorkspaceOwner, val local: WorkspaceDocument, val baseline: ServerWorkspace?)

internal sealed interface WorkspaceSyncApply {
    data object Retry : WorkspaceSyncApply
    data class Applied(val changed: Boolean) : WorkspaceSyncApply
}

/** Reconciles the saved device copy with the signed-in account and retries pending work. */
internal class WorkspaceSync @Inject constructor(private val remote: FirestoreWorkspaceSync) {
    /**
     * Runs until the account is closed, reacting to local saves and changes from other devices.
     * @param uid The active Firebase account ID.
     * @param repository Account-scoped local data.
     * @param status Publishes progress when the account connects, syncs, or retries.
     * @param refresh Updates the UI after remote data reaches the local database.
     */
    suspend fun run(
        uid: String, repository: WorkspaceRepository, status: (WorkspaceSyncStatus) -> Unit, refresh: suspend () -> Unit,
    ) = coroutineScope {
        val work = Channel<Unit>(Channel.CONFLATED)
        var checkpoint: String? = null
        var current = WorkspaceSyncStatus()
        launch {
            repository.syncTriggers.collect { work.trySend(Unit) }
        }
        launch {
            remote.revisions(uid).retryWhen { cause, attempt ->
                if (cause is CancellationException) throw cause
                work.trySend(Unit)
                delay(minOf(60_000L, 1_000L shl attempt.coerceAtMost(6).toInt()))
                true
            }.collect { revision ->
                if (revision != checkpoint || current.phase != WorkspaceSyncPhase.Synced) work.trySend(Unit)
            }
        }
        work.trySend(Unit)
        var failures = 0
        while (true) {
            work.receive()
            current = current.copy(phase = WorkspaceSyncPhase.Syncing)
            status(current)
            try {
                val outcome = withTimeout(90_000L) { withContext(Dispatchers.IO) { sync(uid, repository) } }
                if (outcome.changed) refresh()
                checkpoint = outcome.revision.orEmpty()
                failures = 0
                current = WorkspaceSyncStatus(WorkspaceSyncPhase.Synced, outcome.conflicts)
            } catch (error: Exception) {
                if (error is CancellationException && error !is TimeoutCancellationException) throw error
                current = current.copy(phase = WorkspaceSyncPhase.Pending)
                status(current)
                delay(minOf(60_000L, 1_000L shl failures.coerceAtMost(6)))
                failures++
                work.trySend(Unit)
            }
            status(current)
        }
    }

    /**
     * Repeats if a device saves while the network transaction is in flight.
     * @param uid Active account.
     * @param repository Account-scoped local copy.
     * @return Outcome used for UI updates and observer deduplication.
     */
    private suspend fun sync(uid: String, repository: WorkspaceRepository): SyncOutcome {
        repeat(8) {
            val frame = repository.syncFrame()
            val server = remote.read(uid, frame.baseline)
            if (server == null && frame.baseline == null &&
                frame.local.projects == "[]" && frame.local.displayName.isBlank()
            ) return SyncOutcome(null, 0, false)
            val merge = if (server == null) WorkspaceMerge(frame.local, 0)
            else mergeWorkspace(frame.baseline?.document, frame.local, server.document)
            val committed = if (server != null && merge.document.sameData(server.document)) server else {
                remote.uploadNewAttachments(uid, frame.owner, merge.document, server?.document?.attachmentIds().orEmpty())
                remote.publish(uid, server, merge.document, merge.conflicts) ?: return@repeat
            }
            remote.restoreAttachments(uid, frame.owner, committed.document)
            when (val applied = repository.applySync(frame.local, committed)) {
                WorkspaceSyncApply.Retry -> Unit
                is WorkspaceSyncApply.Applied -> return SyncOutcome(committed.revision, committed.conflicts, applied.changed)
            }
        }
        throw IOException("Another device is updating this workspace.")
    }
}

private data class SyncOutcome(val revision: String?, val conflicts: Int, val changed: Boolean)
