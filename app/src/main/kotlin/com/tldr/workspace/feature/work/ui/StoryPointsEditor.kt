package com.tldr.workspace.feature.work.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import com.tldr.workspace.feature.work.data.MAX_STORY_POINTS

/**
 * Reads a supported whole-number estimate from the field.
 * @return The estimate or null when blank or invalid.
 */
internal fun TextFieldState.estimate(): Int? = text.trim().toString().toIntOrNull()?.takeIf { it in 1..MAX_STORY_POINTS }

/**
 * Shows an optional whole-number story point estimate.
 * @param state Editable estimate text.
 * @param enabled Whether the estimate can be edited.
 */
@Composable
internal fun StoryPointsField(state: TextFieldState, enabled: Boolean) {
    val invalid = state.text.isNotBlank() && state.estimate() == null
    OutlinedTextField(
        state = state,
        modifier = Modifier.fillMaxWidth(),
        enabled = enabled,
        label = { Text("Story points") },
        lineLimits = TextFieldLineLimits.SingleLine,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        isError = invalid,
        supportingText = {
            Text(if (invalid) "Enter a whole number from 1 to $MAX_STORY_POINTS."
                else "Leave blank for unestimated work.")
        },
    )
}

/**
 * Sets or clears an existing task's estimate.
 * @param current Saved story point estimate.
 * @param saving Whether a save is pending.
 * @param dismiss Closes the editor.
 * @param error Save error from the shared board, if any.
 * @param save Receives the updated estimate, or null to clear it.
 */
@Composable
internal fun StoryPointsDialog(current: Int?, saving: Boolean, dismiss: () -> Unit, error: String? = null, save: (Int?) -> Unit) {
    val field = rememberTextFieldState(current?.toString().orEmpty())
    val points = field.estimate()
    AlertDialog(
        onDismissRequest = { if (!saving) dismiss() },
        title = { Text("Edit story points") },
        text = {
            Column {
                StoryPointsField(field, !saving)
                if (error != null) Text(error, color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            TextButton(onClick = { save(points) }, enabled = !saving && (field.text.isBlank() || points != null) && points != current) {
                Text("Save estimate")
            }
        },
        dismissButton = { TextButton(dismiss, enabled = !saving) { Text("Cancel") } },
    )
}
