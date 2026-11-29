package com.tldr.workspace.feature.notes.markdown

internal data class NoteUndoPatch(val start: Int, val end: Int, val replacement: String) {
    val lengthChange: Int get() = replacement.length - (end - start)
}

/**
 * Finds a safe inverse for a toolbar edit while preserving subsequent writing.
 * @param before Note body before the toolbar edit.
 * @param after Result of the toolbar edit.
 * @param current Current body when Undo is requested.
 * @param wrap Single edit that may have wrapped the selected text in inline formatting.
 * @param format Inline style used for that edit.
 * @return A range replacement preserving other characters, or null if later edits cannot be safely separated.
 */
internal fun undoNoteFormatting(
    before: String, after: String, current: String, wrap: NoteTextEdit?, format: InlineFormat?,
): NoteUndoPatch? {
    val inverse = changedRange(after, before)
    if (current == after) return inverse
    val later = changedRange(after, current)
    if (later.end <= inverse.start) {
        val shift = later.lengthChange
        return inverse.copy(start = inverse.start + shift, end = inverse.end + shift)
    }
    if (later.start >= inverse.end) return inverse
    if (wrap == null || format == null) return null

    val original = before.substring(wrap.start, wrap.end)
    if (wrap.replacement != format.opener + original + format.closer) return null
    val wrappedEnd = wrap.start + wrap.replacement.length
    val contentStart = wrap.start + format.opener.length
    val contentEnd = wrappedEnd - format.closer.length
    if (later.start < contentStart || later.end > contentEnd) return null
    val updatedEnd = wrappedEnd + later.lengthChange
    return NoteUndoPatch(wrap.start, updatedEnd, current.substring(contentStart, updatedEnd - format.closer.length))
}

/**
 * Describes the smallest single replacement between two bodies.
 * @param before The body being edited.
 * @param after The resulting body.
 * @return The differing range in the original body and its replacement.
 */
private fun changedRange(before: String, after: String): NoteUndoPatch {
    val start = before.commonPrefixWith(after).length
    val suffix = before.substring(start).commonSuffixWith(after.substring(start)).length
    return NoteUndoPatch(start, before.length - suffix, after.substring(start, after.length - suffix))
}
