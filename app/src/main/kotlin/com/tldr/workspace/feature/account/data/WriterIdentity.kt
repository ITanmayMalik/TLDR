package com.tldr.workspace.feature.account.data

/**
 * Chooses the display identity attached to chat, notes, and work activity for the signed-in account.
 * Uses the saved display name when set, otherwise the permanent username—never the email prefix.
 * @param preferredName Optional display name saved in Bulletin.
 * @param username Permanent Bulletin username for the signed-in account.
 * @return The display name, username, or a safe fallback.
 */
internal fun AuthAccount.writerName(preferredName: String, username: String = ""): String =
    preferredName.trim()
        .ifBlank { username.trim() }
        .ifBlank { "Bulletin user" }
