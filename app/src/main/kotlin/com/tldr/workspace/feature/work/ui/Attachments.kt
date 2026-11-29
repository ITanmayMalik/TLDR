package com.tldr.workspace.feature.work.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.core.content.FileProvider
import java.io.File

/**
 * Opens a private bug attachment through the platform image viewer.
 * @param context Current Android context.
 * @param file Account-scoped file for the committed image.
 * @param mime MIME type saved for the attachment.
 */
internal fun openBugAttachment(context: Context, file: File, mime: String) {
    try {
        require(file.isFile)
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.attachments", file)
        context.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(context, "No image viewer is available.", Toast.LENGTH_SHORT).show()
    } catch (_: IllegalArgumentException) {
        Toast.makeText(context, "The attachment is unavailable.", Toast.LENGTH_SHORT).show()
    }
}
