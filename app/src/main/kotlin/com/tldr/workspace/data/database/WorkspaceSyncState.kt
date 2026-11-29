package com.tldr.workspace.data.database

import androidx.room.Entity
import androidx.room.PrimaryKey

/** Stores the common ancestor and account preference alongside the offline workspace. */
@Entity(tableName = "workspace_sync_state")
internal data class WorkspaceSyncEntity(
    @PrimaryKey val id: Int = 0,
    val displayName: String,
    val remoteRevision: String?,
    val remoteDocument: String?,
    val conflicts: Int,
)
