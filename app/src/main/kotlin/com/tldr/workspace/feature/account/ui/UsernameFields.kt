package com.tldr.workspace.feature.account.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import com.tldr.workspace.core.design.PageHeading
import com.tldr.workspace.feature.account.data.USERNAME_FORMAT_HINT

/**
 * Collects a permanent username once the sign-in provider has verified the account.
 * @param step Current account and any pending signup choice.
 * @param enabled Whether the user can submit or return to sign-in.
 * @param submit Receives the username the user wants to reserve.
 * @param signOut Returns the user to sign-in.
 */
@Composable
internal fun ChooseUsernameFields(
    step: AuthStep.ChooseUsername, enabled: Boolean, submit: (String) -> Unit, signOut: () -> Unit,
) = key(step.account.uid) {
    val username = rememberTextFieldState(step.suggestion)
    val focus = LocalFocusManager.current
    PageHeading("Choose a username", "Your username is unique, permanent, and saved in lowercase.")
    UsernameField(username, enabled)
    Button(
        onClick = {
            focus.clearFocus()
            submit(username.text.toString())
        },
        modifier = Modifier.fillMaxWidth(),
        enabled = enabled,
    ) { Text("Save username") }
    TextButton(signOut, enabled = enabled) { Text("Back to sign in") }
}

/**
 * Displays the username input and its allowed format.
 * @param state The entered username.
 * @param enabled Whether the input is editable.
 */
@Composable
internal fun UsernameField(state: TextFieldState, enabled: Boolean) {
    OutlinedTextField(
        state = state,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth(),
        label = { Text("Username") },
        lineLimits = TextFieldLineLimits.SingleLine,
        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
        supportingText = { Text(USERNAME_FORMAT_HINT) },
    )
}
