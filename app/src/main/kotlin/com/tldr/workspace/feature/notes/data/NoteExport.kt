package com.tldr.workspace.feature.notes.data

import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

internal data class NoteExport(val title: String, val path: String, val markdown: String)

private val invalidFileCharacters = Regex("""[^\p{L}\p{N} ._()-]""")
private val reservedFileName = Regex("(?i)(CON|PRN|AUX|NUL|COM[1-9]|LPT[1-9])")

/**
 * Writes selected notes as Markdown files under their folders inside a ZIP.
 * @param notes Notes in the order shown by the export request.
 * @param output Destination stream, closed when the archive is complete.
 */
internal fun writeNoteArchive(notes: List<NoteExport>, output: OutputStream) {
    ZipOutputStream(output).use { archive ->
        notes.forEachIndexed { index, note ->
            val folders = note.path.split('/').filter(String::isNotBlank).map(::noteExportFileName)
            val fileName = "${index + 1} - ${noteExportFileName(note.title)}.md"
            archive.putNextEntry(ZipEntry((folders + fileName).joinToString("/")))
            archive.write(note.markdown.toByteArray(Charsets.UTF_8))
            archive.closeEntry()
        }
    }
}

/**
 * Converts one display label to a portable file or directory name.
 * @param title Original note or folder label.
 * @return A single safe path component.
 */
internal fun noteExportFileName(title: String): String {
    val clean = title.take(64).replace(invalidFileCharacters, "_").trim(' ', '.').ifBlank { "Notes" }
    return if (reservedFileName.matches(clean.substringBefore('.'))) "_$clean" else clean
}
