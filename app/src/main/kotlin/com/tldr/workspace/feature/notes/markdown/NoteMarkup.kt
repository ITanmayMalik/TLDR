package com.tldr.workspace.feature.notes.markdown

internal enum class InlineFormat(val opener: String, val closer: String = opener) {
    Bold("**"), Italic("<em>", "</em>"), Underline("<u>", "</u>"), Strike("~~"), Code("\u0060"),
}

internal enum class ParagraphFormat(val label: String, val marker: String) {
    Body("Body text", ""), Heading("Heading", "# "), Subheading("Subheading", "## "),
    Bullets("Bulleted list", "- "), Numbered("Numbered list", "1. "), Checklist("Checklist", "- [ ] "), Quote("Block quote", "> "),
}

internal data class InlineMark(
    val format: InlineFormat, val start: Int, val contentStart: Int, val contentEnd: Int, val end: Int,
)

internal data class ParagraphMark(
    val format: ParagraphFormat, val start: Int, val contentStart: Int, val end: Int,
)

private val inlinePatterns = mapOf(
    InlineFormat.Code to Regex("""(?<![\\`])`([^`\n]+)`(?!`)"""),
    InlineFormat.Bold to Regex("""(?<!\\)\*\*([^\n]+?)\*\*|(?<![\\\w_])__(?!_)([^\n]+?)__(?![\w_])"""),
    InlineFormat.Italic to Regex("""(?<!\\)<em>([^\n]+?)</em>|(?<![\\\w_])_(?![_\s])([^\n]+?)_(?![\w_])|(?<![\\*])\*(?![*\s])([^\n]+?)(?<!\*)\*(?!\*)"""),
    InlineFormat.Underline to Regex("""(?<!\\)<u>([^\n]+?)</u>"""),
    InlineFormat.Strike to Regex("""(?<![\\~])~~([^\n]+?)~~(?!~)"""),
)
private val paragraphMarker = Regex("""^(#{1,6}(?:[ \t]+|$)|> ?|[-*+] +\[[ xX]](?: +|$)|[-*+] +|[0-9]{1,9}[.)] +)""")
private val unusedInlineMarkers = InlineFormat.entries.flatMap { listOf(it.opener, it.closer) }.distinct()

/**
 * Locates inline formatting without changing the source offsets used by note comments.
 * @param source Source text from a region outside a fenced code block.
 * @return Formatting ranges, excluding markup within inline code.
 */
internal fun inlineMarks(source: CharSequence): List<InlineMark> {
    val marks = inlinePatterns.flatMap { (format, pattern) ->
        pattern.findAll(source).map { match ->
            val content = checkNotNull(match.groups.drop(1).firstOrNull { it != null })
            InlineMark(format, match.range.first, content.range.first, content.range.last + 1, match.range.last + 1)
        }.toList()
    }
    val code = marks.filter { it.format == InlineFormat.Code }
    return marks.filter { mark ->
        mark.format == InlineFormat.Code || code.none {
            mark.start in it.start until it.end || mark.end - 1 in it.start until it.end
        }
    }
}

/**
 * Identifies the formatting marker on one source line.
 * @param line Source text without the line break.
 * @return Marker offsets within the line, or null for body text.
 */
internal fun paragraphMark(line: String): ParagraphMark? {
    val indent = line.takeWhile { it == ' ' }.length
    if (indent > 3) return null
    val marker = paragraphMarker.find(line.substring(indent))?.value ?: return null
    val format = when {
        marker.startsWith("##") -> ParagraphFormat.Subheading
        marker.startsWith('#') -> ParagraphFormat.Heading
        marker.startsWith('>') -> ParagraphFormat.Quote
        marker.first().isDigit() -> ParagraphFormat.Numbered
        '[' in marker -> ParagraphFormat.Checklist
        else -> ParagraphFormat.Bullets
    }
    return ParagraphMark(format, indent, indent + marker.length, line.length)
}

/**
 * Finds formatted paragraphs in a region outside a fenced code block.
 * @param source Source text containing whole lines.
 * @return Paragraph markers relative to the source.
 */
internal fun paragraphMarks(source: String): List<ParagraphMark> {
    var offset = 0
    return source.lineSequence().mapNotNull { line ->
        val mark = paragraphMark(line)?.let {
            it.copy(start = offset + it.start, contentStart = offset + it.contentStart, end = offset + it.end)
        }
        offset += line.length + 1
        mark
    }.toList()
}

/**
 * Supplies display text for a list or quote marker.
 * @param mark Detected paragraph marker.
 * @param source Original text referenced by the marker.
 * @return The visual marker replacing the source prefix.
 */
internal fun displayMarker(mark: ParagraphMark, source: CharSequence): String = when (mark.format) {
    ParagraphFormat.Bullets -> "•  "
    ParagraphFormat.Checklist -> if (source.subSequence(mark.start, mark.contentStart).contains("[ ]")) "☐  " else "☑  "
    ParagraphFormat.Quote -> "│  "
    ParagraphFormat.Numbered -> source.subSequence(mark.start, mark.contentStart).toString()
    else -> ""
}

/**
 * Finds the first meaningful line for a note card and omits its formatting delimiters.
 * @param source Full source Markdown.
 * @return Visible first line, or an empty string when the note has no body text.
 */
internal fun notePreview(source: String): String = source.lineSequence().firstNotNullOfOrNull { line ->
    val body = line.drop(paragraphMark(line)?.contentStart ?: 0)
    val marks = inlineMarks(body).flatMap { listOf(it.start until it.contentStart, it.contentEnd until it.end) }
    val visible = if (marks.isEmpty()) body else buildString {
        var cursor = 0
        marks.sortedBy(IntRange::first).forEach { range ->
            if (cursor <= range.first) append(body, cursor, range.first)
            cursor = maxOf(cursor, range.last + 1)
        }
        append(body, cursor, body.length)
    }
    visible.takeIf(String::isNotBlank)
}.orEmpty()

/**
 * Checks that a new draft has content beyond paragraph and unused character formatting.
 * @param source Draft Markdown.
 * @return Whether the document contains something to save.
 */
internal fun hasNoteContent(source: CharSequence): Boolean = source.lineSequence().any { line ->
    lineHasNoteContent(line)
}

/**
 * Skips empty formatting markers at the start of a line while checking for written text.
 * @param line A line of draft Markdown.
 * @return Whether the line contains text beyond formatting.
 */
private fun lineHasNoteContent(line: String): Boolean {
    var cursor = paragraphMark(line)?.contentStart ?: 0
    while (cursor < line.length) {
        if (line[cursor].isWhitespace()) cursor++
        else {
            val marker = unusedInlineMarkers.firstOrNull { line.startsWith(it, cursor) } ?: return true
            cursor += marker.length
        }
    }
    return false
}
