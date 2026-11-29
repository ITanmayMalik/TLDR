package com.tldr.workspace.feature.notes.markdown

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NoteFormattingUndoTest {
    /** Removes a wrapper while preserving the words typed inside it afterward. */
    @Test
    fun keepsNewTextInsideFormattedSpan() {
        val wrap = inlineEdits("Word", 0, 4, InlineFormat.Bold).single()
        val current = "**New Word**"
        val patch = checkNotNull(undoNoteFormatting("Word", "**Word**", current, wrap, InlineFormat.Bold))
        assertEquals("New Word", current.replaceRange(patch.start, patch.end, patch.replacement))
    }

    /** Repositions the inverse when the user adds text before the formatting change. */
    @Test
    fun keepsNewTextBeforeFormatting() {
        val current = "Draft\n# Title"
        val patch = checkNotNull(undoNoteFormatting("Title", "# Title", current, null, null))
        assertEquals("Draft\nTitle", current.replaceRange(patch.start, patch.end, patch.replacement))
    }

    /** Leaves later replacements intact when they overlap a toolbar change that cannot be reversed safely. */
    @Test
    fun avoidsOverwritingAnOverlappingEdit() {
        assertNull(undoNoteFormatting("alpha\nbeta", "- alpha\n- beta", "- alpha\n+ beta", null, null))
        assertNull(undoNoteFormatting("Title", "# Title", "Different", null, null))
    }
}
