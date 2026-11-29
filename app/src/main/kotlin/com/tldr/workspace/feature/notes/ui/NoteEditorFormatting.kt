package com.tldr.workspace.feature.notes.ui

import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.OutputTransformation
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.TextUnit
import com.tldr.workspace.feature.notes.markdown.InlineFormat
import com.tldr.workspace.feature.notes.markdown.NoteTextEdit
import com.tldr.workspace.feature.notes.markdown.ParagraphFormat
import com.tldr.workspace.feature.notes.markdown.ReaderKind
import com.tldr.workspace.feature.notes.markdown.displayMarker
import com.tldr.workspace.feature.notes.markdown.inlineMarks
import com.tldr.workspace.feature.notes.markdown.lineBreakOffset
import com.tldr.workspace.feature.notes.markdown.listContinuation
import com.tldr.workspace.feature.notes.markdown.paragraphMarks
import com.tldr.workspace.feature.notes.markdown.readerBlocks

private data class DisplayChange(val start: Int, val end: Int, val text: String)
private data class DisplayStyle(val start: Int, val end: Int, val style: SpanStyle)

internal val noteListInput = InputTransformation {
    if (changes.changeCount != 1 || !changes.getOriginalRange(0).collapsed) return@InputTransformation
    val change = changes.getRange(0)
    if (change.length != 1 || asCharSequence()[change.start] != '\n') return@InputTransformation
    val target = lineBreakOffset(originalText, change.start)
    if (target > change.start) {
        replace(change.start, change.end, "")
        replace(target, target, "\n")
        selection = TextRange(target + 1)
    }
    val next = listContinuation(asCharSequence().toString(), target) ?: return@InputTransformation
    replace(next.start, next.end, next.replacement)
    selection = TextRange(next.start + next.selectionStart)
}

/**
 * Applies formatting changes as one edit and restores the direction of the original selection.
 * @param edits Disjoint changes in source order generated from the current selection.
 */
internal fun TextFieldState.applyNoteFormatting(edits: List<NoteTextEdit>) {
    if (edits.isEmpty()) return
    val first = edits.first()
    val last = edits.last()
    val start = first.start + first.selectionStart
    val end = last.start + last.selectionEnd + edits.dropLast(1).sumOf(NoteTextEdit::changeInLength)
    val reverse = selection.reversed
    edit {
        edits.asReversed().forEach {
            if (asCharSequence().subSequence(it.start, it.end).toString() != it.replacement) {
                replace(it.start, it.end, it.replacement)
            }
        }
        selection = if (reverse) TextRange(end, start) else TextRange(start, end)
    }
}

/**
 * Draws formatted text while the note continues to store its original Markdown and UTF-16 offsets.
 * @param bodySize Base font size used to scale headings.
 * @param accent Theme color used for code and paragraph accents.
 * @return Compose transformation for the editable note surface.
 */
internal fun editorFormatting(bodySize: TextUnit, accent: Color): OutputTransformation = OutputTransformation {
    val source = asCharSequence().toString()
    val styles = mutableListOf<DisplayStyle>()
    val changes = mutableListOf<DisplayChange>()
    val codeStyle = SpanStyle(fontFamily = FontFamily.Monospace, color = accent)
    readerBlocks(source).forEach { block ->
        if (block.kind == ReaderKind.Code) {
            styles.add(DisplayStyle(block.start, block.end, codeStyle))
            return@forEach
        }
        val start = if (block.kind == ReaderKind.Checklist) source.lastIndexOf('\n', block.start - 1) + 1 else block.start
        val region = source.substring(start, block.end)
        paragraphMarks(region).forEach { mark ->
            val style = when (mark.format) {
                ParagraphFormat.Heading -> SpanStyle(fontSize = bodySize * 1.52f, fontWeight = FontWeight.Bold)
                ParagraphFormat.Subheading -> SpanStyle(fontSize = bodySize * 1.22f, fontWeight = FontWeight.SemiBold)
                ParagraphFormat.Quote -> SpanStyle(color = accent, fontStyle = FontStyle.Italic)
                else -> null
            }
            if (style != null) styles.add(DisplayStyle(start + mark.contentStart, start + mark.end, style))
            val marker = displayMarker(mark, region)
            if (marker != region.substring(mark.start, mark.contentStart)) {
                changes.add(DisplayChange(start + mark.start, start + mark.contentStart, marker))
            }
        }
        inlineMarks(region).forEach { mark ->
            val style = when (mark.format) {
                InlineFormat.Bold -> SpanStyle(fontWeight = FontWeight.Bold)
                InlineFormat.Italic -> SpanStyle(fontStyle = FontStyle.Italic)
                InlineFormat.Underline -> SpanStyle(textDecoration = TextDecoration.Underline)
                InlineFormat.Strike -> SpanStyle(textDecoration = TextDecoration.LineThrough)
                InlineFormat.Code -> codeStyle
            }
            changes.add(DisplayChange(start + mark.start, start + mark.contentStart, ""))
            changes.add(DisplayChange(start + mark.contentEnd, start + mark.end, ""))
            styles.add(DisplayStyle(start + mark.contentStart, start + mark.contentEnd, style))
        }
    }
    if (selection.collapsed) {
        val cursor = selection.start
        val pending = InlineFormat.entries.firstOrNull {
            source.startsWith(it.opener, cursor - it.opener.length) && source.startsWith(it.closer, cursor)
        }
        if (pending != null) {
            changes.add(DisplayChange(cursor - pending.opener.length, cursor + pending.closer.length, ""))
        }
    }
    if (changes.isEmpty() && styles.isEmpty()) return@OutputTransformation
    val offsets = IntArray(source.length + 1)
    val applied = changes.sortedWith(compareBy<DisplayChange> { it.start }.thenByDescending { it.end }).filterNonOverlapping()
    var input = 0
    var shift = 0
    applied.forEach { change ->
        while (input <= change.start) {
            offsets[input] = input + shift
            input++
        }
        val boundary = change.start + shift
        while (input < change.end) offsets[input++] = boundary
        shift += change.text.length - (change.end - change.start)
    }
    while (input <= source.length) {
        offsets[input] = input + shift
        input++
    }
    applied.asReversed().forEach { replace(it.start, it.end, it.text) }
    styles.forEach {
        val start = offsets[it.start]
        val end = offsets[it.end]
        if (start < end) addStyle(it.style, start, end)
    }
}

/**
 * Keeps transformations ordered and disjoint if imported Markdown contains intersecting syntax.
 * @return The first nonoverlapping changes in source order.
 */
private fun List<DisplayChange>.filterNonOverlapping(): List<DisplayChange> {
    var end = 0
    return filter { change ->
        if (change.start < end) false
        else {
            end = change.end
            true
        }
    }
}
