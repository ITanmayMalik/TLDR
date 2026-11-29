package com.tldr.workspace.core.preferences

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.tldr.workspace.core.workspace.WorkspaceOwner
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map

private val Context.appearanceStore by preferencesDataStore(name = "appearance")
internal enum class ThemeMode(val label: String) { System("System default"), Light("Light"), Dark("Dark") }

@Singleton
internal class AppearanceStore @Inject constructor(@ApplicationContext context: Context) {
    private val store = context.appearanceStore
    private val selectedTheme = stringPreferencesKey("theme_mode")
    private val preferences = store.data.catch { error ->
        if (error is IOException) emit(emptyPreferences()) else throw error
    }
    val theme = preferences.map { settings ->
        ThemeMode.entries.firstOrNull { it.name == settings[selectedTheme] } ?: ThemeMode.System
    }

    /**
     * Reads the account's display name, including the old device preference for the legacy owner.
     * @param owner Account's local workspace identity.
     * @return Persisted note author for this account.
     */
    fun noteAuthor(owner: WorkspaceOwner) = preferences.map { it[authorName(owner)].orEmpty() }

    /**
     * Stores the device's preferred Bulletin appearance.
     * @param mode Selected light, dark, or system appearance.
     */
    suspend fun setTheme(mode: ThemeMode) {
        store.edit { it[selectedTheme] = mode.name }
    }

    /**
     * Finds the display-name setting for an isolated workspace.
     * @param owner Account whose workspace is open.
     * @return Device preference key.
     */
    private fun authorName(owner: WorkspaceOwner) = stringPreferencesKey(
        if (owner.usesLegacyFiles) "note_author_name" else "note_author_${owner.storageKey}",
    )
}
