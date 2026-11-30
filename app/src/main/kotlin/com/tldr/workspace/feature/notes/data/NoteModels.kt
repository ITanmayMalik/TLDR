package com.tldr.workspace.feature.notes.data

import java.time.Instant

internal data class Note(
    val id: String, val title: String, val body: String, val comments: List<NoteComment>, val folderPath: String = "",
    val addedBy: String? = null, val usesWriterName: Boolean = false,
)
internal data class NoteReply(
    val id: String, val message: String, val author: String? = null, val createdAt: Instant? = null,
)
internal data class NoteComment(
    val id: String, val quote: String, val start: Int, val message: String,
    val author: String? = null, val createdAt: Instant? = null,
    val replies: List<NoteReply> = emptyList(), val resolved: Boolean = false,
    val resolvedAt: Instant? = null, val resolvedBy: String? = null,
)

internal data class ImportReport(val imported: Int, val failures: List<String>)
