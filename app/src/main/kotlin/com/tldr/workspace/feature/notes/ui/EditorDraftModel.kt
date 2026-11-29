package com.tldr.workspace.feature.notes.ui

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.TextRange
import androidx.lifecycle.ViewModel
import com.tldr.workspace.feature.notes.data.Note
import com.tldr.workspace.feature.notes.markdown.InlineFormat
import com.tldr.workspace.feature.notes.markdown.NoteTextEdit
import com.tldr.workspace.feature.notes.markdown.undoNoteFormatting

internal sealed class NoteUndo(val message: String) {
    class Formatting(
        val before: String, val after: String, val selection: TextRange,
        val wrap: NoteTextEdit?, val format: InlineFormat?,
    ) : NoteUndo("Formatting updated")

    class Folder(val previous: String) : NoteUndo("Folder changed")
}

internal class EditorDraftModel : ViewModel() {
    internal val drafts = mutableMapOf<Pair<String, String?>, EditorDraft>()
}

internal class EditorDraft(note: Note?, initialFolder: String) {
    private val originalBody = note?.body.orEmpty()
    private val originalFolder = note?.folderPath ?: initialFolder
    val body = TextFieldState(originalBody)
    val folder = TextFieldState(originalFolder)
    var pendingUndo by mutableStateOf<NoteUndo?>(null)
        private set

    /**
     * Checks for local edits relative to when this draft was opened.
     * @return Whether the current document or location has changed.
     */
    fun hasChanges(): Boolean = !body.text.contentEquals(originalBody) || !folder.text.contentEquals(originalFolder)

    /**
     * Applies toolbar edits and remembers the inverse when the body actually changes.
     * @param edits Source range replacements supplied by the formatting engine.
     * @param format Inline style, if the changes came from an inline control.
     */
    fun format(edits: List<NoteTextEdit>, format: InlineFormat? = null) {
        val before = body.text.toString()
        val selection = body.selection
        body.applyNoteFormatting(edits)
        val after = body.text.toString()
        if (before != after) pendingUndo = NoteUndo.Formatting(before, after, selection, edits.singleOrNull(), format)
    }

    /**
     * Applies a folder change and keeps the previous folder available for Undo.
     * @param path Destination entered in the folder picker.
     */
    fun moveTo(path: String) {
        val previous = folder.text.toString()
        if (previous == path) return
        folder.setTextAndPlaceCursorAtEnd(path)
        pendingUndo = NoteUndo.Folder(previous)
    }

    /**
     * Reverts the current banner's change without overwriting later typing.
     * @param change Action associated with the displayed banner.
     * @return Whether the change could be reversed.
     */
    fun undo(change: NoteUndo): Boolean {
        if (change !== pendingUndo) return false
        return when (change) {
            is NoteUndo.Folder -> {
                folder.setTextAndPlaceCursorAtEnd(change.previous)
                true
            }
            is NoteUndo.Formatting -> {
                val current = body.text.toString()
                val patch = undoNoteFormatting(change.before, change.after, current, change.wrap, change.format) ?: return false
                body.edit {
                    replace(patch.start, patch.end, patch.replacement)
                    if (current == change.after) selection = change.selection
                }
                true
            }
        }
    }

    /**
     * Expires the specified banner if it still belongs to the current action.
     * @param change Action associated with the dismissed banner.
     */
    fun clearUndo(change: NoteUndo) {
        if (change === pendingUndo) pendingUndo = null
    }
}
