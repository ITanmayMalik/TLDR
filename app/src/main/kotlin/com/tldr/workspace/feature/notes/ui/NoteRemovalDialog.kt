package com.tldr.workspace.feature.notes.ui

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.pluralStringResource
import com.tldr.workspace.R

/**
 * Confirms removing a note or all the notes in a folder.
 * @param title Selected note or folder name.
 * @param folderCount Number of notes being removed, or null for a single note.
 * @param busy Whether the deletion is pending.
 * @param dismiss Keeps the current content.
 * @param confirm Starts the confirmed deletion.
 */
@Composable
internal fun NoteRemovalDialog(title: String, folderCount: Int?, busy: Boolean, dismiss: () -> Unit, confirm: () -> Unit) {
    val kind = if (folderCount == null) "note" else "folder"
    AlertDialog(
        onDismissRequest = { if (!busy) dismiss() },
        title = { Text("Delete $kind?") },
        text = {
            if (folderCount == null) Text("“$title” and its comments will be deleted.")
            else {
                val count = pluralStringResource(R.plurals.note_count, folderCount, folderCount)
                Text("“$title” and all $count inside it will be deleted, including notes in subfolders.")
            }
        },
        confirmButton = {
            Button(confirm, enabled = !busy, colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError,
            )) { Text("Delete $kind") }
        },
        dismissButton = { TextButton(dismiss, enabled = !busy) { Text("Cancel") } },
    )
}
