package com.tldr.workspace.feature.notes.ui

import android.content.ClipData
import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import com.tldr.workspace.feature.notes.data.NoteExport
import com.tldr.workspace.feature.notes.data.noteExportFileName
import com.tldr.workspace.feature.notes.data.writeNoteArchive
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

private const val SHARE_CACHE_LIFETIME_MS = 24 * 60 * 60 * 1000L

/**
 * Prepares the requested export off the main thread and opens the Android share sheet.
 * @param context Android context for temporary files and the share activity.
 * @param title Display name for the note or folder.
 * @param notes Note bodies and folder paths relative to the shared folder.
 * @param folder Whether to create a ZIP instead of a single Markdown file.
 */
internal suspend fun shareNoteExport(context: Context, title: String, notes: List<NoteExport>, folder: Boolean) {
    val file = withContext(Dispatchers.IO) {
        val cache = File(context.cacheDir, "note-exports").apply { mkdirs() }
        val cutoff = System.currentTimeMillis() - SHARE_CACHE_LIFETIME_MS
        cache.listFiles()?.filter { it.isFile && it.lastModified() < cutoff }?.forEach { it.delete() }
        val extension = if (folder) ".zip" else ".md"
        File.createTempFile("share-", extension, cache).also { output ->
            try {
                if (folder) writeNoteArchive(notes, output.outputStream().buffered())
                else output.writeText(notes.single().markdown)
            } catch (error: Exception) {
                output.delete()
                throw error
            }
        }
    }
    currentCoroutineContext().ensureActive()
    val displayName = noteExportFileName(title) + if (folder) ".zip" else ".md"
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.attachments", file, displayName)
    val send = Intent(Intent.ACTION_SEND).apply {
        type = if (folder) "application/zip" else "text/markdown"
        putExtra(Intent.EXTRA_STREAM, uri)
        putExtra(Intent.EXTRA_SUBJECT, title)
        clipData = ClipData.newRawUri(title, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(send, null))
}
