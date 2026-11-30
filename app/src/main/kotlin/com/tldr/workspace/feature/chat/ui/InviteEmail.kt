package com.tldr.workspace.feature.chat.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.tldr.workspace.feature.chat.data.inviteLink

/**
 * Opens a temporary invitation draft in the user's email app.
 * @param context Foreground Android context.
 * @param address Recipient tied to this invitation.
 * @param code Single-use invitation ID.
 * @return Whether an email app opened the draft.
 */
internal fun composeInviteEmail(context: Context, address: String, code: String): Boolean {
    val link = inviteLink(code)
    val text = "You’re invited to join my project on Bulletin.\n\nJoin Bulletin\n$link\n\n" +
        "Open this link with Bulletin installed. Sign in or create an account with this email address to join.\n\n" +
        "Website signup is coming soon. Your invitation expires in six days."
    val html = """<p>You’re invited to join my project on Bulletin.</p>
        <p><a href="$link" style="display:inline-block;background:#c9eb84;color:#243207;padding:14px 24px;border-radius:12px;text-decoration:none;font-weight:bold">Join Bulletin</a></p>
        <p>Open the link with Bulletin installed. Sign in or create an account with this email address to join.</p>
        <p>Website signup is coming soon. Ask the owner for the Android testing APK. This invitation expires in six days.</p>"""
    val email = Intent(Intent.ACTION_SENDTO).apply {
        data = Uri.fromParts("mailto", address.trim(), null)
        putExtra(Intent.EXTRA_SUBJECT, "You’re invited to a project on Bulletin")
        putExtra(Intent.EXTRA_TEXT, text)
        putExtra(Intent.EXTRA_HTML_TEXT, html)
    }
    return runCatching { context.startActivity(email) }.isSuccess
}
