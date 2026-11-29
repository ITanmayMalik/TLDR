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
