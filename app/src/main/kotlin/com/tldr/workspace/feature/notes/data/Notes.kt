package com.tldr.workspace.feature.notes.data

import com.tldr.workspace.core.workspace.item
import com.tldr.workspace.core.workspace.items
import com.tldr.workspace.core.workspace.objects
import com.tldr.workspace.feature.notes.markdown.NoteFormattingAnchors
import java.time.Instant
import org.json.JSONObject

/**
 * Creates or edits a note and updates its comment anchors.
 *
 * @param existing Note to edit, or null to create one.
 * @param title Display title of the note.
 * @param body Plain text of the note.
 * @return The new or updated note.
 */
internal fun JSONObject.writeNote(existing: JSONObject?, title: String, body: String): JSONObject {
    val note = existing ?: item(title.trim())
    note.put("name", title.trim()).editBody(body)
    if (existing == null) items("notes").put(note)
    return note
}

/**
 * Adds a comment anchored to selected note text.
 *
 * @param body Note text used to validate the selected range.
 * @param start Inclusive UTF-16 index of the selection.
 * @param end Exclusive UTF-16 index of the selection.
 * @param message Comment written for the selected passage.
 */
internal fun JSONObject.addComment(
    body: String, start: Int, end: Int, message: String,
    author: String? = null, createdAt: Instant = Instant.now(),
) {
    require(start >= 0 && end > start && end <= body.length)
    val entry = item(message.trim())
        .put("quote", body.substring(start, end))
        .put("start", start)
        .put("createdAt", createdAt.toString())
    author?.trim()?.takeIf { it.isNotEmpty() }?.let { entry.put("author", it) }
    items("comments").put(entry)
}

/**
 * Adds an imported document as a project note.
 *
 * @param document Extracted source title and text.
 * @param addedBy Display name of the person who imported it.
 */
internal fun JSONObject.addDocument(document: NoteImport.Document, addedBy: String? = null) {
    val note = item(document.title).put("body", document.body)
    note.setNoteAuthor(addedBy)
    items("notes").put(note)
}

/**
 * Attaches a known creator to a new note record.
 * @param addedBy Creator's display name, if known.
 */
internal fun JSONObject.setNoteAuthor(addedBy: String?) {
    addedBy?.trim()?.takeIf { it.isNotEmpty() }?.let { put("addedBy", it) }
}

/**
 * Updates note text and retains comment anchors when their selected text has one clear match.
 *
 * @param body The replacement note text.
 */
internal fun JSONObject.editBody(body: String) {
    val old = optString("body")
    if (old == body) return
    val prefix = old.commonPrefixWith(body).length
    val suffix = old.substring(prefix).commonSuffixWith(body.substring(prefix)).length
    val formatting by lazy { NoteFormattingAnchors.between(old, body) }
    for (comment in items("comments").objects()) {
        val quote = comment.optString("quote")
        val start = comment.optInt("start", -1)
        if (start < 0 || quote.isEmpty()) continue
        val shifted = when {
            start + quote.length <= prefix -> start
            start >= old.length - suffix -> start + body.length - old.length
            else -> -1
        }
        if (shifted >= 0 && body.startsWith(quote, shifted)) {
            comment.put("start", shifted)
            continue
        }
        val reformatted = if (old.startsWith(quote, start)) formatting?.remap(start, start + quote.length) else null
        if (reformatted != null) {
            comment.put("start", reformatted.first).put("quote", body.substring(reformatted))
            continue
        }
        val match = body.indexOf(quote)
        val unique = match >= 0 && body.indexOf(quote, match + 1) < 0
        comment.put("start", if (unique) match else -1)
    }
    put("body", body)
}
