package com.tldr.workspace.feature.notes.markdown

internal data class NoteTextEdit(
    val start: Int, val end: Int, val replacement: String, val selectionStart: Int, val selectionEnd: Int,
) {
    val changeInLength get() = replacement.length - (end - start)
}

/**
 * Applies or removes character formatting across the selected lines.
 * @param source Current note body.
 * @param start First selected offset, or cursor position.
 * @param end Exclusive selected offset.
 * @param format Inline formatting control being toggled.
 * @return Disjoint edits in source order, with updated selection offsets.
 */
internal fun inlineEdits(source: String, start: Int, end: Int, format: InlineFormat): List<NoteTextEdit> {
    val slices = selectedLines(source, start, end).mapNotNull { line ->
        val prefix = paragraphMark(source.substring(line.first, line.last + 1))?.contentStart ?: 0
        val from = maxOf(start, line.first + prefix)
        val to = minOf(end, line.last + 1)
        if (from > to) null
        else if (from == to && start == end) from until to
        else {
            val text = source.substring(from, to)
            val first = text.indexOfFirst { !it.isWhitespace() }
            if (first < 0) null else (from + first)..(from + text.indexOfLast { !it.isWhitespace() })
        }
    }
    val styled = slices.map { range -> matchingMark(source, range.first, range.last + 1, format) }
    val remove = styled.all { it != null }
    return slices.mapIndexed { index, range ->
        val from = range.first
        val to = range.last + 1
        val selected = source.substring(from, to)
        val mark = styled[index]
        when {
            remove && mark != null -> removeInlineStyle(source, from, to, mark)
            mark != null -> NoteTextEdit(from, to, selected, 0, selected.length)
            format == InlineFormat.Code && '`' in selected -> NoteTextEdit(from, to, selected, 0, selected.length)
            else -> {
                val prefix = format.opener
                NoteTextEdit(from, to, prefix + selected + format.closer, prefix.length, prefix.length + selected.length)
            }
        }
    }
}

/**
 * Reports whether the complete selection is inside the given inline style.
 * @param source Current note body.
 * @param start First selected offset.
 * @param end Exclusive selected offset.
 * @param format Style to inspect.
 * @return Whether the selection already carries that style.
 */
internal fun inlineActive(source: String, start: Int, end: Int, format: InlineFormat): Boolean =
    selectedLines(source, start, end).all { line ->
        matchingMark(source, maxOf(start, line.first), minOf(end, line.last + 1), format) != null
    }

/**
 * Finds an existing styled range or the empty pair created for future typing.
 * @param source Current note body.
 * @param start First selected offset.
 * @param end Exclusive selected offset.
 * @param format Style to inspect.
 * @return Source offsets for the containing style, when present.
 */
private fun matchingMark(source: String, start: Int, end: Int, format: InlineFormat): InlineMark? {
    val lineStart = source.lastIndexOf('\n', start - 1) + 1
    val lineEnd = source.indexOf('\n', start).let { if (it < 0) source.length else it }
    val marker = inlineMarks(source.subSequence(lineStart, lineEnd)).firstOrNull {
        it.format == format && ((start >= lineStart + it.contentStart && end <= lineStart + it.contentEnd) ||
            (start == lineStart + it.start && end == lineStart + it.end))
    }
    if (marker != null) return marker.copy(
        start = lineStart + marker.start, contentStart = lineStart + marker.contentStart,
        contentEnd = lineStart + marker.contentEnd, end = lineStart + marker.end,
    )
    val before = start - format.opener.length
    if (start == end && before >= lineStart && source.startsWith(format.opener, before) &&
        source.startsWith(format.closer, end)
    ) return InlineMark(format, before, start, end, end + format.closer.length)
    return null
}

/**
 * Removes formatting from selected characters while retaining it on adjacent text.
 * @param source Current note body.
 * @param start First selected offset.
 * @param end Exclusive selected offset.
 * @param mark Existing formatting that contains the selection.
 * @return Replacement for the affected styled span.
 */
private fun removeInlineStyle(source: String, start: Int, end: Int, mark: InlineMark): NoteTextEdit {
    val content = source.substring(mark.contentStart, mark.contentEnd)
    if (content.isEmpty()) return NoteTextEdit(mark.start, mark.end, "", 0, 0)
    if (start == end) {
        if (start == mark.contentStart) return NoteTextEdit(mark.start, mark.start, "", 0, 0)
        if (start == mark.contentEnd) return NoteTextEdit(mark.end, mark.end, "", 0, 0)
    } else if (start == mark.start || (start == mark.contentStart && end == mark.contentEnd)) {
        return NoteTextEdit(mark.start, mark.end, content, 0, content.length)
    }
    val open = source.substring(mark.start, mark.contentStart)
    val close = source.substring(mark.contentEnd, mark.end)
    val left = if (start > mark.contentStart) open + source.substring(mark.contentStart, start) + close else ""
    val middle = source.substring(start, end)
    val right = if (end < mark.contentEnd) open + source.substring(end, mark.contentEnd) + close else ""
    return NoteTextEdit(mark.start, mark.end, left + middle + right, left.length, left.length + middle.length)
}

