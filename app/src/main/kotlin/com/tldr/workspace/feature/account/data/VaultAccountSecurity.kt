package com.tldr.workspace.feature.account.data

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal data class VaultSecurityState(
    val busy: Boolean = false, val enrollmentKey: String? = null, val factors: List<FactorChoice> = emptyList(),
    val error: String? = null, val completed: Boolean = false,
) {
    /** @return A diagnostic label that omits enrollment keys and account details. */
    override fun toString(): String = "VaultSecurityState"
}

/** Owns one Firebase reauthentication or authenticator enrollment without retaining passwords. */
internal class VaultAccountSecurity(private val auth: AuthRepository) {
    private val mutable = MutableStateFlow(VaultSecurityState())
    val state = mutable.asStateFlow()
    private var enrollment: AuthenticatorEnrollment? = null
    private var challenge: AuthenticatorChallenge? = null
    private var uid: String? = null

    /** Clears temporary second-factor state when the dialog is dismissed. */
    fun reset() {
        enrollment = null
        challenge = null
        uid = auth.currentAccount()?.uid
        mutable.value = VaultSecurityState()
    }

    /** @return Whether the current installation has a matching authenticator approval. */
    suspend fun approved(): Boolean = auth.vaultDeviceApproved()

    /**
     * Obtains a recent password session before enrollment or a fresh TOTP challenge.
     * @param password Current account password, erased by the caller.
     */
    suspend fun password(password: String) = run {
        accept(auth.reauthenticatePassword(password))
    }

    /**
     * Obtains a recent Google session for the current account.
     * @param context Activity hosting Android's credential picker.
     */
    suspend fun google(context: Context) = run { accept(auth.reauthenticateGoogle(context)) }

    /** Opens the authenticator with the current enrollment. */
    fun openAuthenticator() { enrollment?.openAuthenticator() }

    /**
     * Validates a code with Firebase and approves this installation after success.
     * @param factor Selected enrolled authenticator, or null during enrollment.
     * @param code Six-digit authenticator value.
     */
    suspend fun verify(factor: String?, code: String) = run {
        require(code.length == 6 && code.all { it in '0'..'9' })
        val account = enrollment?.enroll(code) ?: checkNotNull(challenge).verify(checkNotNull(factor), code)
        check(account.uid == uid && account.hasAuthenticator)
        auth.approveVaultDevice()
        mutable.value = VaultSecurityState(completed = true)
        enrollment = null
        challenge = null
    }

    /**
     * Moves a reauthenticated account to enrollment or its challenge.
     * @param result Firebase result for the current identity.
     */
    private suspend fun accept(result: SignInResult) {
        when (result) {
            is SignInResult.VerifyAuthenticator -> {
                challenge = result.challenge
                check(result.challenge.choices.isNotEmpty())
                mutable.value = VaultSecurityState(factors = result.challenge.choices)
            }
            is SignInResult.Authorized -> {
                check(result.account.uid == uid)
                check(!result.account.hasAuthenticator) { "Firebase did not request the enrolled second factor." }
                enrollment = auth.beginEnrollment()
                mutable.value = VaultSecurityState(enrollmentKey = checkNotNull(enrollment).key)
            }
        }
    }

    /**
     * Serializes an interactive security request and exposes a safe failure message.
     * @param operation Firebase security operation.
     */
    private suspend fun run(operation: suspend () -> Unit) {
        if (mutable.value.busy) return
        mutable.value = mutable.value.copy(busy = true, error = null)
        try { operation() }
        catch (error: Exception) {
            if (error is CancellationException) throw error
            mutable.value = mutable.value.copy(error = "Verification failed. Check your credentials or use the latest authenticator code.")
        } finally { mutable.value = mutable.value.copy(busy = false) }
    }
}
