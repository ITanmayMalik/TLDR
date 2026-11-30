package com.tldr.workspace.feature.account.ui

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tldr.workspace.core.design.RejectionFeedback
import com.tldr.workspace.core.design.SelectableRow
import com.tldr.workspace.feature.account.data.AuthAccount
import com.tldr.workspace.feature.vault.ui.SensitiveClipboard
import com.tldr.workspace.feature.vault.ui.VaultPassword
import com.tldr.workspace.feature.vault.ui.takePassword
import kotlinx.coroutines.launch

/**
 * Reauthenticates with the account provider and verifies a Firebase authenticator code.
 * @param account Current identity.
 * @param auth Authentication model holding the temporary security operation.
 * @param reason Why the second factor is required.
 * @param dismiss Cancels the action.
 * @param verified Runs once after Firebase approves a code.
 */
@Composable
internal fun VaultSecurityDialog(account: AuthAccount, auth: AuthModel, reason: String, dismiss: () -> Unit, verified: () -> Unit) {
    val security = auth.vaultSecurity
    val state by security.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val focus = LocalFocusManager.current
    val password = remember { TextFieldState() }
    val code = remember { TextFieldState() }
    val activity = LocalActivity.current
    var factor by remember { mutableStateOf<String?>(null) }
    var copiedKey by remember { mutableStateOf(false) }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { code.edit { replace(0, length, "") } }
    DisposableEffect(security, code) {
        security.reset()
        onDispose {
            code.edit { replace(0, length, "") }
            security.reset()
        }
    }
    LaunchedEffect(state.completed) {
        if (state.completed) {
            auth.refreshAccountSecurity()
            verified()
        }
    }
    val challenge = state.enrollmentKey != null || state.factors.isNotEmpty()
    val validCode = code.text.length == 6 && code.text.all { it in '0'..'9' }
    val submitCode = {
        if (!state.busy && validCode) {
            focus.clearFocus()
            val input = code.takePassword()
            scope.launch { try { security.verify(factor ?: state.factors.firstOrNull()?.id, String(input)) } finally { input.fill('\u0000') } }
        }
    }
    AlertDialog(
        onDismissRequest = { if (!state.busy) dismiss() },
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
        title = { Text(if (account.hasAuthenticator) "Verify two-factor authentication" else "Set up vault two-factor authentication") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(reason)
                if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (!challenge) {
                    Text("Confirm your account to continue.")
                    if (account.passwordAccount) VaultPassword(password, "Account password", !state.busy)
                    if (account.googleAccount && activity != null) {
                        OutlinedButton(enabled = !state.busy, onClick = { scope.launch { security.google(activity) } }) {
                            Text("Continue with Google")
                        }
                    }
                } else {
                    state.enrollmentKey?.let { key ->
                        Text("Add Bulletin to your authenticator, then enter its six-digit code.")
                        Surface(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surface, shape = MaterialTheme.shapes.medium) {
                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Text("Setup key", style = MaterialTheme.typography.labelLarge)
                                    TextButton(onClick = {
                                        if (SensitiveClipboard.copy(context, key)) copiedKey = true
                                    }, enabled = !state.busy) { Text(if (copiedKey) "Copied" else "Copy key") }
                                }
                                SelectionContainer {
                                    Text(key, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodyMedium)
                                }
                            }
                        }
                        TextButton(onClick = { runCatching { security.openAuthenticator() } }, enabled = !state.busy) { Text("Open authenticator") }
                    }
                    if (state.factors.size > 1) state.factors.forEach { entry ->
                        SelectableRow(entry.label, (factor ?: state.factors.first().id) == entry.id) { factor = entry.id }
                    }
                    OutlinedTextField(
                        state = code, enabled = !state.busy, modifier = Modifier.fillMaxWidth(),
                        label = { Text("Authenticator code") },
                        shape = MaterialTheme.shapes.medium,
                        textStyle = MaterialTheme.typography.titleMedium,
                        lineLimits = TextFieldLineLimits.SingleLine,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                        onKeyboardAction = { submitCode() },
                        inputTransformation = InputTransformation {
                            if (length > 6 || asCharSequence().any { it !in '0'..'9' }) revertAllChanges()
                        },
                    )
                }
                state.error?.let { RejectionFeedback(it, state) }
            }
        },
        confirmButton = {
            if (challenge || account.passwordAccount) {
                Button(
                    enabled = !state.busy && if (challenge) validCode else password.text.isNotEmpty(),
                    onClick = {
                        if (challenge) submitCode()
                        else {
                            val input = password.takePassword()
                            scope.launch { try { security.password(String(input)) } finally { input.fill('\u0000') } }
                        }
                    },
                ) { Text(if (challenge) "Verify code" else "Continue") }
            }
        },
        dismissButton = { TextButton(dismiss, enabled = !state.busy) { Text("Cancel") } },
    )
}
