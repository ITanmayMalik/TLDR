package com.tldr.workspace.feature.account.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.tldr.workspace.R
import com.tldr.workspace.core.design.EmptyPanel
import com.tldr.workspace.core.design.PageHeading
import com.tldr.workspace.core.design.RejectionFeedback
import com.tldr.workspace.core.design.SelectableRow
import com.tldr.workspace.core.design.headingLabel
import com.tldr.workspace.core.design.usesDarkPalette
import com.tldr.workspace.core.preferences.ThemeMode
import com.tldr.workspace.feature.vault.ui.VaultPassword

/**
 * Presents email sign-in, Google sign-in, and required account verification.
 * @param state Current authentication stage and feedback.
 * @param model Authentication and appearance actions.
 * @param theme Persisted appearance selection.
 */
@Composable
internal fun AuthPage(state: AuthState, model: AuthModel, theme: ThemeMode) {
    val email = rememberTextFieldState()
    val focus = LocalFocusManager.current
    val enabled = !state.busy
    val step = state.step
    BackHandler(enabled && step is AuthStep.Login && step.form != LoginForm.SignIn) {
        model.selectForm(LoginForm.SignIn)
    }
    Scaffold(contentWindowInsets = WindowInsets.safeDrawing) { insets ->
        Box(Modifier.fillMaxSize().padding(insets).consumeWindowInsets(insets), contentAlignment = Alignment.TopCenter) {
            Column(
                Modifier.widthIn(max = 460.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Context", Modifier.weight(1f).headingLabel(), style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.primary)
                    val dark = usesDarkPalette(theme)
                    TextButton(onClick = { model.setTheme(if (dark) ThemeMode.Light else ThemeMode.Dark) }) {
                        Text(if (dark) "Light mode" else "Dark mode")
                    }
                }
                if (state.busy || step == AuthStep.Starting) LinearProgressIndicator(Modifier.fillMaxWidth())
                when (step) {
                    AuthStep.Starting -> Text("Checking your session…")
                    AuthStep.Unconfigured -> EmptyPanel("Sign-in is unavailable", "This build needs the Context Firebase configuration.")
                    is AuthStep.Login -> key(step.form) {
                        LoginFields(step.form, email, enabled, usesDarkPalette(theme), model)
                    }
                    is AuthStep.VerifyEmail -> {
                        PageHeading("Verify your email", "Open the verification link sent to ${step.email}.")
                        Button({ model.checkVerification() }, Modifier.fillMaxWidth(), enabled = enabled) { Text("I verified my email") }
                        TextButton(onClick = model::resendVerification, enabled = enabled) { Text("Resend link") }
                        TextButton(onClick = model::signOut, enabled = enabled) { Text("Back to sign in") }
                    }
                    is AuthStep.EnrollAuthenticator -> {
                        PageHeading("Set up two-factor authentication",
                            "Add Context to an authenticator app. You’ll use its code whenever you sign in with your password.")
                        if (step.key == null) {
                            Button(model::beginAuthenticator, Modifier.fillMaxWidth(), enabled = enabled) { Text("Get setup key") }
                        } else {
                            Surface(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surfaceContainer,
                                shape = MaterialTheme.shapes.large) {
                                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text("Setup key", style = MaterialTheme.typography.labelLarge)
                                    Text(step.key, fontFamily = FontFamily.Monospace)
                                }
                            }
                            OutlinedButton(model::openAuthenticator, Modifier.fillMaxWidth(), enabled = enabled) {
                                Text("Open authenticator")
                            }
                            AuthenticatorCode(enabled, "Finish setup") {
                                focus.clearFocus()
                                model.verifyAuthenticator(null, it)
                            }
                        }
                        TextButton(model::signOut, enabled = enabled) { Text("Back to sign in") }
                    }
                    is AuthStep.VerifyAuthenticator -> {
                        PageHeading("Two-factor authentication", "Enter the current code from your authenticator.")
                        var choice by rememberSaveable(step.factors) { mutableStateOf(step.factors.first().id) }
                        if (step.factors.size > 1) {
                            step.factors.forEach { factor -> SelectableRow(factor.label, factor.id == choice) { choice = factor.id } }
                        }
                        AuthenticatorCode(enabled, "Verify and sign in") {
                            focus.clearFocus()
                            model.verifyAuthenticator(choice, it)
                        }
                        TextButton(model::signOut, enabled = enabled) { Text("Back to sign in") }
                    }
                    is AuthStep.CheckingUsername -> {
                        PageHeading("Checking your username", "Context looks for a username already saved to this account.")
                        if (enabled) Button(model::retryUsername, Modifier.fillMaxWidth()) { Text("Try again") }
                        TextButton(model::signOut, enabled = enabled) { Text("Back to sign in") }
                    }
                    is AuthStep.ChooseUsername ->
                        ChooseUsernameFields(step, enabled, model::chooseUsername, model::signOut)
                    is AuthStep.Ready -> Unit
                }
                state.notice?.let {
                    if (it.error) RejectionFeedback(it.text, it)
                    else Text(it.text, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

/**
 * Displays password-based sign-in, account creation, or password reset.
 * @param form Selected email action.
 * @param email Email input shared between forms.
 * @param enabled Whether a new action can be submitted.
 * @param dark Whether to use Google's approved dark button.
 * @param model Authentication actions.
 */
@Composable
private fun LoginFields(form: LoginForm, email: TextFieldState, enabled: Boolean, dark: Boolean, model: AuthModel) {
    val password = remember { TextFieldState() }
    val username = rememberTextFieldState()
    val focus = LocalFocusManager.current
    PageHeading(form.title, when (form) {
        LoginForm.SignIn -> "Open your Context workspace."
        LoginForm.Create -> "Choose your permanent username. Context saves it in lowercase."
        LoginForm.Reset -> "Enter your email to request a password reset link."
    })
    if (form == LoginForm.Create) UsernameField(username, enabled)
    OutlinedTextField(
        state = email, enabled = enabled, modifier = Modifier.fillMaxWidth(), label = { Text("Email address") },
        lineLimits = TextFieldLineLimits.SingleLine, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
    )
    if (form != LoginForm.Reset) VaultPassword(password, "Password", enabled)
    Button(
        onClick = {
            focus.clearFocus()
            model.submit(form, email.text.toString(), password.text.toString(), username.text.toString())
        },
        modifier = Modifier.fillMaxWidth(), enabled = enabled,
    ) {
        Text(when (form) {
            LoginForm.SignIn -> "Sign in with email"
            LoginForm.Create -> "Create account with email"
            LoginForm.Reset -> "Send reset link"
        })
    }
    if (form != LoginForm.Reset) GoogleSignInButton(enabled, dark, model)
    if (form == LoginForm.SignIn) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = { model.selectForm(LoginForm.Create) }, enabled = enabled) { Text("Create account") }
            TextButton(onClick = { model.selectForm(LoginForm.Reset) }, enabled = enabled) { Text("Forgot password?") }
        }
    } else TextButton(onClick = { model.selectForm(LoginForm.SignIn) }, enabled = enabled) { Text("Back to sign in") }
}

/**
 * Offers Google's account picker for sign-in and registration.
 * @param enabled Whether another authentication action may start.
 * @param dark Whether to show the dark Google button asset.
 * @param model Handles sign-in with the selected Google account.
 */
@Composable
private fun GoogleSignInButton(enabled: Boolean, dark: Boolean, model: AuthModel) {
    val activity = LocalActivity.current
    val available = enabled && model.supportsGoogle && activity != null
    Box(
        Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .clickable(enabled = available, role = Role.Button) { activity?.let(model::signInWithGoogle) },
        contentAlignment = Alignment.Center,
    ) {
        val asset = if (dark) R.drawable.google_sign_in_dark else R.drawable.google_sign_in_light
        Image(painterResource(asset), contentDescription = "Sign in with Google",
            Modifier.height(44.dp).alpha(if (available) 1f else 0.5f))
    }
}

/**
 * Collects a six-digit authenticator code without saving it in Android state.
 * @param enabled Whether the user can enter or submit a code.
 * @param action Button label.
 * @param verify Receives the entered code.
 */
@Composable
private fun AuthenticatorCode(enabled: Boolean, action: String, verify: (String) -> Unit) {
    val code = remember { TextFieldState() }
    OutlinedTextField(
        state = code, enabled = enabled, modifier = Modifier.fillMaxWidth(), label = { Text("Authenticator code") },
        lineLimits = TextFieldLineLimits.SingleLine, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
    )
    Button(onClick = { verify(code.text.toString().trim()); code.edit { replace(0, length, "") } },
        modifier = Modifier.fillMaxWidth(), enabled = enabled) { Text(action) }
}
