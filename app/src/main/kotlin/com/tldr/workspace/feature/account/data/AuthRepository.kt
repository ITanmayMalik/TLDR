package com.tldr.workspace.feature.account.data

import android.content.Context
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.ClearCredentialException
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.EmailAuthProvider
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthMultiFactorException
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.MultiFactorResolver
import com.google.firebase.auth.TotpMultiFactorGenerator
import com.google.firebase.auth.TotpMultiFactorInfo
import com.google.firebase.auth.TotpSecret
import com.tldr.workspace.R
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await

internal data class AuthAccount(
    val uid: String, val email: String, val passwordAccount: Boolean, val googleAccount: Boolean,
    val verified: Boolean, val hasAuthenticator: Boolean,
    val displayName: String = "",
) {
    /** @return A description that omits personally identifying account details. */
    override fun toString(): String = "AuthAccount"
}

internal enum class WorkspaceAccess { Ready, VerifyEmail, EnrollAuthenticator, Unsupported }

/**
 * Evaluates which entry steps an authenticated Firebase identity still needs.
 * @return Whether Bulletin can open the local workspace.
 */
internal fun AuthAccount.workspaceAccess(): WorkspaceAccess = when {
    passwordAccount && !verified -> WorkspaceAccess.VerifyEmail
    passwordAccount && !hasAuthenticator -> WorkspaceAccess.EnrollAuthenticator
    passwordAccount || googleAccount -> WorkspaceAccess.Ready
    else -> WorkspaceAccess.Unsupported
}

internal sealed interface SignInResult {
    data class Authorized(val account: AuthAccount) : SignInResult
    data class VerifyAuthenticator(val challenge: AuthenticatorChallenge) : SignInResult
}

internal data class FactorChoice(val id: String, val label: String)

/** Holds Firebase's short-lived MFA challenge in memory. */
internal class AuthenticatorChallenge(private val resolver: MultiFactorResolver) {
    val choices = resolver.hints.filterIsInstance<TotpMultiFactorInfo>().map {
        FactorChoice(it.uid, it.displayName ?: "Authenticator")
    }

    /**
     * Completes the Firebase sign-in with the selected authenticator.
     * @param factorId ID of an authenticator already enrolled in Firebase.
     * @param code Current one-time code.
     * @return Firebase's authenticated account.
     */
    suspend fun verify(factorId: String, code: String): AuthAccount {
        require(choices.any { it.id == factorId })
        val assertion = TotpMultiFactorGenerator.getAssertionForSignIn(factorId, code)
        return requireNotNull(resolver.resolveSignIn(assertion).await().user).account()
    }
}

/**
 * Holds an enrollment secret in memory for the current operation.
 * @param user Firebase account enrolling a new authenticator.
 * @param secret Secret returned by Firebase for this enrollment.
 * @param appName Name shown on newly enrolled authenticator entries.
 */
internal class AuthenticatorEnrollment(
    private val user: FirebaseUser, private val secret: TotpSecret, private val appName: String,
) {
    val key: String get() = secret.sharedSecretKey

    /** Launches an installed authenticator with this account's enrollment key. */
    fun openAuthenticator() {
        secret.openInOtpApp(secret.generateQrCodeUrl(user.email ?: "$appName account", appName))
    }

    /**
     * Adds the authenticator to the Firebase account after verifying the first code.
     * @param code Current authenticator code.
     * @return The updated authenticated account.
     */
    suspend fun enroll(code: String): AuthAccount {
        val assertion = TotpMultiFactorGenerator.getAssertionForEnrollment(secret, code)
        user.multiFactor.enroll(assertion, "$appName authenticator").await()
        user.reload().await()
        return user.account()
    }
}

/** Performs Firebase sign-in and credential operations without storing passwords in app state. */
@Singleton
internal class AuthRepository @Inject constructor(@ApplicationContext private val context: Context) {
    private val auth = FirebaseApp.getApps(context).firstOrNull { it.name == FirebaseApp.DEFAULT_APP_NAME }
        ?.let(FirebaseAuth::getInstance)
    private val googleClient = context.getString(R.string.context_google_web_client_id)
    val configured: Boolean get() = auth != null
    val supportsGoogle: Boolean get() = configured && googleClient.isNotBlank()

    /** @return Current Firebase identity, if its first-factor session exists. */
    fun currentAccount(): AuthAccount? = auth?.currentUser?.account()

    /**
     * Observes local Firebase session changes and detaches with its collector.
     * @return Firebase account changes, including sign-out.
     */
    fun observeAccount() = callbackFlow {
        val firebase = requireAuth()
        val listener = FirebaseAuth.AuthStateListener { trySend(it.currentUser?.account()) }
        firebase.addAuthStateListener(listener)
        awaitClose { firebase.removeAuthStateListener(listener) }
    }

