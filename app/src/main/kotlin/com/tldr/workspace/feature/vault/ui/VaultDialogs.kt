package com.tldr.workspace.feature.vault.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import com.tldr.workspace.app.VaultFailure
import com.tldr.workspace.app.VaultWrite
import com.tldr.workspace.core.design.RejectionFeedback
import com.tldr.workspace.feature.vault.data.Secret
import com.tldr.workspace.feature.vault.data.SecretDraft
import com.tldr.workspace.feature.vault.data.SecretEnvironment

/**
 * Collects a password in a field with no copy or cut actions.
 * @param field Ephemeral field state owned by the active vault composition.
 * @param label Field label.
 * @param enabled Whether the input can be edited.
 * @param isError Whether the attempted password was rejected.
 */
@Composable
internal fun VaultPassword(field: TextFieldState, label: String, enabled: Boolean, isError: Boolean = false) {
    DisposableEffect(field) {
        onDispose { field.edit { replace(0, length, "") } }
    }
    OutlinedSecureTextField(
        state = field, enabled = enabled, modifier = Modifier.fillMaxWidth(), label = { Text(label) },
        textObfuscationMode = TextObfuscationMode.Hidden, isError = isError,
    )
}

/**
 * Moves the submitted password into a wipeable buffer and clears the input.
 * @return New password buffer owned by the recipient.
 */
internal fun TextFieldState.takePassword(): CharArray {
    val source = text
    val result = CharArray(source.length) { source[it] }
    edit { replace(0, length, "") }
    return result
}

/**
 * Prompts for a password before a vault operation.
 * @param title Dialog heading.
 * @param label Password field label.
 * @param detail Optional explanatory text.
 * @param action Confirm button text.
 * @param minimum Minimum accepted length.
 * @param busy Whether an operation is running.
 * @param dismiss Closes the dialog.
 * @param failure Last rejection from the vault operation.
 * @param confirm Receives an erasable password.
 */
@Composable
internal fun VaultPasswordDialog(
    title: String, label: String, detail: String?, action: String, minimum: Int, busy: Boolean,
    dismiss: () -> Unit, failure: VaultFailure? = null, confirm: (CharArray) -> Unit,
) {
    val password = remember { TextFieldState() }
    AlertDialog(
        onDismissRequest = dismiss,
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (detail != null) Text(detail)
                VaultPassword(password, label, !busy, isError = failure != null)
                if (failure != null) RejectionFeedback(failure.message, failure.attempt)
                if (minimum > 1) Text("Use at least $minimum characters.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = {
            TextButton(enabled = !busy && password.text.length >= minimum, onClick = { confirm(password.takePassword()) }) {
                Text(action)
            }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = dismiss) { Text("Cancel") } },
    )
}

/**
 * Edits a secret in the selected environment and confirms the project password.
 * @param secret Existing entry, or null for a new entry.
 * @param environment Destination for the entry.
 * @param busy Whether an operation is running.
 * @param dismiss Closes the dialog.
 * @param failure Last rejection from the vault operation.
 * @param write Submits a password and typed vault mutation.
 */
@Composable
internal fun EditSecretDialog(
    secret: Secret?, environment: SecretEnvironment, busy: Boolean, dismiss: () -> Unit,
    failure: VaultFailure?, write: (CharArray, VaultWrite) -> Unit,
) {
    val label = remember(secret?.id) { TextFieldState(secret?.label.orEmpty()) }
    val value = remember(secret?.id) { TextFieldState(secret?.value.orEmpty()) }
    val password = remember { TextFieldState() }
    AlertDialog(
        onDismissRequest = dismiss,
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
        title = { Text(if (secret == null) "Add secret" else "Edit secret") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(environment.name, color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedTextField(
                    state = label, enabled = !busy, modifier = Modifier.fillMaxWidth(),
                    label = { Text("Name") }, placeholder = { Text("EXAMPLE_API_KEY") },
                    lineLimits = TextFieldLineLimits.SingleLine,
                )
                VaultPassword(value, "Value", !busy)
                VaultPassword(password, "Vault password", !busy)
                if (failure != null) RejectionFeedback(failure.message, failure.attempt)
            }
        },
        confirmButton = {
            TextButton(enabled = !busy && label.text.isNotBlank() && password.text.isNotEmpty(), onClick = {
                val draft = SecretDraft(secret?.id, label.text.toString(), value.text.toString(), environment)
                write(password.takePassword(), VaultWrite.Entry(draft))
            }) { Text("Save secret") }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = dismiss) { Text("Cancel") } },
    )
}

/**
 * Imports an encrypted transfer using independent vault and transfer passwords.
 * @param environment Destination for the entry.
 * @param busy Whether an operation is running.
 * @param dismiss Closes the dialog.
 * @param failure Last rejection from the encrypted import.
 * @param write Submits a password and typed vault mutation.
 */
@Composable
internal fun TransferDialog(
    environment: SecretEnvironment, busy: Boolean, dismiss: () -> Unit, failure: VaultFailure?,
    write: (CharArray, VaultWrite) -> Unit,
) {
    val ciphertext = remember { TextFieldState() }
    val transferPassword = remember { TextFieldState() }
    val password = remember { TextFieldState() }
    val valid = ciphertext.text.isNotBlank() && transferPassword.text.isNotEmpty() && password.text.isNotEmpty()
    AlertDialog(
        onDismissRequest = dismiss,
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
        title = { Text("Import encrypted secret") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("The secret will be added to ${environment.name}.")
                OutlinedTextField(
                    state = ciphertext, enabled = !busy, modifier = Modifier.fillMaxWidth(),
                    label = { Text("Encrypted text") }, lineLimits = TextFieldLineLimits.MultiLine(2, 4),
                )
                VaultPassword(transferPassword, "Transfer password", !busy)
                VaultPassword(password, "Vault password", !busy)
                if (failure != null) RejectionFeedback(failure.message, failure.attempt)
            }
        },
        confirmButton = {
            TextButton(enabled = valid && !busy, onClick = {
                val input = VaultWrite.Transfer(ciphertext.text.toString(), transferPassword.takePassword(), environment)
                write(password.takePassword(), input)
            }) { Text("Import secret") }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = dismiss) { Text("Cancel") } },
    )
}
