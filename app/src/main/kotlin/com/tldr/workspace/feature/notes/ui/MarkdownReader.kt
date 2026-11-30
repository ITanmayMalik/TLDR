package com.tldr.workspace.feature.notes.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.text.Spannable
import android.text.SpannableString
import android.text.style.BackgroundColorSpan
import android.text.style.ForegroundColorSpan
import android.text.style.QuoteSpan
import android.text.style.RelativeSizeSpan
import android.text.style.ReplacementSpan
import android.text.style.StyleSpan
import android.text.style.StrikethroughSpan
import android.text.style.TypefaceSpan
import android.text.style.UnderlineSpan
import android.view.ActionMode
import android.view.Menu
import android.view.MenuItem
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.widget.TextView
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.tldr.workspace.core.design.accessibleLabel
import com.tldr.workspace.feature.notes.data.Note
import com.tldr.workspace.feature.notes.data.NoteComment
import com.tldr.workspace.feature.notes.data.toggleChecklist
import com.tldr.workspace.feature.notes.markdown.InlineFormat
import com.tldr.workspace.feature.notes.markdown.ParagraphFormat
import com.tldr.workspace.feature.notes.markdown.ReaderBlock
import com.tldr.workspace.feature.notes.markdown.ReaderKind
import com.tldr.workspace.feature.notes.markdown.displayMarker
import com.tldr.workspace.feature.notes.markdown.inlineMarks
import com.tldr.workspace.feature.notes.markdown.paragraphMarks
import kotlin.math.ceil

private val sourceToken = Regex(
    """(?m)//[^\n]*|#[^\n]*|"(?:\\.|[^"\\\n])*"|'(?:\\.|[^'\\\n])*'|\b(?:class|data|def|else|export|false|for|fun|if|import|let|new|null|return|true|val|var|while)\b|\b\d+(?:\.\d+)?\b""",
)

private data class ReaderColors(
    val text: Int,
    val quote: Int,
    val highlight: Int,
    val resolved: Int,
    val syntax: Int,
    val syntaxString: Int,
)

/**
 * Renders a Markdown region as flowing text, scrollable code, or a checklist row.
 * @param block Reader region with source offsets.
 * @param note Source note and its anchored threads.
 * @param comment Receives an exact selected range.
 * @param openThread Opens a saved highlight thread.
 * @param toggleChecklist Updates the targeted checkbox character.
 */
@Composable
internal fun NoteReaderBlock(
    block: ReaderBlock,
    note: Note,
    comment: (TextRange) -> Unit,
    openThread: (String) -> Unit,
    toggleChecklist: (Int) -> Unit,
) {
    val isDark = MaterialTheme.colorScheme.surface.luminance() < .45f
    val colors = ReaderColors(
        text = MaterialTheme.colorScheme.onSurface.toArgb(),
        quote = MaterialTheme.colorScheme.onSurfaceVariant.toArgb(),
        highlight = if (isDark) 0xff5d4116.toInt() else 0xffffdc88.toInt(),
        resolved = MaterialTheme.colorScheme.surfaceContainerHigh.toArgb(),
        syntax = (if (isDark) Color(0xffd8b3ff) else Color(0xff634582)).toArgb(),
        syntaxString = (if (isDark) Color(0xffbcd98f) else Color(0xff416211)).toArgb(),
    )
    val range = block.start until block.end
    val hits = remember(note.body, note.comments, block) {
        note.comments.filter { !it.resolved && anchorIsCurrent(it, note.body) && it.start < block.end && it.start + it.quote.length > block.start }
    }
    val rendered = remember(note.body, hits, block, colors) {
        markdownSpans(note.body.substring(block.start, block.end), block, hits, colors)
    }
    val selection by rememberUpdatedState(comment)
    val open by rememberUpdatedState(openThread)
    val touch: (Int) -> String? = { offset ->
        val source = block.start + offset
        if (source in range) hits.firstOrNull { source in it.start until it.start + it.quote.length }?.id else null
    }
    val native: @Composable (Modifier) -> Unit = { modifier ->
        AndroidView(
            modifier = modifier,
            factory = { context -> SelectableNoteView(context) },
            update = { view ->
                view.updateContent(rendered, colors.text, block.kind == ReaderKind.Code)
                view.onComment = { start, end -> selection(TextRange(block.start + start, block.start + end)) }
                view.threadAt = touch
                view.onThread = { open(it) }
            },
        )
    }
    when (block.kind) {
        ReaderKind.Text -> native(Modifier.fillMaxWidth())
        ReaderKind.Code -> Surface(
            modifier = Modifier.fillMaxWidth(),
            color = MaterialTheme.colorScheme.surfaceContainer,
            shape = MaterialTheme.shapes.medium,
        ) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (block.language.isNotEmpty()) Text(block.language, style = MaterialTheme.typography.labelSmall)
                Box(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                    native(Modifier)
                }
            }
        }
        ReaderKind.Checklist -> Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(
                checked = block.checked, onCheckedChange = { toggleChecklist(block.checkbox) },
                modifier = Modifier.accessibleLabel(note.body.substring(block.start, block.end)),
            )
            native(Modifier.weight(1f))
        }
    }
}

