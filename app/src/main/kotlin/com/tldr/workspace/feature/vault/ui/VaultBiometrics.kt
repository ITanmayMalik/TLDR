package com.tldr.workspace.feature.vault.ui

import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import kotlin.coroutines.cancellation.CancellationException
import kotlin.coroutines.resume
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

internal enum class VaultBiometricResult { Verified, UsePassword, Dismissed }
internal sealed interface VaultPromptResult {
    class Authorized(val cipher: Cipher) : VaultPromptResult
    data object UsePassword : VaultPromptResult
    data object Dismissed : VaultPromptResult
}

/** Requires per-use strong biometrics for secret disclosure when enabled on this device. */
internal class VaultBiometrics(private val activity: FragmentActivity) {
    /**
     * Checks for strong, enrolled biometric authenticators on this device.
     * @return Whether biometric authorization is available.
     */
    fun available(): Boolean = BiometricManager.from(activity)
        .canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG) == BiometricManager.BIOMETRIC_SUCCESS

    /**
     * Checks the project-specific opt-in.
     * @param projectId Stable project ID.
     * @return Whether the hardware-backed authorization key is configured.
     */
    suspend fun enabled(projectId: String): Boolean = withContext(Dispatchers.IO) {
        runCatching { keyStore().containsAlias(alias(projectId)) }.getOrDefault(false)
    }

    /**
     * Revokes biometric authorization for this project's local vault.
     * @param projectId Stable project ID.
     * @return Whether the key was removed or already absent.
     */
    suspend fun disable(projectId: String): Boolean = withContext(Dispatchers.IO) {
        runCatching { keyStore().deleteEntry(alias(projectId)) }.isSuccess
    }

    /**
     * Authenticates a cryptographic operation before allowing disclosure.
     * @param projectId Project that owns the authorization key.
     * @param reason Description shown in the system prompt.
     * @param enrollment Whether to create a new key for the opt-in.
     * @param allowPasswordFallback Whether the prompt may offer password confirmation.
     * @return Verified, declined, or eligible for password confirmation.
     */
    suspend fun authenticate(
        projectId: String, reason: String, enrollment: Boolean = false, allowPasswordFallback: Boolean = true,
    ): VaultBiometricResult {
        if (!available()) return VaultBiometricResult.UsePassword
        var verified = false
        return try {
            val cipher = withContext(Dispatchers.IO) {
                val key = if (enrollment) generateKey(projectId)
                    else keyStore().getKey(alias(projectId), null) as? SecretKey
                if (key == null) null
                else Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key) }
            } ?: return VaultBiometricResult.UsePassword
            val result = when (val authorization = activity.authorizeVaultCipher(reason, cipher, allowPasswordFallback)) {
                is VaultPromptResult.Authorized -> withContext(Dispatchers.IO) {
                    authorization.cipher.doFinal(ByteArray(0)).fill(0)
                    VaultBiometricResult.Verified
                }
                VaultPromptResult.UsePassword -> VaultBiometricResult.UsePassword
                VaultPromptResult.Dismissed -> VaultBiometricResult.Dismissed
            }
            verified = result == VaultBiometricResult.Verified
            result
        } catch (error: CancellationException) {
            throw error
        } catch (_: KeyPermanentlyInvalidatedException) {
            disable(projectId)
            VaultBiometricResult.UsePassword
        } catch (_: Exception) {
            VaultBiometricResult.UsePassword
        } finally {
            if (enrollment && !verified) withContext(NonCancellable) { disable(projectId) }
        }
    }

    /**
     * Generates a local key requiring authorization on every operation.
     * @param projectId Project that owns the key.
     * @return Key material managed by Android Keystore.
     */
    private fun generateKey(projectId: String): SecretKey {
        val spec = KeyGenParameterSpec.Builder(alias(projectId), KeyProperties.PURPOSE_ENCRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setUserAuthenticationRequired(true)
            .setInvalidatedByBiometricEnrollment(true)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            spec.setUserAuthenticationParameters(0, KeyProperties.AUTH_BIOMETRIC_STRONG)
        }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(spec.build())
        }.generateKey()
    }

    /**
     * Opens the Android system key store.
     * @return Initialized Android Keystore instance.
     */
    private fun keyStore(): KeyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    /**
     * Names one project's biometric authorization key.
     * @param projectId Stable project ID.
     * @return Project-specific Keystore alias.
     */
    private fun alias(projectId: String): String = "tldr.vault.disclosure.$projectId"
}

/**
 * Requests a strong biometric for a single Keystore operation.
 * @param reason Description shown in the Android prompt.
 * @param cipher Operation requiring biometric authorization.
 * @param allowPasswordFallback Whether to offer a password route after cancellation.
 * @return Authorized cipher, cancellation, or a request to use the password.
 */
internal suspend fun FragmentActivity.authorizeVaultCipher(
    reason: String, cipher: Cipher, allowPasswordFallback: Boolean = true,
): VaultPromptResult =
    withContext(Dispatchers.Main.immediate) {
        suspendCancellableCoroutine { run ->
            val executor = ContextCompat.getMainExecutor(this@authorizeVaultCipher)
            val prompt = BiometricPrompt(this@authorizeVaultCipher, executor, object : BiometricPrompt.AuthenticationCallback() {
                /**
                 * Returns the Keystore operation Android authorized.
                 * @param result Authentication result containing the approved cipher.
                 */
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    if (!run.isActive) return
                    val approved = result.cryptoObject?.cipher
                    run.resume(if (approved == null) VaultPromptResult.UsePassword else VaultPromptResult.Authorized(approved))
                }

                /**
                 * Distinguishes dismissal from password fallback.
                 * @param errorCode Android biometric error code.
                 * @param errString Android biometric error description.
                 */
                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    if (!run.isActive) return
                    run.resume(when (errorCode) {
                        BiometricPrompt.ERROR_CANCELED, BiometricPrompt.ERROR_USER_CANCELED -> VaultPromptResult.Dismissed
                        else -> if (allowPasswordFallback) VaultPromptResult.UsePassword else VaultPromptResult.Dismissed
                    })
                }
            })
            val info = BiometricPrompt.PromptInfo.Builder()
                .setTitle("Verify your identity").setSubtitle(reason)
                .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
                .setNegativeButtonText(if (allowPasswordFallback) "Use password" else "Cancel")
                .build()
            run.invokeOnCancellation { executor.execute { prompt.cancelAuthentication() } }
            if (run.isActive) prompt.authenticate(info, BiometricPrompt.CryptoObject(cipher))
        }
    }
