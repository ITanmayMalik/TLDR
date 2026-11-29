package com.tldr.workspace.feature.notes.data

internal data class Note(
    val id: String, val title: String, val body: String, val comments: List<NoteComment>, val folderPath: String = "",
    val addedBy: String? = null, val usesWriterName: Boolean = false,
)
internal data class NoteComment(
    val id: String, val quote: String, val start: Int, val message: String,
    val replies: List<String> = emptyList(), val resolved: Boolean = false,
)

internal data class ImportReport(val imported: Int, val failures: List<String>)
