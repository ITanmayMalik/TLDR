package com.tldr.workspace.feature.account.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

internal data class EmailVerificationState(val busy: Boolean, val error: Boolean, val message: String, val retry: Boolean = false)

/**
 * Confirms email verification inside Bulletin and makes failed links recoverable.
 * @param state Current application of the email action.
 * @param dismiss Closes the result.
 * @param retry Retries a transient verification error.
 */
@Composable
internal fun EmailVerificationDialog(state: EmailVerificationState, dismiss: () -> Unit, retry: () -> Unit) {
    AlertDialog(
        onDismissRequest = { if (!state.busy) dismiss() },
        title = { Text(if (state.busy) "Verifying your email" else if (state.error) "Could not verify email" else "Email verified") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                Text(state.message)
            }
        },
        confirmButton = {
            if (!state.busy) TextButton(if (state.retry) retry else dismiss) { Text(if (state.retry) "Retry" else "Continue") }
        },
        dismissButton = { if (state.retry && !state.busy) TextButton(dismiss) { Text("Close") } },
    )
}
