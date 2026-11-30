package com.tldr.workspace.feature.notes.data

import com.tldr.workspace.core.workspace.Transaction
import com.tldr.workspace.core.workspace.item
import com.tldr.workspace.core.workspace.items
import com.tldr.workspace.core.workspace.objects
import com.tldr.workspace.core.workspace.requireItem
import com.tldr.workspace.core.workspace.value
import java.time.Instant
import org.json.JSONObject

/**
 * Saves a note and updates comment anchors.
 * @param projectId Owning project ID.
 * @param noteId Existing note ID, or null for a new note.
 * @param title Note title.
 * @param body Note text.
 * @param folderPath Folder path to save, or null to retain the existing folder.
 * @param addedBy Creator's display name when adding a new note.
 * @return Stable note ID.
 */
internal fun Transaction.saveNote(
    projectId: String, noteId: String?, title: String, body: String, folderPath: String? = null, addedBy: String? = null,
): String {
    val project = project(projectId)
    val note = noteId?.let { project.items("notes").requireItem(it) }
    val saved = project.writeNote(note, title, body)
    if (note == null) saved.setNoteAuthor(addedBy)
    if (folderPath != null) saved.writeFolderPath(folderPath)
    return saved.value("id")
}

/**
 * Saves the body of a written note, automatically naming new notes after their writer.
 * @param projectId Owning project ID.
 * @param noteId Existing note ID, or null to start a note.
 * @param body Full document body.
 * @param folderPath Destination folder, or an empty string for the project root.
 * @param writerName Resolved name of the signed-in writer.
 * @return Stable note ID.
 */
internal fun Transaction.saveWrittenNote(
    projectId: String, noteId: String?, body: String, folderPath: String, writerName: String,
): String {
    if (noteId != null) {
        val note = project(projectId).items("notes").requireItem(noteId)
        note.editBody(body)
        note.writeFolderPath(folderPath)
        return noteId
    }
    require(body.isNotBlank()) { "Write something before saving the note." }
    require(writerName.isNotBlank()) { "The writer is unavailable." }
    val id = saveNote(projectId, null, writerName, body, folderPath, addedBy = writerName)
    project(projectId).items("notes").requireItem(id).put("writerNamed", true)
    return id
}

/**
 * Normalizes a folder path using the same rules for new and existing notes.
 * @param path Folder path selected in the editor, or blank for the project root.
 */
private fun JSONObject.writeFolderPath(path: String) {
    put("folder", path.split('/').map(String::trim)
        .filter { it.isNotEmpty() && it != "." && it != ".." }.joinToString("/"))
}

/**
 * Saves comments against the text the reader selected.
 * @param projectId Owning project ID.
 * @param noteId Note ID.
 * @param body Note body at selection time.
 * @param start Inclusive UTF-16 offset.
 * @param end Exclusive UTF-16 offset.
 * @param message Comment body.
 */
internal fun Transaction.comment(
    projectId: String, noteId: String, body: String, start: Int, end: Int, message: String,
    author: String? = null, createdAt: Instant = Instant.now(),
) {
    val note = project(projectId).items("notes").requireItem(noteId)
    require(note.value("body") == body) { "The note changed. Select the passage again." }
    note.addComment(body, start, end, message, author, createdAt)
}

/**
 * Adds a reply to a note comment.
 * @param projectId Owning project ID.
 * @param noteId Owning note ID.
 * @param commentId Thread ID.
 * @param message Reply text.
 * @param author Display name of the person replying.
 * @param createdAt Timestamp when the reply was created.
 */
internal fun Transaction.replyToComment(
    projectId: String, noteId: String, commentId: String, message: String,
    author: String? = null, createdAt: Instant = Instant.now(),
) {
    val reply = item(message.trim()).put("createdAt", createdAt.toString())
    author?.trim()?.takeIf { it.isNotEmpty() }?.let { reply.put("author", it) }
    project(projectId).items("notes").requireItem(noteId).items("comments")
        .requireItem(commentId).items("replies").put(reply)
}

/**
 * Resolves or reopens a note comment thread.
 * @param projectId Owning project ID.
 * @param noteId Owning note ID.
 * @param commentId Thread ID.
 * @param resolved New resolution state.
 * @param resolvedBy Display name of the person resolving or reopening the thread.
 * @param resolvedAt Timestamp when the thread was resolved.
 */
internal fun Transaction.setCommentResolved(
    projectId: String, noteId: String, commentId: String, resolved: Boolean,
    resolvedBy: String? = null, resolvedAt: Instant = Instant.now(),
) {
    val comment = project(projectId).items("notes").requireItem(noteId).items("comments").requireItem(commentId)
    comment.put("resolved", resolved)
    if (resolved) {
        comment.put("resolvedAt", resolvedAt.toString())
        val actor = resolvedBy?.trim()?.takeIf { it.isNotEmpty() }
        if (actor != null) comment.put("resolvedBy", actor) else comment.remove("resolvedBy")
    } else {
        comment.remove("resolvedAt")
        comment.remove("resolvedBy")
    }
}

/**
 * Toggles a Markdown checkbox without moving existing highlighted ranges.
 * @param projectId Owning project ID.
 * @param noteId Note ID.
 * @param body Text shown by the reader at tap time.
 * @param offset UTF-16 offset of the checkbox marker between brackets.
 */
internal fun Transaction.toggleChecklist(projectId: String, noteId: String, body: String, offset: Int) {
    val note = project(projectId).items("notes").requireItem(noteId)
    require(note.value("body") == body) { "The note changed. Open it again to update the checklist." }
    require(offset in 1 until body.lastIndex && body[offset - 1] == '[' && body[offset + 1] == ']')
    require(body[offset] in charArrayOf(' ', 'x', 'X'))
    val updated = body.replaceRange(offset, offset + 1, if (body[offset] == ' ') "x" else " ")
    note.items("comments").objects().forEach { comment ->
        val start = comment.optInt("start", -1)
        val quote = comment.value("quote")
        if (start >= 0 && offset in start until start + quote.length && body.startsWith(quote, start)) {
            comment.put("quote", updated.substring(start, start + quote.length))
        }
    }
    note.put("body", updated)
}

/**
 * Adds extracted documents to a project.
 * @param projectId Import destination.
 * @param documents Successfully extracted documents.
 * @param addedBy Display name of the person importing the notes.
 */
internal fun Transaction.importNotes(projectId: String, documents: List<NoteImport.Document>, addedBy: String? = null) {
    val project = project(projectId)
    documents.forEach { project.addDocument(it, addedBy) }
}
