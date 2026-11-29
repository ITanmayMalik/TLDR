package com.tldr.workspace.feature.account.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.*
import androidx.compose.runtime.*

/**
 * Collects the local name shown on newly added or imported notes.
 * @param current Previously saved display name.
 * @param dismiss Closes this prompt.
 * @param confirm Persists the submitted name.
 */
@Composable
internal fun NoteAuthorDialog(current: String, dismiss: () -> Unit, confirm: (String) -> Unit) {
    val name = rememberTextFieldState(current)
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text("Your display name") },
        text = {
            OutlinedTextField(state = name, label = { Text("Display name") },
                lineLimits = TextFieldLineLimits.SingleLine,
                supportingText = { Text("Used to show who added notes from this account.") })
        },
        confirmButton = {
            TextButton(enabled = name.text.isNotBlank(), onClick = { confirm(name.text.toString().trim()) }) {
                Text("Save")
            }
        },
        dismissButton = { TextButton(onClick = dismiss) { Text("Cancel") } },
    )
}
