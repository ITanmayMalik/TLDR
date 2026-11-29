package com.tldr.workspace.feature.vault.ui

import android.os.Build
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.TextFieldState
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
    class Paste(val source: String) : VaultPanel
    data class Share(val secret: Secret) : VaultPanel
    data object Transfer : VaultPanel
}

internal const val MIN_VAULT_PASSWORD = 12
private const val REVEAL_MILLIS = 15_000L
private data class VaultBiometricOptions(
    val enrolled: Boolean,
    val manage: () -> Unit,
    val authorize: (suspend (String, () -> Unit) -> VaultBiometricResult)?,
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
 */
@Composable
internal fun VaultPage(project: Project, accountId: String, generation: Int, vault: OpenVault?, model: WorkspaceModel,
    actions: AppActions, busy: Boolean, failure: VaultFailure?) {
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
                authorize = if (enrolled && available) { reason, disclose ->
                    biometrics.unlock(reason) { model.openVaultWithBiometrics(project.id, it, generation, disclose) }.also {
                        if (it == VaultBiometricResult.UsePassword) enrolled = biometrics.enabled()
                    }
                } else null,
            )
        } else null
        UnlockedVault(project.id, current.secrets, model, actions, busy || authenticating, failure, options)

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

    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(24.dp),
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

/**
 * Renders environment filters, protected entry actions, and vault dialogs.
 * @param projectId Stable owning project ID.
 * @param secrets Decrypted local entries.
 * @param model Vault operations and state.
 * @param actions Android share sheet action.
 * @param busy Whether a write or verification is running.
 * @param failure Last rejected password or encrypted input.
 * @param unlockOptions Local biometric unlock actions if supported.
 */
