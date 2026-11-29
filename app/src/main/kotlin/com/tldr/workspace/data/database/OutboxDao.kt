package com.tldr.workspace.data.database

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query

/** A pending remote request with its idempotency identifier and original payload. */
@Entity(tableName = "sync_outbox", indices = [Index(value = ["enqueuedAt", "id"])])
internal data class OutboxOperationEntity(
    @PrimaryKey val id: String,
    val projectId: String,
    val kind: String,
    val payload: String,
    val enqueuedAt: Long,
)

@Dao
internal interface OutboxDao {
    /**
     * Queues an operation once for its idempotency identifier.
     * @param operation Remote request and retry metadata.
     */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun enqueue(operation: OutboxOperationEntity)

    /**
     * Returns a batch of pending operations in enqueue order.
     * @param limit Maximum number of operations to return.
     * @return Pending work ordered by time and stable ID.
     */
    @Query("SELECT * FROM sync_outbox ORDER BY enqueuedAt, id LIMIT :limit")
    suspend fun pending(limit: Int): List<OutboxOperationEntity>

    /**
     * Removes a successfully acknowledged operation.
     * @param id Stable operation identifier.
     */
    @Query("DELETE FROM sync_outbox WHERE id = :id")
    suspend fun acknowledge(id: String)
}
