package com.tldr.workspace.feature.notes.markdown

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NoteFormattingTest {
    /** Applies nested styles while keeping the same visible text and selection. */
    @Test
    fun nestedFormattingKeepsSourceRanges() {
        val first = inlineEdits("word", 0, 4, InlineFormat.Bold).single()
        assertEquals("**word**", first.replacement)
        val second = inlineEdits(first.replacement, first.selectionStart, first.selectionEnd, InlineFormat.Italic).single()
        val source = first.replacement.replaceRange(second.start, second.end, second.replacement)
        assertEquals("**<em>word</em>**", source)
        val inline = inlineMarks(source)
        assertEquals(setOf(InlineFormat.Bold, InlineFormat.Italic), inline.map { it.format }.toSet())
        assertTrue(inline.all { "word" in source.substring(it.contentStart, it.contentEnd) })
        assertEquals("word", notePreview(source))
    }

    /** Removes formatting from selected characters while retaining styled text on both sides. */
    @Test
    fun removesOnlyPartOfStyledSelection() {
        val edit = inlineEdits("**abcde**", 3, 6, InlineFormat.Bold).single()
        assertEquals("**a**bcd**e**", edit.replacement)
        assertEquals("bcd", edit.replacement.substring(edit.selectionStart, edit.selectionEnd))
    }

    /** Stops future text from using the style while retaining existing formatted text. */
    @Test
    fun caretAtEndMovesPastClosingDelimiters() {
        val source = "**<u>word</u>**"
        val edit = inlineEdits(source, 9, 9, InlineFormat.Underline).single()
        assertEquals(NoteTextEdit(13, 13, "", 0, 0), edit)
        assertEquals(source.length, lineBreakOffset(source, 9))
    }

    /** Styles every selected line and preserves clear note-card previews. */
    @Test
    fun numbersSelectedParagraphs() {
        val source = "# Intro\n- End"
        val edits = paragraphEdits(source, 0, source.length, ParagraphFormat.Numbered)
        assertEquals(listOf("1. Intro", "2. End"), edits.map { it.replacement })
        assertEquals(3, edits.first().selectionStart)
        assertEquals("Intro", notePreview("# <u>Intro</u>\nNext"))
    }

    /** Continues list numbering and exits a checklist after an empty item. */
    @Test
    fun entersAndLeavesLists() {
        assertEquals("8. ", listContinuation(" 7. Item\n", 8)?.replacement?.trimStart())
        val exit = listContinuation("Keep\n- [ ] \n", 11)
        assertEquals(NoteTextEdit(5, 12, "", 0, 0), exit)
    }

    /** Keeps inline code literal and preserves underscore-only words in previews. */
    @Test
    fun treatsCodeAndBareUnderscoresAsLiteral() {
        assertEquals(listOf(InlineFormat.Code), inlineMarks("`**literal**`").map { it.format })
        assertEquals("some_identifier", notePreview("some_identifier"))
        assertFalse(hasNoteContent("# **<u></u>**\n- [ ] "))
        assertTrue(hasNoteContent("# **A real note**"))
    }
}
