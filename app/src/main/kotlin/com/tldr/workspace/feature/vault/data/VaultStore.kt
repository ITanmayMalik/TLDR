package com.tldr.workspace.feature.vault.data

import com.tldr.workspace.core.workspace.item
import com.tldr.workspace.core.workspace.objects
import com.tldr.workspace.core.workspace.value
import org.json.JSONArray
import org.json.JSONObject

internal data class VaultState(val envelope: String, val entries: List<JSONObject>)

internal object VaultStore {
    const val SHARE_PREFIX = "TLDR-VAULT-1:"
    private const val SHARE_SCOPE = "secret-transfer"
    private const val MAX_TRANSFER_LENGTH = 65_536

    /**
     * Creates an empty password-protected project vault.
     *
     * @param projectId Identifier bound to the vault envelope.
     * @param password Password chosen for this vault.
     * @return The new encrypted vault and its empty entry list.
     */
    fun create(projectId: String, password: CharArray): VaultState =
        VaultState(VaultCrypto.encrypt(password, projectId, "[]"), emptyList())

    /**
     * Decrypts a project vault and loads its entries.
     *
     * @param projectId Identifier bound to the vault envelope.
     * @param envelope Current encrypted vault.
     * @param password Password for this vault.
     * @return The verified envelope and decrypted entries.
     */
    fun unlock(projectId: String, envelope: String, password: CharArray): VaultState =
        VaultState(envelope, JSONArray(VaultCrypto.decrypt(password, projectId, envelope)).objects())

    /**
     * Opens the vault with a Keystore-released credential.
     * @param projectId Identifier bound to the vault envelope.
     * @param envelope Current encrypted vault.
     * @param key Live biometric unlock credential.
     * @return Authenticated vault contents.
     */
    fun unlock(projectId: String, envelope: String, key: VaultUnlockKey): VaultState =
        VaultState(envelope, JSONArray(VaultCrypto.decrypt(key, projectId, envelope)).objects())

    /**
     * Adds or replaces entries and re-encrypts the vault once.
     *
     * @param projectId Identifier bound to the vault envelope.
     * @param envelope Current encrypted vault.
     * @param password Password for this vault.
     * @param drafts Entries to write.
     * @return The updated encrypted vault and entries.
     */
    fun write(projectId: String, envelope: String, password: CharArray, drafts: List<SecretDraft>): VaultState =
        VaultCrypto.deriveForVault(password, envelope).use { key -> write(projectId, envelope, key, drafts) }

    /**
     * Re-encrypts a vault revision using the original salt and a fresh nonce.
     * @param projectId Identifier bound to the vault envelope.
     * @param envelope Current encrypted vault.
     * @param key Credential used for this vault.
     * @param drafts Entries to write.
     * @return Updated vault and entries.
     */
    fun write(projectId: String, envelope: String, key: VaultUnlockKey, drafts: List<SecretDraft>): VaultState {
        val entries = unlock(projectId, envelope, key).entries.toMutableList()
        for (draft in drafts) {
            val label = draft.label.trim()
            require(label.isNotEmpty()) { "Enter a secret name." }
            val existing = entries.indexOfFirst { it.value("id") == draft.id }
            require(draft.id == null || existing >= 0) { "Secret no longer exists." }
            val original = entries.getOrNull(existing)
            val keepsName = original?.value("name") == label &&
                secretEnvironment(original.value("environment")) == draft.environment
            if (!keepsName) {
                val duplicate = entries.withIndex().any { (index, entry) ->
                    val environment = secretEnvironment(entry.value("environment"))
                    index != existing && entry.value("name") == label && environment == draft.environment
                }
                require(!duplicate) { "A secret with this name already exists in the selected environment." }
            }
            val updated = item(label).put("value", draft.value).put("environment", draft.environment.name)
            if (existing < 0) entries.add(updated)
            else entries[existing] = updated.put("id", draft.id)
        }
        return VaultState(VaultCrypto.encrypt(key, projectId, JSONArray(entries).toString()), entries)
    }

    /**
     * Removes one existing secret and preserves the vault envelope format.
     * @param projectId Scope bound to the ciphertext.
     * @param envelope Current vault ciphertext.
     * @param key Verified session key.
     * @param id Secret to remove.
     * @return Reencrypted vault and remaining entries.
     */
    fun delete(projectId: String, envelope: String, key: VaultUnlockKey, id: String): VaultState {
        val entries = unlock(projectId, envelope, key).entries
        require(entries.any { it.value("id") == id }) { "Secret no longer exists." }
        val kept = entries.filterNot { it.value("id") == id }
        return VaultState(VaultCrypto.encrypt(key, projectId, JSONArray(kept).toString()), kept)
    }

    /**
     * Builds an encrypted transfer for a single secret.
     *
     * @param entry Secret to transfer.
     * @param uniquePassword Password chosen specifically for this transfer.
     * @return The versioned encrypted text for the recipient.
     */
    fun export(entry: JSONObject, uniquePassword: CharArray): String {
        val payload = JSONObject().put("label", entry.value("name")).put("value", entry.value("value"))
        val transfer = SHARE_PREFIX + VaultCrypto.encrypt(uniquePassword, SHARE_SCOPE, payload.toString())
        require(transfer.length <= MAX_TRANSFER_LENGTH) { "Secret is too large to share." }
        return transfer
    }

    /**
     * Authenticates a received transfer and extracts its secret.
     *
     * @param transfer Text of the encrypted transfer.
     * @param password Password for the transfer.
     * @return The validated secret record.
     */
    fun importTransfer(transfer: String, password: CharArray): JSONObject {
        val text = transfer.trim()
        require(text.startsWith(SHARE_PREFIX) && text.length <= MAX_TRANSFER_LENGTH)
        val payload = JSONObject(VaultCrypto.decrypt(password, SHARE_SCOPE, text.removePrefix(SHARE_PREFIX)))
        val label = payload.getString("label")
        val value = payload.getString("value")
        require(label.isNotBlank()) { "The transfer has no secret name." }
        return item(label).put("value", value)
    }
}
