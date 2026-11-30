package com.tldr.workspace.feature.account.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.util.Patterns
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.NoCredentialException
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.FirebaseTooManyRequestsException
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.firestore.FirebaseFirestoreException
import com.tldr.workspace.core.preferences.AppearanceStore
import com.tldr.workspace.core.preferences.ThemeMode
import com.tldr.workspace.feature.account.data.AuthAccount
import com.tldr.workspace.feature.account.data.AuthRepository
import com.tldr.workspace.feature.account.data.AuthenticatorChallenge
import com.tldr.workspace.feature.account.data.AuthenticatorEnrollment
import com.tldr.workspace.feature.account.data.FactorChoice
import com.tldr.workspace.feature.account.data.SignInResult
import com.tldr.workspace.feature.account.data.USERNAME_FORMAT_HINT
import com.tldr.workspace.feature.account.data.UsernameRepository
import com.tldr.workspace.feature.account.data.UsernameTakenException
import com.tldr.workspace.feature.account.data.WorkspaceAccess
import com.tldr.workspace.feature.account.data.normalizeUsername
import com.tldr.workspace.feature.account.data.workspaceAccess
import dagger.hilt.android.lifecycle.HiltViewModel
import java.io.IOException
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.channels.Channel
import com.tldr.workspace.feature.account.data.isEmailVerificationReturnLink
import kotlinx.coroutines.launch

internal enum class LoginForm(val title: String) {
    SignIn("Sign in"), Create("Create an account"), Reset("Reset password"),
}

internal sealed interface AuthStep {
    data object Starting : AuthStep
    data object Unconfigured : AuthStep
    data class Login(val form: LoginForm = LoginForm.SignIn) : AuthStep
    class VerifyEmail(val email: String) : AuthStep
    class EnrollAuthenticator(val key: String? = null) : AuthStep
    data class VerifyAuthenticator(val factors: List<FactorChoice>) : AuthStep
    data class CheckingUsername(val account: AuthAccount) : AuthStep
    data class ChooseUsername(val account: AuthAccount, val suggestion: String) : AuthStep
    data class Ready(val account: AuthAccount, val username: String) : AuthStep
}

internal class AuthNotice(val text: String, val error: Boolean)
internal data class AuthState(val step: AuthStep = AuthStep.Starting, val busy: Boolean = false, val notice: AuthNotice? = null)

