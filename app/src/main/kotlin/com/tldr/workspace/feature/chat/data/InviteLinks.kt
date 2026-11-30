package com.tldr.workspace.feature.chat.data

import android.net.Uri
import java.net.URI
import java.util.Locale
import java.util.UUID

internal const val INVITE_HOST = "context-haveitall.web.app"
private val JOIN_URL_PATTERN = Regex("""https://context-haveitall\.web\.app/join[^\s<>"]*""", RegexOption.IGNORE_CASE)

/**
 * Creates the temporary join page for an email-bound invitation.
 * @param code Existing single-use invitation ID.
 * @return HTTPS invitation URL.
 */
internal fun inviteLink(code: String): String =
    Uri.Builder().scheme("https").authority(INVITE_HOST).path("/join").appendQueryParameter("code", code).build().toString()

/**
 * Extracts a canonical invitation code from either a raw code, a join link, or shared message text.
 * @param input User-pasted invite code or Bulletin join URL.
 * @return Canonical lowercase UUID, or null when invalid.
 */
internal fun parseInviteCode(input: String): String? {
    val trimmed = input.trim()
    canonicalUuid(trimmed)?.let { return it }
    val match = JOIN_URL_PATTERN.find(trimmed)?.value ?: return null
    val uri = runCatching { URI(match.trimEnd('.', ',', ';', ')')) }.getOrNull() ?: return null
    if (!uri.scheme.equals("https", ignoreCase = true) || !uri.host.equals(INVITE_HOST, ignoreCase = true) || uri.path != "/join") {
        return null
    }
    val code = uri.rawQuery?.split('&')?.firstNotNullOfOrNull { param ->
        val parts = param.split('=', limit = 2)
        if (parts.size == 2 && parts[0] == "code") parts[1] else null
    } ?: return null
    return canonicalUuid(code)
}

/**
 * Validates a join intent before retaining it through account creation or sign-in.
 * @param uri URL supplied by Android.
 * @return Canonical invitation ID or null for unrelated or malformed input.
 */
internal fun readInviteLink(uri: Uri?): String? {
    if (uri == null || uri.scheme != "https" || uri.host != INVITE_HOST || uri.path != "/join") return null
    val code = uri.getQueryParameter("code") ?: return null
    return canonicalUuid(code)?.takeIf { it == code }
}

private fun canonicalUuid(raw: String): String? {
    val normalized = raw.trim().lowercase(Locale.ROOT)
    return runCatching { UUID.fromString(normalized).toString() }.getOrNull()?.takeIf { it == normalized }
}
