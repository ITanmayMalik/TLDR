package com.tldr.workspace.data.database

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Transaction
import org.json.JSONArray

@Entity(tableName = "workspace_projects")
internal data class ProjectSnapshotEntity(
    @PrimaryKey val id: String,
    val position: Int,
    val json: String,
)

@Entity(tableName = "workspace_initialization")
internal data class WorkspaceInitializationEntity(@PrimaryKey val id: Int = 0)

/** Records a completed write and its non-sensitive result in the same transaction. */
@Entity(tableName = "workspace_operation_receipts")
internal data class OperationReceipt(@PrimaryKey val id: String, val result: String)

@Dao
internal abstract class WorkspaceDao {
    /**
     * Loads the account preference and most recent server checkpoint.
     * @return Sync state if this local workspace has begun syncing.
     */
    @Query("SELECT * FROM workspace_sync_state WHERE id = 0")
    abstract suspend fun syncState(): WorkspaceSyncEntity?

    /**
     * Stores the account preference or checkpoint.
     * @param state The updated account record.
     */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun writeSyncState(state: WorkspaceSyncEntity)

    /**
     * Persists a merged workspace and its server checkpoint in one transaction.
     * @param rows Projects to persist.
     * @param state The acknowledged account revision and current display name.
     */
    @Transaction
    open suspend fun reconcile(rows: List<ProjectSnapshotEntity>, state: WorkspaceSyncEntity) {
        replace(rows)
        writeSyncState(state)
    }
    /**
     * Retrieves a consistent snapshot when the workspace has been initialized.
     * @return The ordered rows, or null for a fresh database.
     */
    @Transaction
    open suspend fun snapshot(): List<ProjectSnapshotEntity>? =
        if (isInitialized()) projectRows() else null

    /**
     * Replaces the full workspace and establishes its initialization marker in one transaction.
     * @param projects Replacement project snapshots in display order.
     */
    @Transaction
    open suspend fun replace(projects: List<ProjectSnapshotEntity>) {
        deleteProjectRows()
        insertProjectRows(projects)
        markInitialized(WorkspaceInitializationEntity())
    }

    /**
     * Saves the workspace and records the result once for a given operation key.
     * @param projects Replacement project snapshots.
     * @param receipt Operation ID and the original result.
     * @return Earlier receipt when the operation was already committed, otherwise null.
     */
    @Transaction
    open suspend fun replaceOnce(projects: List<ProjectSnapshotEntity>, receipt: OperationReceipt): OperationReceipt? {
        val existing = findReceipt(receipt.id)
        if (existing != null) return existing
        replace(projects)
        insertReceipt(receipt)
        return null
    }

    /**
     * Loads a committed operation by key.
     * @param id Stable operation ID.
     * @return The receipt if the operation already committed.
     */
    @Query("SELECT * FROM workspace_operation_receipts WHERE id = :id")
    abstract suspend fun findReceipt(id: String): OperationReceipt?

    /**
     * Records a successful write in the transaction that applied it.
     * @param receipt Result of the committed operation.
     */
    @Insert
    protected abstract suspend fun insertReceipt(receipt: OperationReceipt)

    /**
     * Checks for the marker that distinguishes an empty workspace from a new installation.
     * @return Whether migration or the first write has completed.
     */
    @Query("SELECT EXISTS(SELECT 1 FROM workspace_initialization WHERE id = 0)")
    protected abstract suspend fun isInitialized(): Boolean

    /**
     * Retrieves the current project rows in display order.
     * @return The persisted projects.
     */
    @Query("SELECT * FROM workspace_projects ORDER BY position, id")
    protected abstract suspend fun projectRows(): List<ProjectSnapshotEntity>

    /** Removes all existing project rows. */
    @Query("DELETE FROM workspace_projects")
    protected abstract suspend fun deleteProjectRows()

    /**
     * Inserts a complete snapshot.
     * @param projects Rows to insert.
     */
    @Insert
    protected abstract suspend fun insertProjectRows(projects: List<ProjectSnapshotEntity>)

    /**
     * Marks a committed selection as initialized.
     * @param marker Initialization row.
     */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    protected abstract suspend fun markInitialized(marker: WorkspaceInitializationEntity)
}

/** Adapts the legacy JSON workspace format to typed Room project rows. */
internal class WorkspaceRoomStore(database: WorkspaceDatabase) {
    private val projects = database.workspaceDao()

    /**
     * Reads the local merge checkpoint and attribution preference.
     * @return Existing sync state, if initialized.
     */
    suspend fun syncState(): WorkspaceSyncEntity? = projects.syncState()

    /**
     * Updates the attribution preference without modifying saved projects.
     * @param state Updated checkpoint and preference.
     */
    suspend fun writeSyncState(state: WorkspaceSyncEntity) = projects.writeSyncState(state)

    /**
     * Atomically applies an account sync result.
     * @param json Serialized project array.
     * @param state New merge checkpoint and attribution preference.
     */
    suspend fun reconcile(json: String, state: WorkspaceSyncEntity) = projects.reconcile(projectRows(json), state)

    /**
     * Reads the current workspace in its original JSON representation.
     * @return The project array, or null if migration has yet to run.
     */
    suspend fun read(): String? = projects.snapshot()?.let { records ->
        buildString {
            append('[')
            records.forEachIndexed { index, project ->
                if (index > 0) append(',')
                append(project.json)
            }
            append(']')
        }
    }

    /**
     * Atomically stores the complete workspace in project order.
     * @param json Serialized array with a stable ID for every project.
     */
    suspend fun write(json: String) {
        projects.replace(projectRows(json))
    }

    /**
     * Persists a workspace and records the operation as complete.
     * @param json Serialized workspace containing the operation's changes.
     * @param receipt Operation key and non-sensitive return value.
     * @return Earlier receipt when the operation was already committed, otherwise null.
     */
    suspend fun writeOnce(json: String, receipt: OperationReceipt): OperationReceipt? =
        projects.replaceOnce(projectRows(json), receipt)

    /**
     * Recovers the result of an already committed operation.
     * @param id Stable operation ID.
     * @return Receipt when the operation has committed.
     */
    suspend fun receipt(id: String): OperationReceipt? = projects.findReceipt(id)

    /**
     * Converts a serialized workspace into project rows.
     * @param json Serialized array with a stable ID for every project.
     * @return Room rows in workspace order.
     */
    private fun projectRows(json: String): List<ProjectSnapshotEntity> {
        val array = JSONArray(json)
        return List(array.length()) { index ->
            val record = array.getJSONObject(index)
            val id = record.getString("id")
            require(id.isNotBlank()) { "A saved project has no ID." }
            ProjectSnapshotEntity(id, index, record.toString())
        }
    }
}