@HiltViewModel
internal class AuthModel @Inject constructor(
    private val auth: AuthRepository,
    private val appearance: AppearanceStore,
    private val usernames: UsernameRepository,
) : ViewModel() {
    private val mutable = MutableStateFlow(AuthState())
    val state = mutable.asStateFlow()
    val theme = appearance.theme
    val supportsGoogle = auth.supportsGoogle
    val vaultSecurity = com.tldr.workspace.feature.account.data.VaultAccountSecurity(auth)
    private val verificationRequests = Channel<String>(Channel.CONFLATED)
    private val verification = MutableStateFlow<EmailVerificationState?>(null)
    val emailVerification = verification.asStateFlow()
    private var lastVerificationCode: String? = null
    private var verifiedCode: String? = null
    private var verifiedAccountId: String? = null

    /**
     * Queues a clicked verification link after any active sign-in finishes.
     * @param link HTTPS link supplied by Android.
     */
    fun receiveVerificationLink(link: String) {
        if (isEmailVerificationReturnLink(link)) {
            if (auth.currentAccount() != null) checkVerification()
            return
        }
        val code = auth.verificationCode(link) ?: return
        if (lastVerificationCode == code && verification.value != null) return
        verificationRequests.trySend(code)
    }

    /** Closes the email action result. */
    fun dismissEmailVerification() { if (verification.value?.busy != true) verification.value = null }

    /** Retries the current email action after a transient connection failure. */
    fun retryEmailVerification() { lastVerificationCode?.let { verificationRequests.trySend(it) } }

    /** Refreshes security metadata without replacing the open workspace. */
    fun refreshAccountSecurity() {
        val current = mutable.value.step as? AuthStep.Ready ?: return
        val account = auth.currentAccount() ?: return
        if (account.uid == current.account.uid) mutable.update { it.copy(step = current.copy(account = account)) }
    }
    private var challenge: AuthenticatorChallenge? = null
    private var enrollment: AuthenticatorEnrollment? = null

    init {
        show(if (auth.configured) stepFor(auth.currentAccount()) else AuthStep.Unconfigured)
        retryUsername()
        viewModelScope.launch {
            for (code in verificationRequests) {
                state.first { !it.busy }
                lastVerificationCode = code
                verification.value = EmailVerificationState(true, false, "Confirming your email with Bulletin.")
                mutable.update { it.copy(busy = true) }
                try {
                    val result = if (code != verifiedCode) {
                        val verified = auth.verifyEmailCode(code)
                        verifiedCode = code
                        verifiedAccountId = verified.account?.uid
                        verified
                    } else com.tldr.workspace.feature.account.data.VerifiedEmail(
                        auth.currentAccount()?.takeIf { it.uid == verifiedAccountId && it.verified })
                    result.account?.let { openAccount(it) }
                    verification.value = EmailVerificationState(false, false,
                        if (result.account == null) "Your email is verified. Sign in with the verified address to continue."
                        else "Your email is verified. Continue in Bulletin.")
                } catch (error: Exception) {
                    if (error is CancellationException) throw error
                    val transient = error is FirebaseNetworkException || error is IOException ||
                        error is FirebaseFirestoreException
                    verification.value = EmailVerificationState(false, true,
                        if (transient) "Check your connection, then retry this verification."
                        else "This link has expired, was already used, or is invalid. Request a new verification email or check your email status.",
                        retry = transient)
                } finally { mutable.update { it.copy(busy = false) } }
            }
        }
        if (auth.configured) viewModelScope.launch {
            auth.observeAccount().collect { account ->
                val current = mutable.value
                if (!current.busy && current.step !is AuthStep.VerifyAuthenticator) {
                    when {
                        account == null && current.step !is AuthStep.Login -> show(AuthStep.Login())
                        account != null && current.step is AuthStep.Login -> runAuth { openAccount(account) }
                    }
                }
            }
        }
    }

    /**
     * Saves the app's appearance preference.
     * @param mode Chosen palette.
     */
    fun setTheme(mode: ThemeMode) {
        viewModelScope.launch {
            try {
                appearance.setTheme(mode)
            } catch (_: IOException) {
                notify("Could not save the appearance setting.", error = true)
            }
        }
    }

    /** Sends a reset link for the current password account, using its verified address. */
    fun sendAccountPasswordReset() {
        val account = (mutable.value.step as? AuthStep.Ready)?.account ?: return
        if (!account.passwordAccount || !account.verified || account.email.isBlank()) return
        runAuth {
            auth.resetPassword(account.email)
            notify("Password reset email sent.")
        }
    }

    /** Clears feedback from the previous account settings visit. */
    fun clearAccountNotice() {
        if (mutable.value.step is AuthStep.Ready) mutable.update { it.copy(notice = null) }
    }

    /**
     * Switches between sign-in, registration, and password reset forms.
     * @param form Requested form.
     */
    fun selectForm(form: LoginForm) {
        if (!mutable.value.busy && mutable.value.step is AuthStep.Login) show(AuthStep.Login(form))
    }

    /**
     * Validates and submits the currently visible email form.
     * @param form Form the user submitted.
     * @param email Entered account email.
     * @param password Entered password, unused for password resets.
     * @param username Requested permanent username, used when creating an account.
     */
    fun submit(form: LoginForm, email: String, password: String, username: String) {
        if (mutable.value.busy || mutable.value.step != AuthStep.Login(form)) return
        val address = email.trim()
        val requested = normalizeUsername(username)
        val error = when {
            form == LoginForm.Create && requested == null -> USERNAME_FORMAT_HINT
            !Patterns.EMAIL_ADDRESS.matcher(address).matches() -> "Enter a valid email address."
            form == LoginForm.SignIn && password.isEmpty() -> "Enter your password."
            form == LoginForm.Create && password.length < 12 -> "Use at least 12 characters for your password."
            else -> null
        }
        if (error != null) {
            notify(error, error = true)
            return
        }
        runAuth {
            when (form) {
                LoginForm.SignIn -> finish(auth.signIn(address, password))
                LoginForm.Create -> {
                    val account = auth.register(address, password)
                    usernames.rememberRequest(account.uid, checkNotNull(requested))
                    openAccount(account)
                    auth.sendVerification()
                    notify("Verification email sent.")
                }
                LoginForm.Reset -> {
                    try {
                        auth.resetPassword(address)
                    } catch (error: FirebaseAuthException) {
                        if (error.errorCode != "ERROR_USER_NOT_FOUND") throw error
                    }
                    show(AuthStep.Login())
                    notify("If this email has an account, a password reset link was sent.")
                }
            }
        }
    }

    /**
     * Signs in using Android's Google account picker.
     * @param activity Context of the currently visible Android activity.
     */
    fun signInWithGoogle(activity: Context) {
        if (supportsGoogle && mutable.value.step is AuthStep.Login) runAuth { finish(auth.signInWithGoogle(activity)) }
    }

    /** Sends another email verification link. */
    fun resendVerification() = runAuth {
        auth.sendVerification()
        notify("Verification email sent.")
    }

    /** Checks the verification link's result in Firebase. */
    fun checkVerification() = runAuth {
        val account = auth.refresh()
        openAccount(account)
        if (!account.verified) notify("This email is still unverified. Open the link and try again.", error = true)
    }

    /** Rechecks whether the signed-in account already has a username. */
    fun retryUsername() {
        val step = mutable.value.step as? AuthStep.CheckingUsername ?: return
        runAuth { resolveUsername(step.account) }
    }

    /**
     * Validates and submits the new account's permanent username.
     * @param input Username entered in the chooser.
     */
    fun chooseUsername(input: String) {
        val step = mutable.value.step as? AuthStep.ChooseUsername ?: return
        if (mutable.value.busy) return
        val username = normalizeUsername(input)
        if (username == null) {
            notify(USERNAME_FORMAT_HINT, error = true)
            return
        }
        runAuth {
            usernames.rememberRequest(step.account.uid, username)
            assignUsername(step.account, username)
        }
    }

    /** Starts enrollment and presents the short-lived authenticator key. */
    fun beginAuthenticator() = runAuth {
        val pending = auth.beginEnrollment()
        enrollment = pending
        show(AuthStep.EnrollAuthenticator(pending.key))
    }

    /** Opens the setup key in an installed authenticator app when available. */
    fun openAuthenticator() {
        try {
            enrollment?.openAuthenticator()
        } catch (_: ActivityNotFoundException) {
            notify("Open your authenticator app and enter the setup key manually.")
        }
    }

    /**
     * Verifies enrollment or resolves a sign-in challenge with a six-digit code.
     * @param selectedFactor Chosen enrolled authenticator when signing in.
     * @param code Entered one-time code.
     */
    fun verifyAuthenticator(selectedFactor: String?, code: String) {
        if (mutable.value.busy) return
        if (code.length != 6 || code.any { it !in '0'..'9' }) {
            notify("Enter the six-digit code from your authenticator.", error = true)
            return
        }
        val pendingSetup = enrollment
        val pendingChallenge = challenge
        runAuth {
            val account = when {
                pendingChallenge != null && selectedFactor != null -> pendingChallenge.verify(selectedFactor, code)
                pendingSetup != null -> pendingSetup.enroll(code)
                else -> return@runAuth
            }
            auth.approveVaultDevice()
            enrollment = null
            challenge = null
            openAccount(account)
        }
    }

    /** Drops any pending factors and returns to sign-in. */
    fun signOut() = runAuth {
        enrollment = null
        challenge = null
        show(AuthStep.Login())
        auth.signOut()
    }

    /**
     * Routes successful sign-in or presents Firebase's second-factor challenge.
     * @param result The Firebase first-factor result.
     */
    private suspend fun finish(result: SignInResult) {
        when (result) {
            is SignInResult.Authorized -> openAccount(result.account)
            is SignInResult.VerifyAuthenticator -> {
                val pending = result.challenge
                if (pending.choices.isEmpty()) {
                    show(AuthStep.Login())
                    notify("This account has no supported authenticator. Contact the account administrator.", error = true)
                } else {
                    challenge = pending
                    show(AuthStep.VerifyAuthenticator(pending.choices))
                }
            }
        }
    }

    /**
     * Determines the next required stage of sign-in.
     * @param account Current Firebase identity.
     * @return A username check, a verification step, or the login form.
     */
    private fun stepFor(account: AuthAccount?): AuthStep {
        if (account == null) return AuthStep.Login()
        return when (account.workspaceAccess()) {
            WorkspaceAccess.Ready -> AuthStep.CheckingUsername(account)
            WorkspaceAccess.VerifyEmail -> AuthStep.VerifyEmail(account.email)
            WorkspaceAccess.EnrollAuthenticator -> AuthStep.EnrollAuthenticator()
            WorkspaceAccess.Unsupported -> AuthStep.Login()
        }
    }

    /**
     * Applies verification requirements before starting username enrollment.
     * @param account Current Firebase identity.
     */
    private suspend fun openAccount(account: AuthAccount) {
        val next = stepFor(account)
        show(next)
        if (next is AuthStep.CheckingUsername) resolveUsername(account)
    }

    /**
     * Restores the existing username or prompts for a permanent one.
     * @param account Verified Firebase identity.
     */
    private suspend fun resolveUsername(account: AuthAccount) {
        val existing = usernames.find(account.uid)
        if (existing != null) {
            show(AuthStep.Ready(account, existing))
            return
        }
        val requested = usernames.requested(account.uid)
        show(AuthStep.ChooseUsername(account, requested.orEmpty()))
        if (requested != null) assignUsername(account, requested)
    }

    /**
     * Refreshes the verified identity and claims the username before entering the workspace.
     * @param account Verified Firebase identity.
     * @param username Validated requested username.
     */
    private suspend fun assignUsername(account: AuthAccount, username: String) {
        auth.refreshIdentityToken()
        show(AuthStep.Ready(account, usernames.claim(account.uid, username)))
    }

    /**
     * Changes the visible auth stage.
     * @param step Next stage.
     */
    private fun show(step: AuthStep) { mutable.update { it.copy(step = step, notice = null) } }

    /**
     * Presents an accessible auth message without exposing backend details.
     * @param text Message shown to the user.
     * @param error Whether the operation was rejected.
     */
    private fun notify(text: String, error: Boolean = false) {
        mutable.update { it.copy(notice = AuthNotice(text, error)) }
    }

    /**
     * Runs an auth action while preventing double submission.
     * @param action Operation for the current stage.
     */
    private fun runAuth(action: suspend () -> Unit) {
        if (mutable.value.busy || !auth.configured) return
        mutable.update { it.copy(busy = true, notice = null) }
        viewModelScope.launch {
            try {
                action()
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                if (error !is GetCredentialCancellationException) notify(authMessage(error), error = true)
            } finally {
                mutable.update { it.copy(busy = false) }
            }
        }
    }
}

