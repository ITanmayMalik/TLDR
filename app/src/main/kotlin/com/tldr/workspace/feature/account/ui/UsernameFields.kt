package com.tldr.workspace.feature.account.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import com.tldr.workspace.feature.account.data.USERNAME_FORMAT_HINT

/**
 * Collects a permanent username once the sign-in provider has verified the account.
 * @param step Current account and any pending signup choice.
 * @param enabled Whether the user can submit or return to sign-in.
 * @param notice Feedback from the most recent reservation attempt.
 * @param submit Receives the username the user wants to reserve.
 * @param signOut Returns the user to sign-in.
 */
@Composable
internal fun ChooseUsernameFields(
    step: AuthStep.ChooseUsername, enabled: Boolean, notice: AuthNotice?, submit: (String) -> Unit, signOut: () -> Unit,
) = key(step.account.uid) {
    val username = rememberTextFieldState(step.suggestion)
    val focus = LocalFocusManager.current
    val save = {
        if (enabled) {
            focus.clearFocus()
            submit(username.text.toString())
        }
    }
    UsernameField(username, enabled, save)
    AuthFeedback(notice)
    AuthPrimaryAction("Save username", enabled, save)
    AuthBackAction(enabled, signOut)
}

/**
 * Displays the username input and its allowed format.
 * @param state The entered username.
 * @param enabled Whether the input is editable.
 * @param done Submits a standalone username form. Registration advances to email.
 */
@Composable
internal fun UsernameField(state: TextFieldState, enabled: Boolean, done: (() -> Unit)? = null) {
    OutlinedTextField(
        state = state,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth(),
        label = { Text("Username") },
        lineLimits = TextFieldLineLimits.SingleLine,
        shape = MaterialTheme.shapes.medium,
        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = if (done == null) ImeAction.Next else ImeAction.Done),
        onKeyboardAction = done?.let { { it() } },
        supportingText = { Text(USERNAME_FORMAT_HINT) },
    )
}
