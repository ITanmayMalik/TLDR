package com.tldr.workspace.feature.projects.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/**
 * Requires the exact project name before enabling its permanent deletion.
 * @param projectName Name shown to the owner and required in the input.
 * @param saving Whether deletion is waiting for a server or local save.
 * @param dismiss Closes the dialog.
 * @param confirm Receives the exact name entered by the owner.
 */
@Composable
internal fun ProjectDeletionDialog(projectName: String, saving: Boolean, dismiss: () -> Unit, confirm: (String) -> Unit) {
    val entered = rememberTextFieldState()
    AlertDialog(
        onDismissRequest = { if (!saving) dismiss() },
        title = { Text("Delete project?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("This permanently removes the project from your workspace and ends access for invited members.")
                Text("Type “$projectName” to confirm.", style = MaterialTheme.typography.bodyMedium)
                OutlinedTextField(state = entered, enabled = !saving, modifier = Modifier.fillMaxWidth(),
                    label = { Text("Project name") }, lineLimits = TextFieldLineLimits.SingleLine)
            }
        },
        confirmButton = {
            Button(
                onClick = { confirm(entered.text.toString()) },
                enabled = !saving && entered.text.contentEquals(projectName),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError),
            ) { Text("Delete project") }
        },
        dismissButton = { TextButton(dismiss, enabled = !saving) { Text("Cancel") } },
    )
}
