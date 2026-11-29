package com.tldr.workspace.feature.vault.ui

import android.security.keystore.KeyPermanentlyInvalidatedException
import androidx.fragment.app.FragmentActivity
import com.tldr.workspace.feature.vault.data.VaultBiometricStorage
import com.tldr.workspace.feature.vault.data.VaultUnlockKey
import java.security.GeneralSecurityException
import javax.crypto.AEADBadTagException
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

private val enrollmentLock = Mutex()

/** Connects a device-only vault credential to Android's strong-biometric prompt. */
internal class VaultUnlockBiometrics(
    private val activity: FragmentActivity, accountId: String, projectId: String,
) {
    private val storage = VaultBiometricStorage(activity.applicationContext, accountId, projectId)

    /** @return Whether the account and project have an enrollment on this device. */
    suspend fun enabled(): Boolean = withContext(Dispatchers.IO) {
        runCatching { storage.isEnrolled() }.getOrDefault(false)
    }

    /** @return Whether the local biometric enrollment was removed. */
    suspend fun disable(): Boolean = withContext(Dispatchers.IO) {
        enrollmentLock.withLock { runCatching { storage.revoke() }.isSuccess }
    }

    /**
     * Wraps a password-verified vault key after the user approves biometrics.
     * @param key The credential to enroll for this account and project.
     * @return Whether enrollment was saved.
     */
    suspend fun enroll(key: VaultUnlockKey): Boolean = withContext(Dispatchers.IO) {
        enrollmentLock.withLock {
            if (storage.isEnrolled()) return@withLock true
            var saved = false
            try {
                val cipher = storage.prepareEnrollment()
                val approved = activity.authorizeVaultCipher("Enable biometric vault unlock", cipher)
                if (approved is VaultPromptResult.Authorized) {
                    ensureActive()
                    storage.save(approved.cipher, key)
                    saved = true
                }
                saved
            } finally {
                if (!saved) withContext(NonCancellable) { runCatching { storage.revoke() } }
            }
        }
    }

    /**
     * Uses Android's authorized decryption and wipes the credential when the operation completes.
     * @param reason Description displayed by the biometric prompt.
     * @param useKey Action that verifies the released key against the vault.
     * @return Verification, dismissal, or password fallback.
     */
    suspend fun unlock(reason: String, useKey: suspend (VaultUnlockKey) -> Boolean): VaultBiometricResult =
        withContext(Dispatchers.IO) {
            try {
                val (cipher, wrapped) = storage.prepareUnlock() ?: return@withContext VaultBiometricResult.UsePassword
                when (val approved = activity.authorizeVaultCipher(reason, cipher)) {
                    VaultPromptResult.Dismissed -> VaultBiometricResult.Dismissed
                    VaultPromptResult.UsePassword -> VaultBiometricResult.UsePassword
                    is VaultPromptResult.Authorized -> storage.unwrap(approved.cipher, wrapped).use { key ->
                        try {
                            if (withContext(Dispatchers.Main.immediate) { useKey(key) }) VaultBiometricResult.Verified
                            else VaultBiometricResult.Dismissed
                        } catch (_: GeneralSecurityException) {
                            disable()
                            VaultBiometricResult.UsePassword
                        }
                    }
                }
            } catch (error: CancellationException) {
                throw error
            } catch (_: KeyPermanentlyInvalidatedException) {
                disable()
                VaultBiometricResult.UsePassword
            } catch (_: AEADBadTagException) {
                disable()
                VaultBiometricResult.UsePassword
            } catch (_: Exception) {
                VaultBiometricResult.UsePassword
            }
        }
}