@Composable
private fun UnlockedVault(projectId: String, secrets: List<Secret>, model: WorkspaceModel, actions: AppActions, busy: Boolean,
    failure: VaultFailure?, unlockOptions: VaultBiometricOptions?) {
    val context = LocalContext.current
    val activity = LocalActivity.current as? FragmentActivity
    val biometrics = remember(activity) { activity?.let(::VaultBiometrics) }
    val haptic = LocalHapticFeedback.current
    val work = rememberCoroutineScope()
    var environment by remember(projectId) { mutableStateOf(SecretEnvironment.Development) }
    var panel by remember(projectId) { mutableStateOf<VaultPanel?>(null) }
    var revealed by remember(projectId) { mutableStateOf<String?>(null) }
    var biometricEnabled by remember(projectId) { mutableStateOf(false) }
    var authenticating by remember(projectId) { mutableStateOf(false) }
    var feedback by remember(projectId) { mutableStateOf<String?>(null) }
    val enabled = !busy && !authenticating
    val entries = secrets.filter { it.environment == environment }
    LaunchedEffect(biometrics, projectId) { biometricEnabled = biometrics?.enabled(projectId) == true }
    LaunchedEffect(revealed) {
        if (revealed != null) {
            delay(REVEAL_MILLIS)
            revealed = null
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
        val quickAuthorize = unlockOptions?.authorize
        if (quickAuthorize != null || (biometricEnabled && biometrics != null)) {
            authenticating = true
            work.launch {
                try {
                    val reason = if (action == Disclosure.Reveal) "Reveal secret" else "Copy secret"
                    val result = if (quickAuthorize != null) quickAuthorize(reason) { disclose(secret, action) }
                    else checkNotNull(biometrics).authenticate(projectId, reason)
                    when (result) {
                        VaultBiometricResult.Verified -> if (quickAuthorize == null) disclose(secret, action)
                        VaultBiometricResult.UsePassword -> {
                            biometricEnabled = biometrics?.enabled(projectId) == true
                            panel = VaultPanel.Authorize(secret, action)
                        }
                        VaultBiometricResult.Dismissed -> Unit
                    }
                } finally {
                    authenticating = false
                }
            }
        } else panel = VaultPanel.Authorize(secret, action)
    }

    LazyColumn(contentPadding = PaddingValues(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            ActionHeading("Vault", "Environment variables and API keys") {
                IconButton(onClick = model::lockVault, modifier = Modifier.accessibleLabel("Lock vault")) {
                    TldrIcon(AppIcon.Vault)
                }
                ActionMenu("Vault actions", enabled, listOf(
                    MenuAction("Paste .env") {
                        revealed = null
                        val source = SensitiveClipboard.pasteDotEnv(context)
                        if (source == null) feedback = "Copy a .env block before pasting it."
                        else if (source.length > 65_536) feedback = "Use a .env block under 64 KB."
                        else panel = VaultPanel.Paste(source)
                    },
                    MenuAction("Import encrypted secret") { revealed = null; panel = VaultPanel.Transfer },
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
                        onClick = { environment = candidate; revealed = null }, label = { Text(candidate.name) },
                    )
                }
            }
        }
        feedback?.let { status -> item { Text(status, color = MaterialTheme.colorScheme.onSurfaceVariant) } }
        if (failure != null && panel == null) item { RejectionFeedback(failure.message, failure.attempt) }
        if (entries.isEmpty()) {
            item { EmptyPanel("No secrets in ${environment.name}", "Add a secret or paste variables from a .env file.") }
        }
        items(entries, key = Secret::id) { entry ->
            SecretCard(
                entry, revealed == entry.id, enabled,
                reveal = { if (revealed == entry.id) revealed = null else authorize(entry, Disclosure.Reveal) },
                copyValue = { authorize(entry, Disclosure.CopyValue) },
                copyAssignment = { authorize(entry, Disclosure.CopyAssignment) },
                edit = { revealed = null; panel = VaultPanel.Edit(entry) },
                share = { revealed = null; panel = VaultPanel.Share(entry) },
            )
        }
        val showConfirmation = unlockOptions?.enrolled != true && biometrics != null &&
            (biometrics.available() || biometricEnabled)
        if (unlockOptions != null || showConfirmation) item {
            Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Biometric access", Modifier.headingLabel(), style = MaterialTheme.typography.titleMedium)
                    if (unlockOptions != null) {
                        TextButton(enabled = enabled, onClick = unlockOptions.manage) {
                            Text(if (unlockOptions.enrolled) "Disable biometric unlock" else "Set up biometric unlock")
                        }
                        Text("Unlock this project vault with device biometrics. Your vault password stays available.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (showConfirmation) {
                        TextButton(enabled = enabled, onClick = {
                            authenticating = true
                            work.launch {
                                try {
                                    if (biometricEnabled) {
                                        if (biometrics.disable(projectId)) biometricEnabled = false
                                        else feedback = "Biometric confirmation could not be disabled."
                                    } else {
                                        val result = biometrics.authenticate(projectId, "Enable biometric confirmation", enrollment = true)
                                        biometricEnabled = result == VaultBiometricResult.Verified
                                        if (!biometricEnabled) feedback = "Biometric confirmation was not enabled."
                                    }
                                } finally {
                                    authenticating = false
                                }
                            }
                        }) { Text(if (biometricEnabled) "Disable biometric confirmation" else "Enable biometric confirmation") }
                        Text("Use device biometrics to reveal or copy secrets after unlocking the vault.",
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
    val save: (CharArray, VaultWrite) -> Unit = { password, input ->
        model.writeSecrets(projectId, password, input) { panel = null }
    }
    when (val visible = panel) {
        is VaultPanel.Edit -> EditSecretDialog(visible.secret, environment, busy, dismiss, failure, save)
        is VaultPanel.Paste -> VaultPasswordDialog(
            "Paste .env into ${environment.name}", "Vault password",
            "Each variable becomes a separate secret. Name conflicts stop the import.",
            "Import variables", 1, busy, dismiss, failure,
        ) { password -> save(password, VaultWrite.DotEnv(visible.source, environment)) }
        VaultPanel.Transfer -> TransferDialog(environment, busy, dismiss, failure, save)
        is VaultPanel.Share -> VaultPasswordDialog(
            "Share encrypted secret", "Transfer password",
            "Use a separate password and send it to the recipient through a different channel.",
            "Open share sheet", MIN_VAULT_PASSWORD, busy, dismiss,
        ) { password -> model.shareSecret(visible.secret, password) { panel = null; actions.share(it) } }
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
 */
@Composable
private fun SecretCard(
    secret: Secret, revealed: Boolean, enabled: Boolean, reveal: () -> Unit, copyValue: () -> Unit,
    copyAssignment: () -> Unit, edit: () -> Unit, share: () -> Unit,
) {
    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(secret.label, style = MaterialTheme.typography.titleMedium, fontFamily = FontFamily.Monospace)
            Text(
                if (revealed) secret.value.ifEmpty { "(empty value)" } else "••••••••••••",
                fontFamily = FontFamily.Monospace,
                modifier = if (revealed) Modifier else Modifier.clearAndSetSemantics {
                    contentDescription = "Secret value hidden"
                },
            )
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
                })
            }
        }
    }
}
