package com.tldr.workspace.feature.account.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.tldr.workspace.R
import com.tldr.workspace.core.design.AppIcon
import com.tldr.workspace.core.design.RejectionFeedback
import com.tldr.workspace.core.design.SelectableRow
import com.tldr.workspace.core.design.TldrIcon
import com.tldr.workspace.core.design.headingLabel
import com.tldr.workspace.core.preferences.ThemeMode
import com.tldr.workspace.core.sync.WorkspaceSyncPhase
import com.tldr.workspace.core.sync.WorkspaceSyncStatus
import com.tldr.workspace.core.workspace.Workspace
import com.tldr.workspace.feature.account.data.AuthAccount
import com.tldr.workspace.ui.AccountPrompt

/**
 * Shows the signed-in identity, preferences, and account security controls.
 * @param account Current Firebase identity and sign-in methods.
 * @param username Permanent account username.
 * @param displayName Account name used on new notes.
 * @param theme Saved appearance preference.
 * @param authState Pending account operation and its feedback.
 * @param sync Current account sync status and saved conflict count.
 * @param canEditName Whether the workspace's preference storage is available.
 * @param canSignOut Whether current workspace operations allow sign-out.
 * @param saveName Stores the selected display name and confirms completion.
 * @param setTheme Saves a new appearance preference.
 * @param resetPassword Sends a reset link to the account address.
 * @param syncNow Requests another sync pass.
 * @param signOut Ends the current session.
 * @param setupTwoFactor Starts optional authenticator enrollment.
 */
