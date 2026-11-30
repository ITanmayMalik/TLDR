package com.tldr.workspace.feature.vault.ui

import android.os.Build
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import com.tldr.workspace.app.AppActions
import com.tldr.workspace.app.OpenVault
import com.tldr.workspace.app.VaultFailure
import com.tldr.workspace.app.VaultWrite
import com.tldr.workspace.app.WorkspaceModel
import com.tldr.workspace.core.design.ActionHeading
import com.tldr.workspace.core.design.ActionMenu
import com.tldr.workspace.core.design.AppIcon
import com.tldr.workspace.core.design.EmptyPanel
import com.tldr.workspace.core.design.MenuAction
import com.tldr.workspace.core.design.PageHeading
import com.tldr.workspace.core.design.RejectionFeedback
import com.tldr.workspace.core.design.TldrIcon
import com.tldr.workspace.core.design.accessibleLabel
import com.tldr.workspace.core.design.headingLabel
import com.tldr.workspace.feature.projects.data.Project
import com.tldr.workspace.feature.account.data.AuthAccount
import com.tldr.workspace.feature.account.ui.AuthModel
import com.tldr.workspace.feature.account.ui.VaultSecurityDialog
import com.tldr.workspace.feature.vault.data.Secret
import com.tldr.workspace.feature.vault.data.SecretEnvironment
import com.tldr.workspace.feature.vault.data.asDotEnv
import com.tldr.workspace.feature.vault.data.supportsDotEnv
import java.security.GeneralSecurityException
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private enum class Disclosure { Reveal, CopyValue, CopyAssignment }
private sealed interface VaultPanel {
    data class Edit(val secret: Secret?) : VaultPanel
    data class Authorize(val secret: Secret, val action: Disclosure) : VaultPanel
    data class Delete(val secret: Secret) : VaultPanel
    data class Share(val secret: Secret) : VaultPanel
    data object Transfer : VaultPanel
}

internal const val MIN_VAULT_PASSWORD = 12
private const val REVEAL_MILLIS = 15_000L
private data class VaultBiometricOptions(
    val enrolled: Boolean,
    val manage: () -> Unit,
)

/**
 * Shows a dedicated locked or unlocked vault with locally encrypted secret management.
 * @param project Vault owner.
 * @param accountId Signed-in account used to isolate the local biometric credential.
 * @param generation Vault session active when the biometric prompt is requested.
 * @param vault Currently unlocked vault, if any.
 * @param model Vault operations and state.
 * @param actions Android share sheet action.
 * @param busy Whether a write or verification is running.
 * @param failure The most recent rejected vault attempt.
 * @param account Account security metadata.
 * @param auth Authenticator enrollment and verification.
 */
@Composable
internal fun VaultPage(project: Project, accountId: String, generation: Int, vault: OpenVault?, model: WorkspaceModel,
    actions: AppActions, busy: Boolean, failure: VaultFailure?, account: AuthAccount, auth: AuthModel) {
    var approved by remember(accountId, account.hasAuthenticator) { mutableStateOf<Boolean?>(null) }
    var verification by remember(accountId) { mutableStateOf(false) }
    var verificationError by remember(accountId) { mutableStateOf(false) }
    LaunchedEffect(accountId, account.hasAuthenticator, verification) {
        try { approved = auth.vaultSecurity.approved() }
        catch (error: Exception) {
            if (error is CancellationException) throw error
            approved = false
            verificationError = true
        }
    }
    if (approved != true) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            Column(Modifier.widthIn(max = 760.dp).fillMaxWidth().padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                PageHeading("Secure your vault", "Vault access requires an authenticator and approval on this device.")
                if (approved == null) LinearProgressIndicator(Modifier.fillMaxWidth())
                else Button({ verification = true }, enabled = !busy) {
                    Text(if (account.hasAuthenticator) "Verify this device" else "Set up two-factor authentication")
                }
                if (verificationError) RejectionFeedback("Connect to verify this device, then try again.", verificationError)
            }
        }
        if (verification) VaultSecurityDialog(account, auth, "Approve vault access on this device.", { verification = false }) {
            approved = true
            verification = false
        }
        return
    }
    VaultFileAccess(project, accountId, generation, vault, model, actions, busy, failure, account, auth)
}

