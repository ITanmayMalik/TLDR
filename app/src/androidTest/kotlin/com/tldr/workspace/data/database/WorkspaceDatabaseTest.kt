package com.tldr.workspace.data.database

import android.content.Context
import android.database.SQLException
import androidx.room.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WorkspaceDatabaseTest {
    private lateinit var database: WorkspaceDatabase
    private lateinit var store: WorkspaceRoomStore

    /** Opens an isolated database for each test. */
    @Before
    fun openDatabase() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, WorkspaceDatabase::class.java)
            .setDriver(BundledSQLiteDriver())
            .build()
        store = WorkspaceRoomStore(database)
    }

    /** Closes the test database. */
    @After
    fun closeDatabase() {
        database.close()
    }

    /** Distinguishes a new installation from an initialized empty workspace. */
    @Test
    fun freshAndEmptyWorkspacesRemainDistinct() = runBlocking {
        assertNull(store.read())
        store.write("[]")
        assertEquals("[]", store.read())
    }

    /** Keeps input display order and nested legacy fields when persisting projects. */
    @Test
    fun projectRowsPreserveOrderAndData() = runBlocking {
        store.write("""[{"id":"z","name":"Apollo","notes":[{"text":"Legacy note"}]},{"id":"a","name":"Atlas"}]""")
        val stored = JSONArray(requireNotNull(store.read()))
        assertEquals("z", stored.getJSONObject(0).getString("id"))
        assertEquals("Legacy note", stored.getJSONObject(0).getJSONArray("notes").getJSONObject(0).getString("text"))
        assertEquals("a", stored.getJSONObject(1).getString("id"))

        store.write("""[{"id":"a","name":"Atlas"}]""")
        assertEquals(1, JSONArray(requireNotNull(store.read())).length())
    }

    /** Keeps the committed workspace if an invalid snapshot causes the transaction to fail. */
    @Test
    fun conflictingProjectIdsRollBackTheReplacement() = runBlocking {
        store.write("""[{"id":"original"}]""")
        try {
            store.write("""[{"id":"duplicate"},{"id":"duplicate"}]""")
            fail("Inserting two rows with the same project ID must fail.")
        } catch (_: SQLException) {
            assertEquals("original", JSONArray(requireNotNull(store.read())).getJSONObject(0).getString("id"))
        }
    }

    /** Reads a large project that would exceed a platform cursor window. */
    @Test
    fun readsLargeProjectSnapshots() = runBlocking {
        val content = "a".repeat(3 * 1024 * 1024)
        val snapshot = JSONArray().put(JSONObject().put("id", "notes").put("body", content))
        store.write(snapshot.toString())
        assertEquals(content.length, JSONArray(requireNotNull(store.read())).getJSONObject(0).getString("body").length)
    }

    /** Checks pending operation order, duplicate protection, and acknowledgement. */
    @Test
    fun outboxPreservesOrderAcrossDuplicateEnqueues() = runBlocking {
        val outbox = database.outboxDao()
        val early = OutboxOperationEntity("one", "apollo", "edit", "first", 1)
        val later = OutboxOperationEntity("two", "apollo", "edit", "second", 2)
        outbox.enqueue(later)
        outbox.enqueue(early)
        outbox.enqueue(early.copy(payload = "duplicate"))
        assertEquals(listOf(early, later), outbox.pending(20))

        outbox.acknowledge(early.id)
        assertEquals(listOf(later), outbox.pending(20))
    }

    /** Reuses the original receipt and ignores a duplicate operation's proposed snapshot. */
    @Test
    fun completedKeyCannotRewriteNewerWorkspace() = runBlocking {
        val receipt = OperationReceipt("operation", "original-result")
        assertNull(store.writeOnce("""[{"id":"first"}]""", receipt))
        store.write("""[{"id":"newer"}]""")
        assertEquals(receipt, store.writeOnce("""[{"id":"duplicate"}]""", receipt.copy(result = "new-result")))
        assertEquals(receipt, store.receipt(receipt.id))
        assertEquals("newer", JSONArray(requireNotNull(store.read())).getJSONObject(0).getString("id"))
    }

    /** Keeps a key eligible for retry when writing its snapshot fails. */
    @Test
    fun failedWriteDoesNotConsumeOperationKey() = runBlocking {
        val receipt = OperationReceipt("retry", "")
        store.write("""[{"id":"original"}]""")
        try {
            store.writeOnce("""[{"id":"duplicate"},{"id":"duplicate"}]""", receipt)
            fail("The duplicate project ID must fail the write.")
        } catch (_: SQLException) {
            assertNull(store.receipt(receipt.id))
            assertEquals("original", JSONArray(requireNotNull(store.read())).getJSONObject(0).getString("id"))
        }
        assertNull(store.writeOnce("""[{"id":"retried"}]""", receipt))
        assertEquals(receipt, store.receipt(receipt.id))
    }
}