/**
 * Maps authentication failures to actionable messages without disclosing raw server responses.
 * @param error Authentication operation failure.
 * @return Short user-facing message.
 */
private fun authMessage(error: Exception): String = when (error) {
    is UsernameTakenException -> "That username is already taken. Choose another."
    is FirebaseNetworkException -> "Check your connection and try again."
    is FirebaseFirestoreException -> when (error.code) {
        FirebaseFirestoreException.Code.UNAVAILABLE, FirebaseFirestoreException.Code.DEADLINE_EXCEEDED ->
            "Check your connection and try again."
        else -> "Could not confirm your username. Try again."
    }
    is FirebaseTooManyRequestsException -> "Too many attempts. Wait a moment and try again."
    is NoCredentialException -> "No Google account is available. Add one to your device or use email."
    is FirebaseAuthException -> when (error.errorCode) {
        "ERROR_INVALID_CREDENTIAL", "ERROR_WRONG_PASSWORD", "ERROR_USER_NOT_FOUND" -> "Check your email and password and try again."
        "ERROR_INVALID_VERIFICATION_CODE" -> "That code was rejected. Try the current code from your authenticator."
        "ERROR_SESSION_EXPIRED", "ERROR_INVALID_MULTI_FACTOR_SESSION",
        "ERROR_REQUIRES_RECENT_LOGIN" -> "This sign-in session expired. Sign in again to continue."
        "ERROR_EMAIL_ALREADY_IN_USE", "ERROR_ACCOUNT_EXISTS_WITH_DIFFERENT_CREDENTIAL" ->
            "Try signing in with the method already used for this email."
        "ERROR_WEAK_PASSWORD" -> "Choose a stronger password and try again."
        "ERROR_OPERATION_NOT_ALLOWED", "ERROR_ADMIN_RESTRICTED_OPERATION" ->
            "This sign-in method is unavailable. Contact the workspace administrator."
        else -> "Could not complete this step. Try again."
    }
    else -> "Could not complete this step. Try again."
}