    /**
     * Starts an email and password sign-in.
     * @param email Account email address.
     * @param password Password supplied for this request.
     * @return The account or a Firebase-managed MFA challenge.
     */
    suspend fun signIn(email: String, password: String): SignInResult = signIn {
        requireNotNull(requireAuth().signInWithEmailAndPassword(email, password).await().user)
    }

    /**
     * Creates an email and password account.
     * @param email Account email address.
     * @param password New password supplied by the user.
     * @return Account that needs email verification and enrollment.
     */
    suspend fun register(email: String, password: String): AuthAccount =
        requireNotNull(requireAuth().createUserWithEmailAndPassword(email, password).await().user).account()

    /**
     * Uses Android Credential Manager to get a Google token, then exchanges it with Firebase.
     * @param activity Context of the visible Android activity.
     * @return The Firebase account or its MFA challenge.
     */
    suspend fun signInWithGoogle(activity: Context): SignInResult {
        val option = GetSignInWithGoogleOption.Builder(googleClient).build()
        val request = GetCredentialRequest.Builder().addCredentialOption(option).build()
        val credential = CredentialManager.create(activity).getCredential(activity, request).credential
        check(credential is CustomCredential && credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL)
        val token = GoogleIdTokenCredential.createFrom(credential.data).idToken
        return signIn {
            requireNotNull(requireAuth().signInWithCredential(GoogleAuthProvider.getCredential(token, null)).await().user)
        }
    }

    /** Requests an email verification link for the current user. */
    suspend fun sendVerification() {
        requireUser().sendEmailVerification().await()
    }

    /**
     * Reloads the user after they follow the verification link.
     * @return Latest account information, including verified email status.
     */
    suspend fun refresh(): AuthAccount {
        requireUser().reload().await()
        return requireUser().account()
    }

    /** Refreshes the Firestore credentials after email verification and authenticator enrollment. */
    suspend fun refreshIdentityToken() {
        requireUser().getIdToken(true).await()
    }

    /**
     * Requests a password reset link.
     * @param email Address whose account may need a password reset.
     */
    suspend fun resetPassword(email: String) {
        requireAuth().sendPasswordResetEmail(email).await()
    }

    /**
     * Starts authenticator enrollment from a verified Firebase session.
     * @return A Firebase enrollment secret scoped to this operation.
     */
    suspend fun beginEnrollment(): AuthenticatorEnrollment {
        val user = requireUser()
        check(user.isEmailVerified)
        if (user.getIdToken(false).await().claims["email_verified"] != true) {
            user.getIdToken(true).await()
        }
        val session = user.multiFactor.session.await()
        return AuthenticatorEnrollment(user, TotpMultiFactorGenerator.generateSecret(session).await(),
            context.getString(R.string.app_name))
    }

    /** Signs out of Firebase and clears Credential Manager's provider state. */
    suspend fun signOut() {
        auth?.signOut()
        try {
            CredentialManager.create(context).clearCredentialState(ClearCredentialStateRequest())
        } catch (_: ClearCredentialException) {
            // Firebase sign-out already ended the local session.
        }
    }

    /**
     * Translates a Firebase second-factor request into a challenge for the login flow.
     * @param request Firebase sign-in operation.
     * @return Account or pending challenge.
     */
    private suspend fun signIn(request: suspend () -> FirebaseUser): SignInResult = try {
        SignInResult.Authorized(request().account())
    } catch (error: FirebaseAuthMultiFactorException) {
        SignInResult.VerifyAuthenticator(AuthenticatorChallenge(error.resolver))
    }

    /** @return Default Firebase authentication client. */
    private fun requireAuth(): FirebaseAuth = checkNotNull(auth)

    /** @return User whose Firebase session is active. */
    private fun requireUser(): FirebaseUser = checkNotNull(requireAuth().currentUser)
}

/**
 * Reads Firebase provider and enrollment metadata used by Bulletin's account gate.
 * @return Identity and prerequisites without credentials.
 */
private fun FirebaseUser.account(): AuthAccount = AuthAccount(
    uid = uid,
    email = email.orEmpty(),
    passwordAccount = providerData.any { it.providerId == EmailAuthProvider.PROVIDER_ID },
    googleAccount = providerData.any { it.providerId == GoogleAuthProvider.PROVIDER_ID },
    verified = isEmailVerified,
    hasAuthenticator = multiFactor.enrolledFactors.any { it is TotpMultiFactorInfo },
    displayName = displayName.orEmpty(),
)
