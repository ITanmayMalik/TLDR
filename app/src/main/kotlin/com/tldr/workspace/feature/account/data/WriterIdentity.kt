package com.tldr.workspace.feature.account.data

/**
 * Chooses the name attached to notes written or imported by the signed-in account.
 * @param preferredName Optional display name saved in Bulletin.
 * @return The saved name, Firebase profile name, or a fallback without the email domain.
 */
internal fun AuthAccount.writerName(preferredName: String): String =
    preferredName.trim().ifBlank { displayName.trim() }
        .ifBlank { email.substringBefore('@', missingDelimiterValue = "").trim() }
        .ifBlank { "Bulletin user" }
