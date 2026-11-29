package com.tldr.workspace.feature.notes.data

import com.tldr.workspace.core.workspace.items
import com.tldr.workspace.core.workspace.objects
import com.tldr.workspace.core.workspace.value
import org.json.JSONObject

/**
 * Restores notes and their highlighted threads from the project snapshot.
 * @return Notes in saved order with their original attribution.
 */
internal fun JSONObject.readNotes(): List<Note> = items("notes").objects().map { note ->
    Note(note.value("id"), note.value("name"), note.value("body"), note.items("comments").objects().map {
        NoteComment(it.value("id"), it.value("quote"), it.optInt("start", -1), it.value("name"),
            it.optJSONArray("replies")?.objects().orEmpty().map { reply -> reply.value("name") },
            it.optBoolean("resolved"))
    }, note.value("folder"), note.value("addedBy").ifBlank { null }, note.optBoolean("writerNamed"))
}
