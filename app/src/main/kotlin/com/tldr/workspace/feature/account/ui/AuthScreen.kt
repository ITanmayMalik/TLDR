package com.tldr.workspace.feature.account.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.tldr.workspace.R
import com.tldr.workspace.core.design.EmptyPanel
import com.tldr.workspace.core.design.RejectionFeedback
import com.tldr.workspace.core.design.SelectableRow
import com.tldr.workspace.core.design.usesDarkPalette
import com.tldr.workspace.core.preferences.ThemeMode
import com.tldr.workspace.feature.vault.ui.SensitiveClipboard

/**
 * Presents sign-in and routes to the current account verification step.
 * @param state Current authentication stage and feedback.
 * @param model Authentication and appearance actions.
 * @param theme Persisted appearance selection.
 */
@Composable
internal fun AuthPage(state: AuthState, model: AuthModel, theme: ThemeMode) {
    val appName = stringResource(R.string.app_name)
    val email = rememberTextFieldState()
    val enabled = !state.busy
    val step = state.step
    val dark = usesDarkPalette(theme)
    BackHandler(enabled && step is AuthStep.Login && step.form != LoginForm.SignIn) {
        model.selectForm(LoginForm.SignIn)
    }
    val heading = step.heading()
    key(heading.title) {
        AuthLayout(appName, heading, dark, state.busy || step == AuthStep.Starting,
            toggleTheme = { model.setTheme(if (dark) ThemeMode.Light else ThemeMode.Dark) }) {
            when (step) {
                AuthStep.Starting, is AuthStep.Ready -> Unit
                AuthStep.Unconfigured -> EmptyPanel("Firebase configuration required", "Add the Android app configuration to enable sign-in.")
                is AuthStep.Login -> AuthLoginFields(step.form, email, enabled, dark, state.notice, model)
                is AuthStep.VerifyEmail -> {
                    AuthFeedback(state.notice)
                    AuthPrimaryAction("I verified my email", enabled, model::checkVerification)
                    OutlinedButton(model::resendVerification, Modifier.fillMaxWidth(), enabled = enabled) { Text("Resend link") }
                    AuthBackAction(enabled, model::signOut)
                }
                is AuthStep.EnrollAuthenticator -> {
                    if (step.key == null) {
                        AuthFeedback(state.notice)
                        AuthPrimaryAction("Get setup key", enabled, model::beginAuthenticator)
                    } else {
                        SetupKey(step.key)
                        OutlinedButton(model::openAuthenticator, Modifier.fillMaxWidth(), enabled = enabled) {
                            Text("Open authenticator")
                        }
                        AuthenticatorCode(enabled, "Finish setup", state.notice) { model.verifyAuthenticator(null, it) }
                    }
                    AuthBackAction(enabled, model::signOut)
                }
                is AuthStep.VerifyAuthenticator -> {
                    var choice by rememberSaveable(step.factors) { mutableStateOf(step.factors.first().id) }
                    if (step.factors.size > 1) {
                        step.factors.forEach { factor -> SelectableRow(factor.label, factor.id == choice) { choice = factor.id } }
                    }
                    AuthenticatorCode(enabled, "Verify and sign in", state.notice) { model.verifyAuthenticator(choice, it) }
                    AuthBackAction(enabled, model::signOut)
                }
                is AuthStep.CheckingUsername -> {
                    AuthFeedback(state.notice)
                    if (enabled) AuthPrimaryAction("Try again", enabled, model::retryUsername)
                    AuthBackAction(enabled, model::signOut)
                }
                is AuthStep.ChooseUsername ->
                    ChooseUsernameFields(step, enabled, state.notice, model::chooseUsername, model::signOut)
            }
        }
    }
}

/**
 * Describes the current stage before the user reaches its form.
 * @return Display title and any instructions needed for the next action.
 */