/**
 * Connects device credentials to the already approved vault screen.
 * @param project Vault project.
 * @param accountId Signed-in identity.
 * @param generation Current vault session generation.
 * @param vault Open vault state, if available.
 * @param model Vault operations.
 * @param actions App sharing.
 * @param busy Whether a save is pending.
 * @param failure Last vault failure.
 * @param account Current account security metadata.
 * @param auth Account reauthentication.
 * @param importEnv Opens a document picker for Dev or Prod.
 * @param exportEnv Selects a destination before biometric export.
 */
@Composable
internal fun VaultContentsPage(project: Project, accountId: String, generation: Int, vault: OpenVault?, model: WorkspaceModel,
    actions: AppActions, busy: Boolean, failure: VaultFailure?, account: AuthAccount, auth: AuthModel,
    importEnv: (SecretEnvironment) -> Unit, exportEnv: (SecretEnvironment) -> Unit) {
    val activity = LocalActivity.current as? FragmentActivity
    val disclosure = remember(activity) { activity?.let(::VaultBiometrics) }
    val biometrics = remember(activity, accountId, project.id) {
        activity?.let { VaultUnlockBiometrics(it, accountId, project.id) }
    }
    val scope = rememberCoroutineScope()
    var enrolled by remember(biometrics) { mutableStateOf(false) }
    var authenticating by remember(biometrics) { mutableStateOf(false) }
    var showEnrollment by remember(biometrics) { mutableStateOf(false) }
    val available = disclosure?.available() == true
    LaunchedEffect(biometrics) { enrolled = biometrics?.enabled() == true }
    val current = vault?.takeIf { it.projectId == project.id }

    val unlock: (() -> Unit)? = if (biometrics != null && enrolled && available && project.hasVault) {
        {
            if (!busy && !authenticating) {
                authenticating = true
                model.clearVaultFailure(project.id)
                scope.launch {
                    try {
                        val result = biometrics.unlock("Unlock project vault") {
                            model.openVaultWithBiometrics(project.id, it, generation)
                        }
                        if (result == VaultBiometricResult.UsePassword) {
                            enrolled = biometrics.enabled()
                            model.showVaultFailure(project.id, "Biometric unlock is unavailable. Use your vault password.")
                        }
                    } finally {
                        authenticating = false
                    }
                }
            }
        }
    } else null

    if (current == null) {
        LockedVault(project, busy || authenticating, failure, { model.clearVaultFailure(project.id) },
            biometricUnlock = unlock) { model.unlock(project, it) }
    } else {
        val options = if (biometrics != null && (available || enrolled)) {
            VaultBiometricOptions(
                enrolled = enrolled,
                manage = {
                    model.clearVaultFailure(project.id)
                    if (!enrolled) showEnrollment = true
                    else {
                        authenticating = true
                        scope.launch {
                            try {
                                if (biometrics.disable()) enrolled = false
                                else model.showVaultFailure(project.id, "Could not turn off biometric unlock. Try again.")
                            } finally {
                                authenticating = false
                            }
                        }
                    }
                },
            )
        } else null
        UnlockedVault(project.id, current.secrets, model, actions, busy || authenticating, failure, options, account, auth, importEnv, exportEnv)

        if (showEnrollment && biometrics != null) {
            VaultPasswordDialog(
                "Set up biometric unlock", "Vault password",
                "Confirm your vault password, then verify a fingerprint or face on this device.",
                "Enable biometric unlock", 1, busy || authenticating,
                dismiss = {
                    if (!authenticating) {
                        showEnrollment = false
                        model.clearVaultFailure(project.id)
                    }
                },
                failure = failure,
            ) { password ->
                authenticating = true
                model.clearVaultFailure(project.id)
                scope.launch(start = CoroutineStart.UNDISPATCHED) {
                    try {
                        enrolled = model.enrollVaultBiometrics(project.id, password, biometrics::enroll)
                        if (enrolled) showEnrollment = false
                    } catch (error: CancellationException) {
                        throw error
                    } catch (_: GeneralSecurityException) {
                        model.showVaultFailure(project.id, "Could not set up biometric unlock. Check the vault password.")
                    } catch (_: Exception) {
                        model.showVaultFailure(project.id, "Could not set up biometric unlock. Try again.")
                    } finally {
                        password.fill('\u0000')
                        authenticating = false
                    }
                }
            }
        }
    }
}

