package com.tldr.workspace.core.workspace

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton

private val Context.workspaceOwners by preferencesDataStore(name = "workspace_accounts")
private val legacyOwner = stringPreferencesKey("legacy_owner")

internal data class WorkspaceOwner(val storageKey: String, val usesLegacyFiles: Boolean) {
    val databaseName: String get() = if (usesLegacyFiles) "workspace.db" else "workspace-$storageKey.db"
}

/** Associates the existing on-device workspace with its first fully authenticated account. */
@Singleton
internal class WorkspaceOwnerStore @Inject constructor(@ApplicationContext context: Context) {
    private val store = context.workspaceOwners

    /**
     * Resolves the private local storage for a Firebase account.
     * @param uid Firebase user identifier after all required sign-in steps.
     * @return Stable account-specific storage location.
     */
    suspend fun open(uid: String): WorkspaceOwner {
        require(uid.isNotBlank())
        val key = MessageDigest.getInstance("SHA-256").digest(uid.toByteArray(Charsets.UTF_8)).joinToString("") {
            "%02x".format(it.toInt() and 0xff)
        }
        val settings = store.edit { if (it[legacyOwner] == null) it[legacyOwner] = key }
        return WorkspaceOwner(key, settings[legacyOwner] == key)
    }
}
