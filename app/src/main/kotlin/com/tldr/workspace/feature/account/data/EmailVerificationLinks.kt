package com.tldr.workspace.feature.account.data

import java.net.URI
import java.net.URLDecoder

internal const val EMAIL_LINK_HOST = "context-haveitall.web.app"
private val emailLinkHosts = setOf(EMAIL_LINK_HOST, "context-haveitall.firebaseapp.com")
private val emailLinkPaths = setOf("/__/auth/links", "/__/auth/action")

/**
 * Recognizes the return link after verification on a different device or browser.
 * @param link Incoming HTTPS URL.
 * @return Whether the link belongs to Bulletin's verification return page.
 */
internal fun isEmailVerificationReturnLink(link: String): Boolean = runCatching {
    val uri = URI(link)
    uri.scheme == "https" && uri.host == EMAIL_LINK_HOST && uri.path == "/auth/verified" &&
        uri.userInfo == null && uri.port in setOf(-1, 443)
}.getOrDefault(false)

/**
 * Extracts only this project's email-verification code from a Firebase Hosting link.
 * @param link Incoming HTTPS URL, possibly wrapping the Firebase email action URL.
 * @param apiKey API key belonging to the installed Firebase configuration.
 * @return An action code or null for malformed, foreign, or other email action links.
 */
internal fun emailVerificationCode(link: String, apiKey: String): String? = runCatching {
    var value = link
    repeat(4) {
        val uri = URI(value)
        if (uri.scheme != "https" || uri.host !in emailLinkHosts || uri.path !in emailLinkPaths ||
            uri.userInfo != null || uri.port !in setOf(-1, 443)) return null
        val entries = uri.rawQuery.orEmpty().split('&').filter(String::isNotEmpty).map { part ->
            URLDecoder.decode(part.substringBefore('='), "UTF-8") to URLDecoder.decode(part.substringAfter('=', ""), "UTF-8")
        }
        if (entries.map { it.first }.distinct().size != entries.size) return null
        val query = entries.toMap()
        val nested = query["link"] ?: query["deep_link_id"]
        if (nested != null) value = nested
        else {
            if (query["mode"] != "verifyEmail" || query["apiKey"] != apiKey) return null
            return query["oobCode"]?.takeIf { code ->
                code.length in 1..2048 && code.all { it.isLetterOrDigit() || it in "-_" }
            }
        }
    }
    null
}.getOrNull()
