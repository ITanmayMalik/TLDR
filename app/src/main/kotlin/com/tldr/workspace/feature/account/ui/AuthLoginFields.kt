package com.tldr.workspace.feature.account.ui

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.tldr.workspace.R

/**
 * Shows the email form and available provider for the current account action.
 * @param form Selected sign-in, registration, or reset action.
 * @param email Email shared between forms.
 * @param enabled Whether the form can submit.
 * @param dark Whether to use the dark Google button asset.
 * @param notice Feedback from the most recent attempt.
 * @param model Authentication actions.
 */
@Composable
internal fun AuthLoginFields(
    form: LoginForm, email: TextFieldState, enabled: Boolean, dark: Boolean, notice: AuthNotice?, model: AuthModel,
) {
    val password = remember { TextFieldState() }
    val username = rememberTextFieldState()
    val focus = LocalFocusManager.current
    val reset = form == LoginForm.Reset
    val create = form == LoginForm.Create
    val google = !reset && model.supportsGoogle && LocalActivity.current != null
    val submit = {
        if (enabled) {
            focus.clearFocus()
            model.submit(form, email.text.toString(), password.text.toString(), username.text.toString())
        }
    }
    if (google && !create) AuthProviderOption(enabled, dark, model)
    if (create) UsernameField(username, enabled)
    OutlinedTextField(
        state = email, enabled = enabled,
        modifier = Modifier.fillMaxWidth().semantics {
            contentType = if (reset) ContentType.EmailAddress else ContentType.EmailAddress + ContentType.Username
        },
        label = { Text("Email address") },
        lineLimits = TextFieldLineLimits.SingleLine,
        shape = MaterialTheme.shapes.medium,
        keyboardOptions = KeyboardOptions(
            keyboardType = KeyboardType.Email, autoCorrectEnabled = false, imeAction = if (reset) ImeAction.Done else ImeAction.Next,
        ),
        onKeyboardAction = if (reset) { { submit() } } else null,
    )
    if (!reset) AuthPassword(password, enabled, create, submit)
    if (form == LoginForm.SignIn) {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
            TextButton(onClick = { model.selectForm(LoginForm.Reset) }, enabled = enabled) { Text("Forgot password?") }
        }
    }
    AuthFeedback(notice)
    val action = when (form) {
        LoginForm.SignIn -> "Sign in with email"
        LoginForm.Create -> "Create account with email"
        LoginForm.Reset -> "Send reset link"
    }
    AuthPrimaryAction(action, enabled, submit)
    if (google && create) AuthProviderOption(enabled, dark, model, afterEmail = true)
    if (form == LoginForm.SignIn) {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            TextButton(onClick = { model.selectForm(LoginForm.Create) }, enabled = enabled) { Text("Create account") }
        }
    } else AuthBackAction(enabled) { model.selectForm(LoginForm.SignIn) }
}

/**
 * Uses the existing approved Google button and a divider to distinguish sign-in paths.
 * @param enabled Whether the picker may be launched.
 * @param dark Whether to show the dark button.
 * @param model Handles the chosen Google account.
 * @param afterEmail Whether the Google option follows the email form.
 */
@Composable
private fun AuthProviderOption(enabled: Boolean, dark: Boolean, model: AuthModel, afterEmail: Boolean = false) {
    val activity = LocalActivity.current ?: return
    val focus = LocalFocusManager.current
    if (afterEmail) AuthMethodDivider("or")
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Box(
            Modifier.widthIn(max = 198.dp).fillMaxWidth().heightIn(min = 48.dp)
                .clickable(enabled = enabled, role = Role.Button) {
                    focus.clearFocus()
                    model.signInWithGoogle(activity)
                },
            contentAlignment = Alignment.Center,
        ) {
            val asset = if (dark) R.drawable.google_sign_in_dark else R.drawable.google_sign_in_light
            Image(painterResource(asset), contentDescription = "Sign in with Google",
                Modifier.height(44.dp).alpha(if (enabled) 1f else 0.5f))
        }
    }
    if (!afterEmail) AuthMethodDivider("or use email")
}

/**
 * Visually separates the sign-in methods.
 * @param label Short text between the divider lines.
 */
@Composable
private fun AuthMethodDivider(label: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        HorizontalDivider(Modifier.weight(1f), color = MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        HorizontalDivider(Modifier.weight(1f), color = MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))
    }
}

/**
 * Keeps the password out of saved UI state while allowing keyboard submission and Autofill.
 * @param field Ephemeral password input.
 * @param enabled Whether the field can be used.
 * @param creating Whether the input is for a new password.
 * @param submit Handles the keyboard action.
 */
@Composable
private fun AuthPassword(field: TextFieldState, enabled: Boolean, creating: Boolean, submit: () -> Unit) {
    var visible by remember { mutableStateOf(false) }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { visible = false }
    DisposableEffect(field) { onDispose { field.edit { replace(0, length, "") } } }
    OutlinedSecureTextField(
        state = field,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth().semantics { contentType = if (creating) ContentType.NewPassword else ContentType.Password },
        label = { Text("Password") },
        shape = MaterialTheme.shapes.medium,
        textObfuscationMode = if (visible) TextObfuscationMode.Visible else TextObfuscationMode.Hidden,
        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
        onKeyboardAction = { submit() },
        trailingIcon = {
            val label = if (visible) "Hide password" else "Show password"
            TextButton(onClick = { visible = !visible }, enabled = enabled,
                modifier = Modifier.semantics { contentDescription = label }) {
                Text(if (visible) "Hide" else "Show")
            }
        },
        supportingText = if (creating) { { Text("Use at least 12 characters.") } } else null,
    )
}
