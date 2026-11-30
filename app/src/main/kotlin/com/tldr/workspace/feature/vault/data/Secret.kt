package com.tldr.workspace.feature.vault.data

internal enum class SecretEnvironment(val label: String) { Development("Dev"), Production("Prod") }
internal data class Secret(
    val id: String,
    val label: String,
    val value: String,
    val environment: SecretEnvironment,
) {
    /**
     * Describes the record without printing vault contents.
     * @return Redacted diagnostic representation.
     */
    override fun toString(): String = "Secret(environment=$environment)"
}
internal data class SecretDraft(
    val id: String?,
    val label: String,
    val value: String,
    val environment: SecretEnvironment,
) {
    /**
     * Describes the pending change without printing its contents.
     * @return Redacted diagnostic representation.
     */
    override fun toString(): String = "SecretDraft(environment=$environment)"
}