/**
 * Renders password setup or unlock without retaining credentials in saved state.
 * @param project Locked vault owner.
 * @param busy Whether verification is running.
 * @param failure Last rejected unlock.
 * @param clearFailure Clears rejection feedback when typing resumes.
 * @param biometricUnlock Attempts a device-biometric unlock when configured.
 * @param unlock Submits the password as erasable characters.
 */
@Composable
private fun LockedVault(project: Project, busy: Boolean, failure: VaultFailure?, clearFailure: () -> Unit,
    biometricUnlock: (() -> Unit)?,
    unlock: (CharArray) -> Unit) {
    val password = remember(project.id) { TextFieldState() }
    val confirmation = remember(project.id) { TextFieldState() }
    val creating = !project.hasVault
    val invalid = when {
        password.text.isEmpty() -> "Enter your vault password."
        creating && password.text.length < MIN_VAULT_PASSWORD -> "Use at least 12 characters."
        creating && !password.text.contentEquals(confirmation.text) -> "The passwords must match."
        else -> null
    }
    var rejected by remember(project.id) { mutableIntStateOf(0) }
    LaunchedEffect(failure?.attempt, password.text.isNotEmpty()) {
        if (failure != null && password.text.isNotEmpty()) clearFailure()
    }
    val validation = invalid.takeIf { rejected > 0 }
    val message = failure?.message ?: validation

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 760.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp)) {
            PageHeading("Vault")
            Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = MaterialTheme.shapes.extraLarge) {
                Column(Modifier.fillMaxWidth().padding(24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Surface(Modifier.size(44.dp), color = MaterialTheme.colorScheme.surface, shape = MaterialTheme.shapes.medium) {
                        Box(contentAlignment = Alignment.Center) { TldrIcon(AppIcon.Vault) }
                    }
                    Text(if (creating) "Set up your vault" else "Vault locked",
                        style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                    Text(if (creating) "Create a project password to protect your environment variables and API keys."
                        else if (biometricUnlock != null) "Use your device biometrics or your vault password."
                        else "Enter your project vault password to access your secrets.")
                }
            }
            if (biometricUnlock != null) {
                Button(onClick = biometricUnlock, modifier = Modifier.fillMaxWidth(), enabled = !busy) {
                    Text("Unlock with biometrics")
                }
            }
            VaultPassword(password, "Vault password", !busy, isError = message != null)
            if (creating) {
                VaultPassword(confirmation, "Confirm vault password", !busy, isError = validation != null)
                Text(
                    "Use at least 12 characters. Keep the password somewhere safe.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (message != null) RejectionFeedback(message, failure?.attempt ?: rejected)
            Button(modifier = Modifier.fillMaxWidth(), enabled = !busy, onClick = {
                if (invalid != null) {
                    clearFailure()
                    rejected++
                } else {
                    rejected = 0
                    val submitted = password.takePassword()
                    confirmation.edit { replace(0, length, "") }
                    unlock(submitted)
                }
            }) { Text(if (creating) "Create vault" else if (biometricUnlock != null) "Unlock with password" else "Unlock vault") }
        }
    }
}

/**
 * Renders environment filters, protected entry actions, and vault dialogs.
 * @param projectId Stable owning project ID.
 * @param secrets Decrypted local entries.
 * @param model Vault operations and state.
 * @param actions Android share sheet action.
 * @param busy Whether a write or verification is running.
 * @param failure Last rejected password or encrypted input.
 * @param unlockOptions Local biometric unlock actions if supported.
 * @param account Current account security metadata.
 * @param auth Authenticator verification actions.
 * @param importEnv Opens the file picker for the selected environment.
 * @param exportEnv Opens the export destination picker.
 */
@Composable
private fun UnlockedVault(projectId: String, secrets: List<Secret>, model: WorkspaceModel, actions: AppActions, busy: Boolean,
    failure: VaultFailure?, unlockOptions: VaultBiometricOptions?, account: AuthAccount, auth: AuthModel,
    importEnv: (SecretEnvironment) -> Unit, exportEnv: (SecretEnvironment) -> Unit) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    var environment by remember(projectId) { mutableStateOf(SecretEnvironment.Development) }
    var panel by remember(projectId) { mutableStateOf<VaultPanel?>(null) }
    var revealed by remember(projectId) { mutableStateOf<String?>(null) }
    var feedback by remember(projectId) { mutableStateOf<String?>(null) }
    var shareApproved by remember(projectId) { mutableStateOf(false) }
    val enabled = !busy
    val entries = secrets.filter { it.environment == environment }
    LaunchedEffect(revealed) {
        if (revealed != null) {
            delay(REVEAL_MILLIS)
            revealed = null
        }
    }
    LaunchedEffect(feedback) {
        if (feedback != null) {
            delay(4_000L)
            feedback = null
        }
    }

    val disclose: (Secret, Disclosure) -> Unit = { secret, action ->
        if (action == Disclosure.Reveal) revealed = secret.id
        else {
            val value = if (action == Disclosure.CopyValue) secret.value else secret.asDotEnv()
            if (value != null && SensitiveClipboard.copy(context, value)) {
                haptic.performHapticFeedback(HapticFeedbackType.Confirm)
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) feedback = "Secret copied."
            } else feedback = "The secret could not be copied."
        }
    }
    val authorize: (Secret, Disclosure) -> Unit = { secret, action ->
        revealed = null
        panel = VaultPanel.Authorize(secret, action)
    }

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            Modifier.widthIn(max = 760.dp).fillMaxSize(),
            contentPadding = PaddingValues(24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                ActionHeading("Vault", "Environment variables and API keys") {
                    IconButton(onClick = model::lockVault, modifier = Modifier.accessibleLabel("Lock vault")) {
                        TldrIcon(AppIcon.Vault)
                    }
                    ActionMenu("Vault actions", enabled, listOf(
                        MenuAction("Import .env file") { revealed = null; importEnv(environment) },
                        MenuAction("Export .env file") { revealed = null; exportEnv(environment) },
                        MenuAction("Receive encrypted secret") { revealed = null; panel = VaultPanel.Transfer },
                    ))
                }
            }
            item {
                Button(enabled = enabled, onClick = { panel = VaultPanel.Edit(null) }) { Text("Add secret") }
            }
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(SecretEnvironment.entries) { candidate ->
                        FilterChip(
                            selected = candidate == environment, enabled = enabled,
                            onClick = { environment = candidate; revealed = null; feedback = null }, label = { Text(candidate.label) },
                        )
                    }
                }
            }
            feedback?.let { status -> item { Text(status, color = MaterialTheme.colorScheme.onSurfaceVariant) } }
            if (failure != null && panel == null) item { RejectionFeedback(failure.message, failure.attempt) }
            if (entries.isEmpty()) {
                item { EmptyPanel("No secrets in ${environment.label}", "Add a secret or import a .env file.") }
            }
            items(entries, key = Secret::id) { entry ->
                SecretCard(
                    entry, revealed == entry.id, enabled,
                    reveal = { if (revealed == entry.id) revealed = null else authorize(entry, Disclosure.Reveal) },
                    copyValue = { authorize(entry, Disclosure.CopyValue) },
                    copyAssignment = { authorize(entry, Disclosure.CopyAssignment) },
                    edit = { revealed = null; panel = VaultPanel.Edit(entry) },
                    share = { revealed = null; shareApproved = false; panel = VaultPanel.Share(entry) },
                    delete = { revealed = null; panel = VaultPanel.Delete(entry) },
                )
            }
            if (unlockOptions != null) item {
                Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer) {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Biometric access", Modifier.headingLabel(), style = MaterialTheme.typography.titleMedium)
                        TextButton(enabled = enabled, onClick = unlockOptions.manage) {
                            Text(if (unlockOptions.enrolled) "Disable biometric unlock" else "Set up biometric unlock")
                        }
                        Text("Unlock this project vault with device biometrics. Your vault password stays available.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }

    val dismiss: () -> Unit = {
        if (!busy) {
            panel = null
            model.clearVaultFailure(projectId)
        }
    }
    val save: (VaultWrite) -> Unit = { input -> model.writeOpenSecrets(projectId, input) { panel = null } }
    when (val visible = panel) {
        is VaultPanel.Edit -> EditSecretDialog(visible.secret, environment, busy, dismiss, failure, save)
        VaultPanel.Transfer -> TransferDialog(environment, busy, dismiss, failure, save)
        is VaultPanel.Share -> if (!shareApproved) VaultSecurityDialog(account, auth,
            "Verify your authenticator before sharing this secret.", dismiss, { shareApproved = true })
        else VaultPasswordDialog(
            "Share encrypted secret", "Transfer password",
            "Use a separate password and send it to the recipient through a different channel.",
            "Open share sheet", MIN_VAULT_PASSWORD, busy, dismiss,
        ) { password -> model.shareSecret(visible.secret, password) { panel = null; actions.share(it) } }
        is VaultPanel.Delete -> VaultPasswordDialog(
            "Delete secret?", "Vault password", "Permanently delete “${visible.secret.label}” from this vault.",
            "Delete secret", 1, busy, dismiss, failure,
        ) { password -> model.deleteVaultSecret(projectId, visible.secret.id, password) { panel = null } }
        is VaultPanel.Authorize -> VaultPasswordDialog(
            "Confirm vault password", "Vault password", null,
            if (visible.action == Disclosure.Reveal) "Reveal" else "Copy", 1, busy, dismiss, failure,
        ) { password -> model.authorizeVault(projectId, password) { panel = null; disclose(visible.secret, visible.action) } }
        null -> Unit
    }
}

/**
 * Shows a secret's actions with an opaque value until authorized.
 * @param secret Secret to display.
 * @param revealed Whether the value was explicitly revealed.
 * @param enabled Whether actions are available.
 * @param reveal Toggles the revealed value.
 * @param copyValue Copies the value.
 * @param copyAssignment Copies a dotenv assignment.
 * @param edit Edits the entry.
 * @param share Encrypts a transfer.
 * @param delete Requests password-confirmed deletion.
 */
@Composable
private fun SecretCard(
    secret: Secret, revealed: Boolean, enabled: Boolean, reveal: () -> Unit, copyValue: () -> Unit,
    copyAssignment: () -> Unit, edit: () -> Unit, share: () -> Unit,
    delete: () -> Unit,
) {
    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                secret.label,
                style = MaterialTheme.typography.titleMedium,
                fontFamily = FontFamily.Monospace,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (revealed) {
                SelectionContainer {
                    Text(secret.value.ifEmpty { "(empty value)" }, fontFamily = FontFamily.Monospace)
                }
            } else {
                Text(
                    "••••••••••••",
                    fontFamily = FontFamily.Monospace,
                    modifier = Modifier.clearAndSetSemantics { contentDescription = "Secret value hidden" },
                )
            }
            Row(horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                TextButton(enabled = enabled, modifier = Modifier.weight(1f), onClick = reveal) {
                    Text(if (revealed) "Hide" else "Reveal")
                }
                TextButton(enabled = enabled, modifier = Modifier.weight(1f).accessibleLabel("Copy value"),
                    onClick = copyValue) { Text("Copy") }
                ActionMenu("Secret actions", enabled, buildList {
                    if (secret.supportsDotEnv()) add(MenuAction("Copy as KEY=VALUE", copyAssignment))
                    add(MenuAction("Edit secret", edit))
                    add(MenuAction("Share encrypted", share))
                    add(MenuAction("Delete secret", delete))
                })
            }
        }
    }
}
