package com.tldr.workspace.feature.vault.ui

import android.net.Uri
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.fragment.app.FragmentActivity
import com.tldr.workspace.app.AppActions
import com.tldr.workspace.app.OpenVault
import com.tldr.workspace.app.VaultFailure
import com.tldr.workspace.app.VaultWrite
import com.tldr.workspace.app.WorkspaceModel
import com.tldr.workspace.core.design.RejectionFeedback
import com.tldr.workspace.feature.account.data.AuthAccount
import com.tldr.workspace.feature.account.ui.AuthModel
import com.tldr.workspace.feature.projects.data.Project
import com.tldr.workspace.feature.vault.data.SecretEnvironment
import com.tldr.workspace.feature.vault.data.readDotEnvFile
import com.tldr.workspace.feature.vault.data.writeDotEnvFile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * Retains only file URIs while document pickers cause the vault to lock.
 * @param project Selected vault project.
 * @param accountId Current account.
 * @param generation Session invalidated whenever vault data is locked.
 * @param vault Unlocked entries, if available.
 * @param model Vault operations.
 * @param actions App sharing.
 * @param busy Whether a save is in progress.
 * @param failure Last vault operation failure.
 * @param account Current Firebase identity.
 * @param auth Account security actions.
 */
@Composable
internal fun VaultFileAccess(
    project: Project, accountId: String, generation: Int, vault: OpenVault?, model: WorkspaceModel, actions: AppActions,
    busy: Boolean, failure: VaultFailure?, account: AuthAccount, auth: AuthModel,
) {
    val context = LocalContext.current
    val activity = LocalActivity.current as? FragmentActivity
    val biometrics = remember(activity) { activity?.let(::VaultBiometrics) }
    val scope = rememberCoroutineScope()
    var environment by remember(project.id) { mutableStateOf(SecretEnvironment.Development) }
    var source by remember(project.id) { mutableStateOf<Uri?>(null) }
    var destination by remember(project.id) { mutableStateOf<Uri?>(null) }
    var working by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var exported by remember { mutableStateOf(false) }
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { source = it; error = null }
    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { destination = it; error = null }
    Column(Modifier.fillMaxSize()) {
        if (vault == null && (source != null || destination != null)) {
            Surface(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(start = 16.dp, top = 8.dp, end = 8.dp, bottom = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "Unlock the vault to finish the selected file operation.",
                        Modifier.weight(1f),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    TextButton(onClick = { source = null; destination = null; error = null }) {
                        Text("Cancel")
                    }
                }
            }
        }
        Box(Modifier.weight(1f)) {
            key(generation) {
                VaultContentsPage(project, accountId, generation, vault, model, actions, busy || working, failure, account, auth,
                    importEnv = { environment = it; importer.launch(arrayOf("*/*")) },
                    exportEnv = { environment = it; exporter.launch(".env.${it.label.lowercase()}") })
            }
        }
    }
    val open = vault?.takeIf { it.projectId == project.id }
    if (open != null && (source != null || destination != null)) {
        val importing = source != null
        AlertDialog(
            onDismissRequest = { if (!working && !busy) { source = null; destination = null; error = null } },
            properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
            title = { Text(if (importing) "Import .env to ${environment.label}" else "Export ${environment.label} as .env") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(if (importing) "Every variable becomes a secret. Conflicting names stop the entire import."
                        else "The file contains readable secrets. Confirm with biometrics before writing it to your chosen location.")
                    (error ?: failure?.message)?.let { RejectionFeedback(it, it) }
                }
            },
            confirmButton = {
                Button(enabled = !working && !busy, onClick = {
                    working = true
                    error = null
                    val capturedGeneration = generation
                    scope.launch {
                        try {
                            if (importing) {
                                val input = readDotEnvFile(context.contentResolver, checkNotNull(source))
                                check(model.state.value.vaultGeneration == capturedGeneration) { "Unlock the vault and try again." }
                                model.writeOpenSecrets(project.id, VaultWrite.DotEnv(input, environment)) { source = null }
                            } else {
                                val prompt = checkNotNull(biometrics)
                                check(prompt.available()) { "Set up a strong fingerprint or face on this device to export." }
                                val result = prompt.authenticate(project.id, "Export .env file", enrollment = true, allowPasswordFallback = false)
                                if (result == VaultBiometricResult.Verified) {
                                    val current = model.state.value
                                    check(current.vaultGeneration == capturedGeneration && current.vault?.projectId == project.id)
                                    writeDotEnvFile(context.contentResolver, checkNotNull(destination),
                                        checkNotNull(current.vault).secrets.filter { it.environment == environment })
                                    destination = null
                                    exported = true
                                } else error = "Biometric confirmation is required to export."
                            }
                        } catch (problem: Exception) {
                            if (problem is CancellationException) throw problem
                            error = if (problem is IllegalArgumentException || problem is IllegalStateException) problem.message
                                else "The file could not be opened. Select it again and check its encoding or permissions."
                        } finally { working = false }
                    }
                }) { Text(if (importing) "Import variables" else "Verify biometrics and export") }
            },
            dismissButton = { TextButton(enabled = !working && !busy, onClick = {
                source = null; destination = null; error = null; model.clearVaultFailure(project.id)
            }) { Text("Cancel") } },
        )
    }
    if (exported) AlertDialog(onDismissRequest = { exported = false }, title = { Text("Export complete") },
        text = { Text("The .env file was written to your chosen location.") },
        confirmButton = { TextButton({ exported = false }) { Text("Done") } })
}
