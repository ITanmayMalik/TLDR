package com.tldr.workspace.feature.notes.markdown

internal class NoteFormattingAnchors private constructor(
    private val before: SourceCharacters,
    private val after: SourceCharacters,
) {
    /**
     * Finds the same selected characters after a formatting-only edit.
     * @param start Inclusive source offset before the edit.
     * @param end Exclusive source offset before the edit.
     * @return The new source range, including any formatting inside it.
     */
    fun remap(start: Int, end: Int): IntRange? {
        val first = before.indexAtOrAfter(start)
        val last = before.indexAtOrAfter(end) - 1
        if (first > last) return null
        return after.offsetAt(first)..after.offsetAt(last)
    }

    companion object {
        /**
         * Builds an offset map only when the edit preserves every visible source character.
         * @param before Document before the edit.
         * @param after Document after the edit.
         * @return A mapping for formatting changes, or null for a text edit.
         */
        fun between(before: String, after: String): NoteFormattingAnchors? {
            val original = sourceCharacters(before)
            val updated = sourceCharacters(after)
            return if (original.text == updated.text) NoteFormattingAnchors(original, updated) else null
        }
    }
}

private class SourceCharacters(val text: String, private val offsets: IntArray? = null) {
    /**
     * Finds a visible character's source offset.
     * @param index Character index in the unformatted content.
     * @return Source offset for that character.
     */
    fun offsetAt(index: Int): Int = offsets?.get(index) ?: index

    /**
     * Finds the first visible character at or after a source boundary.
     * @param offset Source position.
     * @return Index of the corresponding visible boundary.
     */
    fun indexAtOrAfter(offset: Int): Int {
        val result = offsets?.binarySearch(offset) ?: offset
        return if (result < 0) -result - 1 else result
    }
}

/**
 * Collects the document characters used for comparing formatting-only edits.
 * @param source Raw Markdown, including any escaped or fenced text.
 * @return Comparable characters and their source offsets.
 */
private fun sourceCharacters(source: String): SourceCharacters {
    val syntax = mutableListOf<IntRange>()
    readerBlocks(source).forEach { block ->
        if (block.kind == ReaderKind.Code) return@forEach
        val start = if (block.kind == ReaderKind.Checklist) source.lastIndexOf('\n', block.start - 1) + 1 else block.start
        val region = source.substring(start, block.end)
        paragraphMarks(region).forEach { syntax.add((start + it.start) until (start + it.contentStart)) }
        inlineMarks(region).forEach {
            syntax.add((start + it.start) until (start + it.contentStart))
            syntax.add((start + it.contentEnd) until (start + it.end))
        }
    }
    if (syntax.isEmpty()) return SourceCharacters(source)
    val visible = StringBuilder(source.length)
    val offsets = IntArray(source.length)
    var raw = 0
    syntax.sortedBy(IntRange::first).forEach { hidden ->
        while (raw < hidden.first) {
            offsets[visible.length] = raw
            visible.append(source[raw++])
        }
        raw = maxOf(raw, hidden.last + 1)
    }
    while (raw < source.length) {
        offsets[visible.length] = raw
        visible.append(source[raw++])
    }
    return SourceCharacters(visible.toString(), offsets.copyOf(visible.length))
}
