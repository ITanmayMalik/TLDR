package com.tldr.workspace.feature.vault.data

import com.tldr.workspace.core.workspace.value
import org.json.JSONObject

/**
 * Exports a secret in the existing encrypted transfer format.
 * @param secret Secret to share.
 * @param password Transfer password.
 * @return Encrypted transfer text.
 */
internal fun exportSecret(secret: Secret, password: CharArray): String =
    VaultStore.export(JSONObject().put("name", secret.label).put("value", secret.value), password)

/**
 * Authenticates and reads a transferred secret.
 * @param transfer Encrypted transfer text.
 * @param password Transfer password.
 * @return The decrypted secret.
 */
internal fun decodeSecret(transfer: String, password: CharArray): Secret = VaultStore.importTransfer(transfer, password).toSecret()

/**
 * Converts a vault entry to its typed representation.
 * @return A decrypted secret record.
 */
internal fun JSONObject.toSecret(): Secret = Secret(
    value("id"), value("name"), value("value"),
    secretEnvironment(value("environment")),
)

/**
 * Resolves older staging entries into Dev while preserving production classification.
 * @param stored Environment stored inside an encrypted envelope.
 * @return Dev or Prod.
 */
internal fun secretEnvironment(stored: String): SecretEnvironment =
    if (stored == SecretEnvironment.Production.name) SecretEnvironment.Production else SecretEnvironment.Development