/**
 * Validates a persisted quote before drawing or activating it.
 * @param comment Stored comment.
 * @param body Current note source.
 * @return Whether the quote is still anchored at its saved range.
 */
private fun anchorIsCurrent(comment: NoteComment, body: String): Boolean =
    comment.start >= 0 && comment.quote.isNotEmpty() && body.startsWith(comment.quote, comment.start)

/**
 * Formats one region without altering its characters or selection offsets.
 * @param source Original characters within this region.
 * @param block Region type and location.
 * @param comments Comments overlapping the region.
 * @param colors Theme-aware reader colors.
 * @return Styled native text.
 */
private fun markdownSpans(source: String, block: ReaderBlock, comments: List<NoteComment>, colors: ReaderColors): SpannableString {
    val result = SpannableString(source)
    val style: (Any, Int, Int) -> Unit = { span, from, to ->
        if (from < to) result.setSpan(span, from, to, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
    }
    if (block.kind == ReaderKind.Code) {
        sourceToken.findAll(source).forEach { token ->
            val tint = when (token.value.first()) {
                '/', '#' -> colors.quote
                '"', '\'' -> colors.syntaxString
                else -> colors.syntax
            }
            style(ForegroundColorSpan(tint), token.range.first, token.range.last + 1)
        }
    } else {
        if (block.kind == ReaderKind.Text) paragraphMarks(source).forEach { mark ->
            val from = mark.contentStart
            when (mark.format) {
                ParagraphFormat.Heading, ParagraphFormat.Subheading -> {
                    style(MarkupDisplay(), mark.start, from)
                    style(RelativeSizeSpan(if (mark.format == ParagraphFormat.Heading) 1.5f else 1.22f), from, mark.end)
                    style(StyleSpan(Typeface.BOLD), from, mark.end)
                }
                ParagraphFormat.Quote -> {
                    style(MarkupDisplay(), mark.start, from)
                    style(QuoteSpan(colors.syntax, 3, 10), mark.start, mark.end)
                    style(ForegroundColorSpan(colors.quote), from, mark.end)
                    if (source.startsWith("[!", from)) {
                        val end = source.indexOf(']', from)
                        if (end in from + 2 until mark.end) {
                            style(MarkupDisplay(), from, from + 2)
                            style(StyleSpan(Typeface.BOLD), from + 2, end)
                            style(MarkupDisplay(), end, end + 1)
                        }
                    }
                }
                ParagraphFormat.Bullets -> style(MarkupDisplay(displayMarker(mark, source)), mark.start, from)
                else -> Unit
            }
        }
        inlineMarks(source).forEach { mark ->
            val span = when (mark.format) {
                InlineFormat.Bold -> StyleSpan(Typeface.BOLD)
                InlineFormat.Italic -> StyleSpan(Typeface.ITALIC)
                InlineFormat.Underline -> UnderlineSpan()
                InlineFormat.Strike -> StrikethroughSpan()
                InlineFormat.Code -> TypefaceSpan("monospace")
            }
            style(MarkupDisplay(), mark.start, mark.contentStart)
            style(span, mark.contentStart, mark.contentEnd)
            style(MarkupDisplay(), mark.contentEnd, mark.end)
            if (mark.format == InlineFormat.Code) style(ForegroundColorSpan(colors.syntax), mark.contentStart, mark.contentEnd)
        }
    }
    comments.forEach { comment ->
        val from = (comment.start - block.start).coerceAtLeast(0)
        val to = (comment.start + comment.quote.length - block.start).coerceAtMost(source.length)
        style(BackgroundColorSpan(if (comment.resolved) colors.resolved else colors.highlight), from, to)
        if (!comment.resolved) style(ForegroundColorSpan(colors.text), from, to)
    }
    return result
}

private class MarkupDisplay(private val marker: String = "") : ReplacementSpan() {
    /**
     * Measures the displayed marker while preserving the original source range.
     * @param paint Text paint.
     * @param text Source text.
     * @param start Inclusive source offset.
     * @param end Exclusive source offset.
     * @param fm Optional font metrics.
     * @return Width of the visual marker in pixels.
     */
    override fun getSize(paint: Paint, text: CharSequence?, start: Int, end: Int, fm: Paint.FontMetricsInt?): Int =
        ceil(paint.measureText(marker)).toInt()

    /**
     * Draws a replacement symbol for source markup when it has a visible form.
     * @param canvas Text surface.
     * @param text Source text.
     * @param start Inclusive source offset.
     * @param end Exclusive source offset.
     * @param x Horizontal draw origin.
     * @param top Line top.
     * @param y Line baseline.
     * @param bottom Line bottom.
     * @param paint Text paint.
     */
    override fun draw(canvas: Canvas, text: CharSequence?, start: Int, end: Int, x: Float, top: Int, y: Int, bottom: Int, paint: Paint) {
        if (marker.isNotEmpty()) canvas.drawText(marker, x, y.toFloat(), paint)
    }
}

private const val COMMENT_ACTION = 71

private class SelectableNoteView(context: Context) : TextView(context) {
    var onComment: (Int, Int) -> Unit = { _, _ -> }
    var onThread: (String) -> Unit = {}
    var threadAt: (Int) -> String? = { null }
    private var current: SpannableString? = null
    private var touchX = 0f
    private var touchY = 0f
    private var touchThread: String? = null
    private var activated: String? = null
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop

    init {
        setTextIsSelectable(true)
        customSelectionActionModeCallback = object : ActionMode.Callback {
            /**
             * Adds the anchored comment action to the system selection toolbar.
             * @param mode Active selection mode.
             * @param menu Selection menu.
             * @return Whether the mode may start.
             */
            override fun onCreateActionMode(mode: ActionMode, menu: Menu): Boolean {
                menu.add(Menu.NONE, COMMENT_ACTION, 0, "Comment")
                    .setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM)
                return true
            }

            /**
             * Leaves the selection menu stable.
             * @param mode Active selection mode.
             * @param menu Selection menu.
             * @return Whether the menu changed.
             */
            override fun onPrepareActionMode(mode: ActionMode, menu: Menu): Boolean = false

            /**
             * Dispatches the exact character range for the comment action.
             * @param mode Active selection mode.
             * @param item Selected toolbar action.
             * @return Whether the action was consumed.
             */
            override fun onActionItemClicked(mode: ActionMode, item: MenuItem): Boolean {
                if (item.itemId != COMMENT_ACTION) return false
                val start = minOf(selectionStart, selectionEnd)
                val end = maxOf(selectionStart, selectionEnd)
                mode.finish()
                if (start >= 0 && end > start && end <= length()) onComment(start, end)
                return true
            }

            /**
             * Finishes the temporary selection toolbar.
             * @param mode Completed native selection mode.
             */
            override fun onDestroyActionMode(mode: ActionMode) = Unit
        }
    }

    /**
     * Updates native rendering while preserving selection during unrelated recompositions.
     * @param styled Styled source text.
     * @param color Default foreground color.
     * @param code Whether the region is rendered as monospace code.
     */
    fun updateContent(styled: SpannableString, color: Int, code: Boolean) {
        if (current === styled) return
        current = styled
        setTextColor(color)
        textSize = if (code) 14f else 17f
        typeface = if (code) Typeface.MONOSPACE else Typeface.DEFAULT
        setLineSpacing(0f, if (code) 1.25f else 1.35f)
        setHorizontallyScrolling(code)
        text = styled
    }

    /**
     * Opens saved highlights on taps and delegates long presses to native selection.
     * @param event Platform pointer event.
     * @return Whether the event was handled.
     */
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                touchX = event.x
                touchY = event.y
                touchThread = hitThread(event.x, event.y)
            }
            MotionEvent.ACTION_CANCEL -> touchThread = null
            MotionEvent.ACTION_UP -> {
                val target = touchThread
                touchThread = null
                if (target != null && !hasSelection() &&
                    event.eventTime - event.downTime < ViewConfiguration.getLongPressTimeout() &&
                    kotlin.math.abs(event.x - touchX) < touchSlop && kotlin.math.abs(event.y - touchY) < touchSlop &&
                    hitThread(event.x, event.y) == target
                ) {
                    val cancelled = MotionEvent.obtain(event).apply { action = MotionEvent.ACTION_CANCEL }
                    try { super.onTouchEvent(cancelled) } finally { cancelled.recycle() }
                    activated = target
                    return performClick()
                }
            }
        }
        return super.onTouchEvent(event)
    }

    /**
     * Opens the highlight tracked by the preceding pointer gesture.
     * @return Whether a click was handled.
     */
    override fun performClick(): Boolean {
        val handled = super.performClick()
        val target = activated ?: return handled
        activated = null
        onThread(target)
        return true
    }

    /**
     * Finds a thread hit inside the laid-out line rather than the surrounding empty area.
     * @param x Pointer X in this view.
     * @param y Pointer Y in this view.
     * @return The intersecting comment ID, when present.
     */
    private fun hitThread(x: Float, y: Float): String? {
        val lines = layout ?: return null
        val localX = x - totalPaddingLeft + scrollX
        val localY = y - totalPaddingTop + scrollY
        if (localY < 0 || localY >= lines.height) return null
        val line = lines.getLineForVertical(localY.toInt())
        if (localX < lines.getLineLeft(line) || localX >= lines.getLineRight(line)) return null
        return threadAt(lines.getOffsetForHorizontal(line, localX))
    }
}
