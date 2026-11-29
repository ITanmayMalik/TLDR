package com.tldr.workspace.feature.vault.ui

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PersistableBundle
import android.os.SystemClock
import androidx.annotation.MainThread
import com.tldr.workspace.R
import java.util.UUID

/** Marks copied secrets as sensitive and clears only the clip created by Context. */
internal object SensitiveClipboard {
    private const val CLIP_ID = "com.tldr.workspace.clip_id"
    private const val EXPIRY_MS = 30_000L
    private val handler = Handler(Looper.getMainLooper())
    private var pending: ExpiringClip? = null
    private data class ExpiringClip(val id: String, val expiresAt: Long)

    /**
     * Copies a secret with a redacted preview and schedules expiration.
     * @param context Application or foreground Activity context.
     * @param value Plaintext explicitly selected for copying.
     * @return Whether Android accepted the clip.
     */
    @MainThread
    fun copy(context: Context, value: String): Boolean {
        val app = context.applicationContext
        val manager = app.getSystemService(ClipboardManager::class.java) ?: return false
        val id = UUID.randomUUID().toString()
        val clip = ClipData.newPlainText(app.getString(R.string.vault_clip_label), value)
        clip.description.extras = PersistableBundle().apply {
            val sensitiveKey = if (Build.VERSION.SDK_INT >= 33) ClipDescription.EXTRA_IS_SENSITIVE
                else "android.content.extra.IS_SENSITIVE"
            putBoolean(sensitiveKey, true)
            putString(CLIP_ID, id)
        }
        if (runCatching { manager.setPrimaryClip(clip) }.isFailure) return false
        pending = ExpiringClip(id, SystemClock.elapsedRealtime() + EXPIRY_MS)
        handler.postDelayed({ clearIfExpired(app) }, EXPIRY_MS)
        return true
    }

    /**
     * Clears the expired Context copy when Android permits clipboard access.
     * @param context Application or foreground Activity context.
     */
    @MainThread
    fun clearIfExpired(context: Context) {
        val clip = pending ?: return
        if (SystemClock.elapsedRealtime() < clip.expiresAt) return
        val manager = context.getSystemService(ClipboardManager::class.java) ?: return
        val description = runCatching { manager.primaryClipDescription }.getOrNull() ?: return
        if (description.extras?.getString(CLIP_ID) == clip.id && runCatching { manager.clearPrimaryClip() }.isFailure) return
        pending = null
    }

    /**
     * Reads a plain-text clip after a user explicitly requests dotenv paste.
     * @param context Foreground Activity context.
     * @return Clipboard text, or null if it is inaccessible or empty.
     */
    @MainThread
    fun pasteDotEnv(context: Context): String? = runCatching {
        context.getSystemService(ClipboardManager::class.java)?.primaryClip
            ?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text?.toString()?.takeUnless { it.isBlank() }
    }.getOrNull()
}
