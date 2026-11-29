package com.tldr.workspace.feature.notes.data

import com.tldr.workspace.core.workspace.Transaction
import com.tldr.workspace.feature.projects.data.createProject
import java.io.ByteArrayOutputStream
import java.util.zip.ZipInputStream
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class NoteActionsTest {
    /** Protects notes outside the folder and requires fresh confirmation when membership changes. */
    @Test
    fun folderDeletionOnlyRemovesConfirmedSubtree() {
        val transaction = Transaction(JSONArray())
        val project = transaction.createProject("Project")
        val root = transaction.saveNote(project, null, "One", "body", "Plans")
        val nested = transaction.saveNote(project, null, "Two", "body", "Plans/Week 1")
        val other = transaction.saveNote(project, null, "Three", "body", "Plans Archive")
        assertThrows(IllegalArgumentException::class.java) {
            transaction.deleteNoteFolder(project, "Plans", setOf(root))
        }
        assertEquals(3, transaction.project(project).readNotes().size)
        transaction.deleteNoteFolder(project, "Plans", setOf(root, nested))
        assertEquals(listOf(other), transaction.project(project).readNotes().map(Note::id))
        transaction.deleteNote(project, other)
        assertEquals(0, transaction.project(project).readNotes().size)
    }

    /** Writes unique, portable Markdown paths with the original note text. */
    @Test
    fun archiveKeepsMarkdownAndNestedNotes() {
        val output = ByteArrayOutputStream()
        writeNoteArchive(listOf(
            NoteExport("Same", "", "**One**"),
            NoteExport("Same", "Week 1", "Two"),
            NoteExport("../Plan", "../CON", "Three"),
        ), output)
        val contents = ZipInputStream(output.toByteArray().inputStream()).use { archive ->
            buildMap {
                while (true) {
                    val entry = archive.nextEntry ?: break
                    put(entry.name, archive.readBytes().toString(Charsets.UTF_8))
                }
            }
        }
        assertEquals(mapOf("1 - Same.md" to "**One**", "Week 1/2 - Same.md" to "Two", "Notes/_CON/3 - _Plan.md" to "Three"),
            contents)
    }
}
