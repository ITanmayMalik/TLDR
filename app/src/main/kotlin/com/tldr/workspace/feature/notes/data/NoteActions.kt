package com.tldr.workspace.feature.notes.data

import com.tldr.workspace.core.workspace.Transaction
import com.tldr.workspace.core.workspace.items
import com.tldr.workspace.core.workspace.removeItem
import com.tldr.workspace.core.workspace.value

/**
 * Tests whether a stored path belongs to the selected folder or one of its descendants.
 * @param folder Non-root project folder.
 * @return Whether this path is inside the requested folder.
 */
internal fun String.isInNoteFolder(folder: String): Boolean =
    folder.isNotBlank() && (this == folder || startsWith("$folder/"))

/**
 * Deletes a note and its attached comment threads.
 * @param projectId Owning project.
 * @param noteId Note ID.
 */
internal fun Transaction.deleteNote(projectId: String, noteId: String) {
    project(projectId).items("notes").removeItem(noteId)
}

/**
 * Removes a folder after checking that its contents still match what was shown at confirmation.
 * @param projectId Owning project.
 * @param folder Folder and nested folders to remove.
 * @param expectedNoteIds Note IDs counted in the confirmation.
 */
internal fun Transaction.deleteNoteFolder(projectId: String, folder: String, expectedNoteIds: Set<String>) {
    require(folder.isNotBlank() && expectedNoteIds.isNotEmpty())
    val notes = project(projectId).items("notes")
    val folderNotes = (0 until notes.length()).filter { notes.optJSONObject(it).value("folder").isInNoteFolder(folder) }
    require(folderNotes.map { notes.optJSONObject(it).value("id") }.toSet() == expectedNoteIds) {
        "This folder's contents changed. Check them and confirm again."
    }
    folderNotes.asReversed().forEach { notes.remove(it) }
}
