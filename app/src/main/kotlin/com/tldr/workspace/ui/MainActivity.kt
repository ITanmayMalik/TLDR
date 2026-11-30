package com.tldr.workspace.ui

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.tldr.workspace.feature.chat.data.readInviteLink
import androidx.core.content.IntentCompat
import androidx.core.view.WindowCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tldr.workspace.app.WorkspaceApp
import com.tldr.workspace.app.WorkspaceModel
import com.tldr.workspace.core.design.TldrTheme
import com.tldr.workspace.core.design.usesDarkPalette
import com.tldr.workspace.core.preferences.ThemeMode
import com.tldr.workspace.feature.account.ui.AuthModel
import com.tldr.workspace.feature.account.ui.AuthPage
import com.tldr.workspace.feature.account.ui.AuthStep
import com.tldr.workspace.feature.account.ui.EmailVerificationDialog
import com.tldr.workspace.feature.vault.ui.SensitiveClipboard
import dagger.hilt.android.AndroidEntryPoint
import com.tldr.workspace.feature.chat.data.ChatRepository
import javax.inject.Inject

internal data class IncomingNote(
    val uri: Uri?, val title: String, val text: String, val bug: Boolean, val deviceDetails: String,
)

@AndroidEntryPoint
class MainActivity : FragmentActivity() {
    @Inject internal lateinit var chat: ChatRepository
    private val auth: AuthModel by viewModels()
    private var activeWorkspace: WorkspaceModel? = null
    private var incoming by mutableStateOf<IncomingNote?>(null)
    private var invitation by mutableStateOf<String?>(null)

    /**
     * Connects Android lifecycle, share intents, and window protection to Compose.
     * @param savedInstanceState Previously saved activity state.
     */
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        if (savedInstanceState == null || savedInstanceState.getBoolean("sharePending")) acceptIntent(intent)
        invitation = savedInstanceState?.getString("pendingInvite") ?: readInviteLink(intent.data)
        if (intent.action == Intent.ACTION_VIEW) intent.data?.let { auth.receiveVerificationLink(it.toString()) }
        setContent {
            val session by auth.state.collectAsStateWithLifecycle()
            val theme by auth.theme.collectAsStateWithLifecycle(initialValue = ThemeMode.System)
            val verification by auth.emailVerification.collectAsStateWithLifecycle()
            val dark = usesDarkPalette(theme)
            SideEffect {
                val controller = WindowCompat.getInsetsController(window, window.decorView)
                controller.isAppearanceLightStatusBars = !dark
                controller.isAppearanceLightNavigationBars = !dark
            }
            TldrTheme(theme) {
                val ready = session.step as? AuthStep.Ready
                if (ready == null) {
                    SideEffect { protectWindow(true) }
                    AuthPage(session, auth, theme)
                } else key(ready.account.uid) {
                    val uid = ready.account.uid
                    val model = remember(uid) {
                        ViewModelProvider(this@MainActivity)["workspace:$uid", WorkspaceModel::class.java]
                    }
                    DisposableEffect(model) {
                        activeWorkspace = model
                        model.openAccount(uid)
                        onDispose {
                            model.pauseCloudSync()
                            model.lockVault()
                            if (activeWorkspace === model) activeWorkspace = null
                        }
                    }
                    WorkspaceApp(
                        model, incoming, { incoming = null }, ::shareEncrypted, ::protectWindow,
                        theme, auth, ready.account, ready.username, chat,
                        signOut = { incoming = null; model.pauseCloudSync(); model.lockVault(); auth.signOut() },
                        inviteCode = invitation, consumeInvite = { invitation = null },
                    )
                }
                verification?.let { EmailVerificationDialog(it, auth::dismissEmailVerification, auth::retryEmailVerification) }
            }
        }
    }

    /**
     * Handles another note shared into the current activity.
     * @param intent Newly delivered Android intent.
     */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        acceptIntent(intent)
        readInviteLink(intent.data)?.let { invitation = it }
        if (intent.action == Intent.ACTION_VIEW) intent.data?.let { auth.receiveVerificationLink(it.toString()) }
    }

    /**
     * Retains whether the Android share is still awaiting a decision.
     * @param outState Activity state bundle written by Android.
     */
    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean("sharePending", incoming != null)
        outState.putString("pendingInvite", invitation)
        super.onSaveInstanceState(outState)
    }

    /** Discards the unlocked vault whenever the app leaves the foreground. */
    override fun onStop() {
        activeWorkspace?.lockVault()
        super.onStop()
    }

    /**
     * Clears a timed-out sensitive clipboard copy after Android restores clipboard access.
     * @param hasFocus Whether this activity now owns window focus.
     */
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) SensitiveClipboard.clearIfExpired(this)
    }

    /**
     * Extracts an incoming text or document share.
     * @param intent Android share intent.
     */
    private fun acceptIntent(intent: Intent) {
        if (intent.action != Intent.ACTION_SEND) return
        val uri = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
        val text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString().orEmpty()
        if (uri != null || text.isNotBlank()) {
            val title = intent.getStringExtra(Intent.EXTRA_SUBJECT).orEmpty().ifBlank { "Shared note" }
            val image = intent.type?.startsWith("image/") == true && uri != null
            val stackTrace = uri == null && Regex("(?m)^\\s*at\\s+[\\w.$]+\\(").containsMatchIn(text)
            val metrics = resources.displayMetrics
            val details = "Model: ${Build.MANUFACTURER} ${Build.MODEL}\nAndroid: ${Build.VERSION.RELEASE}\nDisplay: ${metrics.widthPixels} × ${metrics.heightPixels}"
            incoming = IncomingNote(uri, title, text, image || stackTrace, details)
        }
    }

    /**
     * Enables or clears the vault's screenshot protection.
     * @param secure Whether the current destination contains a vault.
     */
    private fun protectWindow(secure: Boolean) {
        if (secure) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }

    /**
     * Opens the system share sheet with ciphertext.
     * @param transfer Encrypted transfer string.
     */
    private fun shareEncrypted(transfer: String) {
        val outgoing = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, transfer)
        startActivity(Intent.createChooser(outgoing, "Share encrypted secret"))
    }
}