@Composable
internal fun AccountPage(
    account: AuthAccount, username: String, displayName: String, theme: ThemeMode, authState: AuthState, sync: WorkspaceSyncStatus,
    canEditName: Boolean, canSignOut: Boolean, saveName: (String, () -> Unit) -> Unit, setTheme: (ThemeMode) -> Unit,
    resetPassword: () -> Unit, syncNow: () -> Unit, signOut: () -> Unit, setupTwoFactor: () -> Unit,
) {
    var prompt by rememberSaveable { mutableStateOf<AccountPrompt?>(null) }
    val close = { prompt = null }
    val name = displayName.trim().ifBlank { username.trim() }.ifBlank { "Your account" }
    val signIn = when {
        account.passwordAccount && account.googleAccount -> "Google and email with password"
        account.googleAccount -> "Google"
        else -> "Email and password"
    }
    val verification = when {
        account.hasAuthenticator -> "Authenticator app is enabled"
        else -> "Optional for your account. Required for vault access."
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            Modifier.widthIn(max = 680.dp).fillMaxSize(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            item {
                Surface(shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.primaryContainer) {
                    Row(
                        Modifier.fillMaxWidth().padding(18.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Surface(color = MaterialTheme.colorScheme.primary, shape = CircleShape) {
                            Box(Modifier.size(52.dp), contentAlignment = Alignment.Center) { TldrIcon(AppIcon.Account, Modifier.size(28.dp)) }
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(name, Modifier.headingLabel(), style = MaterialTheme.typography.titleLarge)
                            if (account.email.isNotBlank()) SelectionContainer {
                                Text(account.email, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                }
            }
            item {
                SettingsGroup("Profile") {
                    SettingsRow("Username", "@$username")
                    HorizontalDivider()
                    SettingsRow("Display name",
                        displayName.ifBlank { if (username.isNotBlank()) "Not set · using $username" else "Set the name shown across Bulletin" },
                        enabled = canEditName, action = { prompt = AccountPrompt.DisplayName })
                }
            }
            item {
                SettingsGroup("Preferences") {
                    SettingsRow("Appearance", theme.label, action = { prompt = AccountPrompt.Appearance })
                }
            }
            item {
                SettingsGroup("Security") {
                    SettingsRow("Sign-in methods", signIn)
                    HorizontalDivider()
                    SettingsRow("Two-factor authentication", verification, enabled = !account.hasAuthenticator && !authState.busy,
                        action = if (!account.hasAuthenticator) setupTwoFactor else null)
                    if (account.passwordAccount && account.verified && account.email.isNotBlank()) {
                        HorizontalDivider()
                        SettingsRow("Reset password", "Send a link to your account email", enabled = !authState.busy) {
                            prompt = AccountPrompt.Password
                        }
                    }
                    if (authState.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                    authState.notice?.let { notice ->
                        if (notice.error) Box(Modifier.padding(14.dp)) { RejectionFeedback(notice.text, notice) }
                        else Text(notice.text, Modifier.padding(14.dp).semantics { liveRegion = LiveRegionMode.Polite },
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            item {
                SettingsGroup("Storage and app") {
                    val status = when (sync.phase) {
                        WorkspaceSyncPhase.Connecting -> "Connecting to your account"
                        WorkspaceSyncPhase.Syncing -> "Syncing saved changes"
                        WorkspaceSyncPhase.Synced -> "Up to date"
                        WorkspaceSyncPhase.Pending -> "Saved on this device. Cloud sync will retry."
                    }
                    SettingsRow("Cloud sync", status, enabled = sync.phase != WorkspaceSyncPhase.Syncing &&
                        sync.phase != WorkspaceSyncPhase.Connecting, action = syncNow)
                    if (sync.conflicts > 0) {
                        HorizontalDivider()
                        SettingsRow("Concurrent edits", "Earlier versions were saved when edits changed the same field.")
                    }
                    HorizontalDivider()
                    SettingsRow("Workspace storage",
                        "Saved workspace data follows this account. Vault data stays encrypted and biometrics are set up on each device.")
                    HorizontalDivider()
                    SettingsRow(stringResource(R.string.app_name), "Version ${stringResource(R.string.context_version)}")
                }
            }
            item {
                TextButton(
                    onClick = { prompt = AccountPrompt.SignOut },
                    enabled = canSignOut && !authState.busy,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Sign out", color = if (canSignOut && !authState.busy) MaterialTheme.colorScheme.error else LocalContentColor.current) }
            }
        }
    }
    when (prompt) {
        AccountPrompt.DisplayName -> NoteAuthorDialog(displayName, close) { update ->
            saveName(update, close)
        }
        AccountPrompt.Appearance -> AlertDialog(
            onDismissRequest = close,
            title = { Text("Appearance") },
            text = {
                Column {
                    ThemeMode.entries.forEach { mode ->
                        SelectableRow(mode.label, theme == mode) {
                            setTheme(mode)
                            close()
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = close) { Text("Cancel") } },
        )
        AccountPrompt.Password -> AlertDialog(
            onDismissRequest = close,
            title = { Text("Send password reset email?") },
            text = { Text("A reset link will be sent to ${account.email}.") },
            confirmButton = {
                TextButton(onClick = { close(); resetPassword() }, enabled = !authState.busy) { Text("Send email") }
            },
            dismissButton = { TextButton(onClick = close) { Text("Cancel") } },
        )
        AccountPrompt.SignOut -> AlertDialog(
            onDismissRequest = close,
            title = { Text("Sign out of ${stringResource(R.string.app_name)}?") },
            text = { Text("Changes stay saved on this device. Sign back in with this account to resume syncing.") },
            confirmButton = {
                TextButton(onClick = { close(); signOut() }, enabled = canSignOut && !authState.busy) { Text("Sign out") }
            },
            dismissButton = { TextButton(onClick = close) { Text("Cancel") } },
        )
        null -> Unit
    }
}

/**
 * Groups related settings inside a single readable surface.
 * @param title Section heading.
 * @param content Rows belonging to the section.
 */
@Composable
private fun SettingsGroup(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, Modifier.padding(start = 4.dp).headingLabel(), style = MaterialTheme.typography.titleSmall)
        Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer) {
            Column(content = content)
        }
    }
}

/**
 * Displays a setting and its current value, with a full-width target for editable rows.
 * @param title Name of the setting.
 * @param value Current value or action description.
 * @param enabled Whether the action can be used.
 * @param action Opens or performs the setting when supplied.
 */
@Composable
private fun SettingsRow(title: String, value: String, enabled: Boolean = true, action: (() -> Unit)? = null) {
    val target = if (action == null) Modifier else Modifier.clickable(enabled = enabled, role = Role.Button, onClick = action)
    Row(
        target.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(value, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        }
        if (action != null) TldrIcon(AppIcon.Arrow, Modifier.size(18.dp))
    }
}
