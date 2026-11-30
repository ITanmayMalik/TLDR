package com.tldr.workspace.feature.notes.data

import com.tldr.workspace.core.workspace.Transaction
import com.tldr.workspace.feature.projects.data.createProject
import java.time.Instant
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

internal class WrittenNoteTest {
    private val projects = JSONArray()
    private val transaction = Transaction(projects)
    private val projectId = transaction.createProject("Research")

    /** Confirms a written note gets its saved name and attribution without entering either field. */
    @Test
    fun createsNoteNamedForWriter() {
        val id = transaction.saveWrittenNote(projectId, null, "First line\nSecond line", "Field notes", "Tanmay")
        val note = projects.getJSONObject(0).readNotes().single()
        assertEquals(id, note.id)
        assertEquals("Tanmay", note.title)
        assertEquals("Tanmay", note.addedBy)
        assertEquals("First line\nSecond line", note.body)
        assertEquals("Field notes", note.folderPath)
        assertTrue(note.usesWriterName)
    }

    /** Confirms editing from the body preserves existing titles, original authors, and comments. */
    @Test
    fun retainsExistingNoteMetadataAndAnchors() {
        val id = transaction.saveNote(projectId, null, "Imported plan", "Review this", addedBy = "Alex")
        transaction.comment(projectId, id, "Review this", 0, 6, "Remember this")
        transaction.saveWrittenNote(projectId, id, "Please review this. Review", "", "Tanmay")
        val note = projects.getJSONObject(0).readNotes().single()
        assertEquals("Imported plan", note.title)
        assertEquals("Alex", note.addedBy)
        assertFalse(note.usesWriterName)
        assertEquals("Review", note.comments.single().quote)
        assertEquals(20, note.comments.single().start)
    }

    /** Keeps a comment on its original occurrence when formatting adds delimiters to the quote. */
    @Test
    fun retainsRepeatedSelectionAfterFormatting() {
        val source = "same phrase and same phrase"
        val id = transaction.saveNote(projectId, null, "Draft", source, addedBy = "Alex")
        transaction.comment(projectId, id, source, 0, 11, "First occurrence")
        val formatted = "# same **phrase** and same phrase"
        transaction.saveWrittenNote(projectId, id, formatted, "", "Tanmay")
        val thread = projects.getJSONObject(0).readNotes().single().comments.single()
        assertEquals(2, thread.start)
        assertEquals("same **phrase", thread.quote)
    }

    /** Confirms opening a blank document cannot create an empty note. */
    @Test
    fun rejectsBlankNewNotes() {
        assertThrows(IllegalArgumentException::class.java) {
            transaction.saveWrittenNote(projectId, null, " \n ", "", "Tanmay")
        }
        assertTrue(projects.getJSONObject(0).readNotes().isEmpty())
    }

    /** Preserves comment/reply authors, timestamps, and resolved metadata across reads. */
    @Test
    fun retainsCommentAndReplyAttributionAndResolution() {
        val commentTime = Instant.parse("2026-11-29T12:00:00Z")
        val replyTime = Instant.parse("2026-11-29T12:05:00Z")
        val resolvedTime = Instant.parse("2026-11-29T12:10:00Z")
        val id = transaction.saveNote(projectId, null, "Spec", "Check this line", addedBy = "Alex")
        transaction.comment(projectId, id, "Check this line", 0, 5, "Needs review", author = "Tanmay", createdAt = commentTime)
        val commentId = projects.getJSONObject(0).readNotes().single().comments.single().id
        transaction.replyToComment(projectId, id, commentId, "Updated it", author = "Alex", createdAt = replyTime)
        transaction.setCommentResolved(projectId, id, commentId, true, resolvedBy = "Tanmay", resolvedAt = resolvedTime)

        val comment = projects.getJSONObject(0).readNotes().single().comments.single()
        assertEquals("Tanmay", comment.author)
        assertEquals(commentTime, comment.createdAt)
        assertEquals("Updated it", comment.replies.single().message)
        assertEquals("Alex", comment.replies.single().author)
        assertEquals(replyTime, comment.replies.single().createdAt)
        assertTrue(comment.resolved)
        assertEquals("Tanmay", comment.resolvedBy)
        assertEquals(resolvedTime, comment.resolvedAt)
    }
}
