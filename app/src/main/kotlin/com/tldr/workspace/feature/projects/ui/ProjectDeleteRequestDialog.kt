package com.tldr.workspace.feature.projects.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import com.tldr.workspace.feature.chat.ui.ChatTask
import com.tldr.workspace.feature.chat.ui.ChatTaskError

/**
 * Confirms sending the owner a private request from a joined project card.
 * @param title Name of the shared project.
 * @param request Request progress and failure feedback.
 * @param dismiss Closes the confirmation.
 * @param send Sends the confirmed request.
 */
@Composable
internal fun ProjectDeleteRequestDialog(title: String, request: ChatTask, dismiss: () -> Unit, send: () -> Unit) {
    AlertDialog(
        onDismissRequest = { if (!request.busy) dismiss() },
        title = { Text("Ask the owner to delete?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Send the project owner a private message asking them to delete “$title”.")
                ChatTaskError(request)
            }
        },
        confirmButton = { Button(send, enabled = !request.busy) { Text("Send request") } },
        dismissButton = { TextButton(dismiss, enabled = !request.busy) { Text("Cancel") } },
    )
}
