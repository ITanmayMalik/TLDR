package com.tldr.workspace.feature.notes.data

import com.tldr.workspace.core.workspace.items
import com.tldr.workspace.core.workspace.objects
import com.tldr.workspace.core.workspace.value
import java.time.Instant
import org.json.JSONObject

/**
 * Restores notes and their highlighted threads from the project snapshot.
 * @return Notes in saved order with their original attribution.
 */
internal fun JSONObject.readNotes(): List<Note> = items("notes").objects().map { note ->
    Note(note.value("id"), note.value("name"), note.value("body"), note.items("comments").objects().map {
        NoteComment(
            id = it.value("id"),
            quote = it.value("quote"),
            start = it.optInt("start", -1),
            message = it.value("name"),
            author = it.value("author").ifBlank { null },
            createdAt = it.value("createdAt").toInstantOrNull(),
            replies = it.optJSONArray("replies")?.objects().orEmpty().map { reply ->
                NoteReply(
                    id = reply.value("id"),
                    message = reply.value("name"),
                    author = reply.value("author").ifBlank { null },
                    createdAt = reply.value("createdAt").toInstantOrNull(),
                )
            },
            resolved = it.optBoolean("resolved"),
            resolvedAt = it.value("resolvedAt").toInstantOrNull(),
            resolvedBy = it.value("resolvedBy").ifBlank { null },
        )
    }, note.value("folder"), note.value("addedBy").ifBlank { null }, note.optBoolean("writerNamed"))
}

private fun String.toInstantOrNull(): Instant? =
    if (isBlank()) null else runCatching { Instant.parse(this) }.getOrNull()