/**
 * Gets the paragraph style at the caret or start of the selection.
 * @param source Current note body.
 * @param offset UTF-16 offset in the document.
 * @return Matching line style, or body text.
 */
internal fun paragraphAt(source: String, offset: Int): ParagraphFormat {
    val line = selectedLines(source, offset, offset).single()
    return paragraphMark(source.substring(line.first, line.last + 1))?.format ?: ParagraphFormat.Body
}

/**
 * Applies a paragraph style to all selected lines while preserving the selection.
 * @param source Current note body.
 * @param start First selected offset.
 * @param end Exclusive selected offset.
 * @param format Target paragraph style.
 * @return Edits for the selected lines in source order.
 */
internal fun paragraphEdits(source: String, start: Int, end: Int, format: ParagraphFormat): List<NoteTextEdit> =
    selectedLines(source, start, end).mapIndexed { index, range ->
        val from = range.first
        val to = range.last + 1
        val line = source.substring(from, to)
        val existing = paragraphMark(line)
        val oldPrefix = existing?.contentStart ?: 0
        val newPrefix = when {
            existing?.format == format -> line.take(oldPrefix)
            format == ParagraphFormat.Numbered -> "${index + 1}. "
            else -> format.marker
        }
        val replacement = newPrefix + line.substring(oldPrefix)
        val selectionStart = (start - from - oldPrefix).coerceIn(0, line.length - oldPrefix) + newPrefix.length
        val selectionEnd = (end - from - oldPrefix).coerceIn(0, line.length - oldPrefix) + newPrefix.length
        NoteTextEdit(from, to, replacement, selectionStart, selectionEnd)
    }

/**
 * Returns the source intervals for all lines touched by the selection.
 * @param source Current note body.
 * @param start First selected offset.
 * @param end Exclusive selected offset.
 * @return Line ranges excluding newline separators.
 */
private fun selectedLines(source: String, start: Int, end: Int): List<IntRange> {
    val result = mutableListOf<IntRange>()
    val last = if (end > start && source[end - 1] == '\n') end - 1 else end
    var from = source.lastIndexOf('\n', start - 1) + 1
    do {
        val to = source.indexOf('\n', from).let { if (it < 0) source.length else it }
        result.add(from until to)
        from = to + 1
    } while (from <= last)
    return result
}

/**
 * Continues a list at a newly typed line break or exits the list after an empty item.
 * @param source Document state after the newline was inserted.
 * @param newline Offset of the inserted line break.
 * @return The extra text change and its cursor position, or null for an ordinary line break.
 */
internal fun listContinuation(source: String, newline: Int): NoteTextEdit? {
    val start = source.lastIndexOf('\n', newline - 1) + 1
    val line = source.substring(start, newline)
    val mark = paragraphMark(line) ?: return null
    val prefix = when (mark.format) {
        ParagraphFormat.Bullets, ParagraphFormat.Checklist -> mark.format.marker
        ParagraphFormat.Numbered -> {
            val number = line.substring(mark.start, mark.contentStart).takeWhile(Char::isDigit).toInt()
            if (number >= 999_999_999) return null
            "${number + 1}. "
        }
        else -> return null
    }
    if (readerBlocks(source).any { it.kind == ReaderKind.Code && newline in it.start until it.end }) return null
    val next = newline + 1
    val nextLineEnd = source.indexOf('\n', next).let { if (it < 0) source.length else it }
    if (line.substring(mark.contentStart).isBlank() && source.substring(next, nextLineEnd).isBlank()) {
        return NoteTextEdit(start, nextLineEnd, "", 0, 0)
    }
    val marker = line.take(mark.start) + prefix
    return NoteTextEdit(next, next, marker, marker.length, marker.length)
}

/**
 * Places Enter outside any formatting delimiters that end at the cursor.
 * @param source Document state before the newline was inserted.
 * @param offset Source cursor offset.
 * @return The offset after the closing delimiters, or the original offset when there are none.
 */
internal fun lineBreakOffset(source: CharSequence, offset: Int): Int {
    val from = source.lastIndexOf('\n', offset - 1) + 1
    val to = source.indexOf('\n', offset).let { if (it < 0) source.length else it }
    val marks = inlineMarks(source.subSequence(from, to))
    var cursor = offset - from
    while (true) {
        val mark = marks.firstOrNull { it.contentEnd == cursor } ?: return from + cursor
        cursor = mark.end
    }
}