private fun AuthStep.heading(): AuthHeading = when (this) {
    AuthStep.Starting -> AuthHeading("Checking your session")
    AuthStep.Unconfigured -> AuthHeading("Sign-in unavailable")
    is AuthStep.Login -> when (form) {
        LoginForm.SignIn -> AuthHeading("Welcome back", "Sign in to your workspace.")
        LoginForm.Create -> AuthHeading(form.title, "Choose a permanent username.")
        LoginForm.Reset -> AuthHeading(form.title, "We’ll email you a link to reset your password.")
    }
    is AuthStep.VerifyEmail -> AuthHeading("Verify your email", "Open the verification link sent to ${email}.")
    is AuthStep.EnrollAuthenticator -> AuthHeading("Set up two-factor authentication",
        "Add Bulletin to an authenticator app to get codes for password sign-in.")
    is AuthStep.VerifyAuthenticator -> AuthHeading("Two-factor authentication", "Enter the current code from your authenticator.")
    is AuthStep.CheckingUsername -> AuthHeading("Checking your username")
    is AuthStep.ChooseUsername -> AuthHeading("Choose a username", "Your username is unique, permanent, and saved in lowercase.")
    is AuthStep.Ready -> AuthHeading("Opening your workspace")
}

/**
 * Draws the primary action with consistent sizing across authentication steps.
 * @param title Visible button label.
 * @param enabled Whether the action can run.
 * @param click Action to run.
 */
@Composable
internal fun AuthPrimaryAction(title: String, enabled: Boolean, click: () -> Unit) {
    Button(click, Modifier.fillMaxWidth().heightIn(min = 48.dp), enabled = enabled, shape = MaterialTheme.shapes.medium) {
        Text(title)
    }
}

/**
 * Displays the route back to the main sign-in form.
 * @param enabled Whether it is safe to leave this step.
 * @param back Returns to sign-in.
 */
@Composable
internal fun AuthBackAction(enabled: Boolean, back: () -> Unit) {
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        TextButton(back, enabled = enabled) { Text("Back to sign in") }
    }
}

/**
 * Shows an error or confirmation inside the form and announces it to assistive services.
 * @param notice Latest action result, if present.
 */
@Composable
internal fun AuthFeedback(notice: AuthNotice?) {
    if (notice == null) return
    if (notice.error) RejectionFeedback(notice.text, notice)
    else Surface(
        Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
        color = MaterialTheme.colorScheme.secondaryContainer, shape = MaterialTheme.shapes.medium,
    ) {
        Text(notice.text, Modifier.padding(12.dp), style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSecondaryContainer)
    }
}

/**
 * Shows the authenticator seed for manual entry.
 * @param value Temporary setup key.
 */
@Composable
private fun SetupKey(value: String) {
    val context = LocalContext.current
    var copied by remember(value) { mutableStateOf(false) }
    Surface(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surface, shape = MaterialTheme.shapes.medium) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Setup key", style = MaterialTheme.typography.labelLarge)
                TextButton(onClick = {
                    if (SensitiveClipboard.copy(context, value)) copied = true
                }) { Text(if (copied) "Copied" else "Copy key") }
            }
            SelectionContainer {
                Text(value, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

/**
 * Collects a six-digit authenticator code without storing it in saved UI state.
 * @param enabled Whether the code can be entered or verified.
 * @param action Primary verification button label.
 * @param notice Feedback from a previous verification.
 * @param verify Receives the entered code.
 */
@Composable
private fun AuthenticatorCode(enabled: Boolean, action: String, notice: AuthNotice?, verify: (String) -> Unit) {
    val code = remember { TextFieldState() }
    val focus = LocalFocusManager.current
    val complete = code.text.length == 6
    DisposableEffect(code) { onDispose { code.edit { replace(0, length, "") } } }
    val submit = {
        if (enabled && complete) {
            focus.clearFocus()
            verify(code.text.toString())
            code.edit { replace(0, length, "") }
        }
    }
    OutlinedTextField(
        state = code, enabled = enabled, modifier = Modifier.fillMaxWidth(), label = { Text("Authenticator code") },
        shape = MaterialTheme.shapes.medium, textStyle = MaterialTheme.typography.titleMedium,
        lineLimits = TextFieldLineLimits.SingleLine,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
        onKeyboardAction = { submit() },
        inputTransformation = InputTransformation {
            if (length > 6 || asCharSequence().any { it !in '0'..'9' }) revertAllChanges()
        },
    )
    AuthFeedback(notice)
    AuthPrimaryAction(action, enabled && complete, submit)
}
