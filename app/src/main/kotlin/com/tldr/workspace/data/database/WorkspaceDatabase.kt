package com.tldr.workspace.data.database

import android.content.Context
import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.driver.bundled.BundledSQLiteDriver

/** Holds the offline workspace, operation receipts, and the last synced account revision. */
@Database(
    entities = [ProjectSnapshotEntity::class, WorkspaceInitializationEntity::class, OutboxOperationEntity::class,
        OperationReceipt::class, WorkspaceSyncEntity::class],
    version = 3,
    autoMigrations = [AutoMigration(from = 1, to = 2), AutoMigration(from = 2, to = 3)],
    exportSchema = true,
)
internal abstract class WorkspaceDatabase : RoomDatabase() {
    /**
     * Opens the workspace snapshot transaction interface.
     * @return DAO for the cached workspace.
     */
    abstract fun workspaceDao(): WorkspaceDao

    /**
     * Opens the ordered operation queue interface.
     * @return DAO for pending remote operations.
     */
    abstract fun outboxDao(): OutboxDao

    companion object {
        /**
         * Creates a database instance for app-private workspace storage.
         * @param context Android context used to locate the database.
         * @param name Account-specific database filename.
         * @return The workspace database.
         */
        fun open(context: Context, name: String): WorkspaceDatabase =
            Room.databaseBuilder(context.applicationContext, WorkspaceDatabase::class.java, name)
                .setDriver(BundledSQLiteDriver())
                .build()
    }
}
