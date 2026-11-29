package com.tldr.workspace.feature.work.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.tldr.workspace.core.workspace.WorkspaceOwner
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID

internal data class BugAttachment(val id: String, val name: String, val mime: String)

/**
 * Resolves a workspace-owned image file.
 * @param context Application context.
 * @param id Opaque UUID assigned when the image was copied.
 * @param owner Local account storage, or null to locate a pre-sync file during migration.
 * @return App-private attachment file.
 */
internal fun bugAttachmentFile(context: Context, id: String, owner: WorkspaceOwner?): File {
    require(UUID.fromString(id).toString() == id)
    val root = File(context.filesDir, "bug-attachments")
    val folder = if (owner == null) root else File(root, owner.storageKey)
    return File(folder, id)
}

/**
 * Migrates only attachments already referenced in this account's local workspace.
 * @param context Application context.
 * @param owner Account that owns the local workspace.
 * @param ids Attachment IDs recorded before syncing.
 */
internal fun migrateBugAttachments(context: Context, owner: WorkspaceOwner, ids: Set<String>) {
    for (id in ids) {
        val legacy = bugAttachmentFile(context, id, null)
        val target = bugAttachmentFile(context, id, owner)
        if (!legacy.isFile || target.isFile) continue
        val folder = checkNotNull(target.parentFile)
        folder.mkdirs()
        Files.move(legacy.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE)
    }
}

/**
 * Copies a shared image without retaining access to the originating app.
 * @param context Application context with access to the URI.
 * @param uri Shared image URI.
 * @param owner Account that owns the committed attachment.
 * @return Private attachment metadata.
 */
internal fun copyBugAttachment(context: Context, uri: Uri, owner: WorkspaceOwner): BugAttachment {
    val provider = context.contentResolver
    val mime = provider.getType(uri)?.takeIf { it in setOf("image/jpeg", "image/png", "image/webp", "image/gif", "image/heic") }
        ?: throw IOException("Use a PNG, JPEG, WebP, GIF, or HEIC attachment.")
    val name = provider.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
        if (it.moveToFirst()) it.getString(0) else null
    } ?: "Shared image"
    val id = UUID.randomUUID().toString()
    val target = bugAttachmentFile(context, id, owner)
    target.parentFile?.mkdirs()
    try {
        val input = provider.openInputStream(uri) ?: throw IOException("The image could not be opened.")
        input.use { source ->
            target.outputStream().use { output ->
                val buffer = ByteArray(8192)
                var total = 0
                while (true) {
                    val count = source.read(buffer)
                    if (count < 0) break
                    total += count
                    if (total > 15 * 1024 * 1024) throw IOException("The image exceeds 15 MB.")
                    output.write(buffer, 0, count)
                }
                if (total == 0) throw IOException("The shared image is empty.")
            }
        }
        return BugAttachment(id, name.take(180), mime)
    } catch (error: Exception) {
        target.delete()
        throw error
    }
}
