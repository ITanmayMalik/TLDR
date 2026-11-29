package com.tldr.workspace.feature.work.ui

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable

/**
 * Confirms an owner deletion or a member's request to the project owner.
 * @param kind Name of the record type.
 * @param title Name of the record being acted on.
 * @param owner Whether confirmation deletes the record or sends a request.
 * @param saving Whether a request is in flight.
 * @param dismiss Cancels the operation.
 * @param confirm Starts the selected operation.
 */
@Composable
internal fun WorkRemovalDialog(kind: String, title: String, owner: Boolean, saving: Boolean, dismiss: () -> Unit, confirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = { if (!saving) dismiss() },
        title = { Text(if (owner) "Delete $kind?" else "Ask the owner to delete?") },
        text = {
            Text(when {
                !owner -> "Bulletin will send the project owner a direct message asking them to delete “$title”."
                kind == "sprint" -> "“$title” will be deleted. Its tasks will return to the backlog."
                else -> "“$title” will be permanently deleted."
            })
        },
        confirmButton = {
            val label = if (owner) "Delete $kind" else "Send request"
            val colors = if (owner) ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error,
                contentColor = MaterialTheme.colorScheme.onError) else ButtonDefaults.buttonColors()
            Button(confirm, enabled = !saving, colors = colors) { Text(label) }
        },
        dismissButton = { TextButton(dismiss, enabled = !saving) { Text("Cancel") } },
    )
}
