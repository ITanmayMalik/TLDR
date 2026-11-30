package com.tldr.workspace.feature.vault.data

import com.tldr.workspace.core.workspace.Transaction
import com.tldr.workspace.core.workspace.value

/**
 * Creates a project vault.
 * @param projectId Owning project ID.
 * @param password New vault password.
 */
internal fun Transaction.createVault(projectId: String, password: CharArray) {
    val project = project(projectId)
    check(project.value("vault").isEmpty())
    project.put("vault", VaultStore.create(projectId, password).envelope)
}

/**
 * Saves one secret into the encrypted vault.
 * @param projectId Owning project ID.
 * @param password Vault password.
 * @param drafts Entries to save in one encrypted transaction.
 * @return Updated decrypted entries.
 */
internal fun Transaction.saveSecrets(projectId: String, password: CharArray, drafts: List<SecretDraft>): List<Secret> {
    val project = project(projectId)
    val result = VaultStore.write(projectId, project.value("vault"), password, drafts)
    project.put("vault", result.envelope)
    return result.entries.map { it.toSecret() }
}

/**
 * Adds or edits secrets with the key retained for the currently unlocked session.
 * @param projectId Owning project ID.
 * @param key In-memory vault credential.
 * @param drafts Entries to save atomically.
 * @return Updated entries.
 */
internal fun Transaction.saveSecrets(projectId: String, key: VaultUnlockKey, drafts: List<SecretDraft>): List<Secret> {
    val project = project(projectId)
    val result = VaultStore.write(projectId, project.value("vault"), key, drafts)
    project.put("vault", result.envelope)
    return result.entries.map { it.toSecret() }
}

/**
 * Deletes a secret after the caller obtains the required confirmation.
 * @param projectId Owning project ID.
 * @param key Verified key for this operation.
 * @param secretId Entry to remove.
 * @return Remaining entries.
 */
internal fun Transaction.deleteSecret(projectId: String, key: VaultUnlockKey, secretId: String): List<Secret> {
    val project = project(projectId)
    val result = VaultStore.delete(projectId, project.value("vault"), key, secretId)
    project.put("vault", result.envelope)
    return result.entries.map { it.toSecret() }
}
