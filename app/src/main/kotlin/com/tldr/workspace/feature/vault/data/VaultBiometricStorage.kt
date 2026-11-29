package com.tldr.workspace.feature.vault.data

import android.content.Context
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.File
import java.io.FileNotFoundException
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

private const val WRAP_VERSION: Byte = 1
private const val WRAP_NONCE_BYTES = 12
private const val WRAPPED_KEY_BYTES = 64

/** Stores an account- and project-bound vault credential encrypted by Android Keystore. */
internal class VaultBiometricStorage(context: Context, accountId: String, projectId: String) {
    private val scope = MessageDigest.getInstance("SHA-256")
        .digest("$accountId\u0000$projectId".toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it.toInt() and 0xff) }
    private val alias = "context.vault.unlock.$scope"
    private val file = AtomicFile(File(context.noBackupFilesDir, "vault-unlock-$scope"))
    // Existing biometric envelopes authenticate this exact versioned label.
    private val aad = "Context/vault-unlock/1/$scope".toByteArray(Charsets.UTF_8)

    /** @return Whether this scope has saved enrollment data and a Keystore entry. */
    fun isEnrolled(): Boolean = read() != null && keyStore().containsAlias(alias)

    /** @return An encryption operation that requires a fresh biometric prompt. */
    fun prepareEnrollment(): Cipher {
        val spec = KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setUserAuthenticationRequired(true)
            .setInvalidatedByBiometricEnrollment(true)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            spec.setUserAuthenticationParameters(0, KeyProperties.AUTH_BIOMETRIC_STRONG)
        }
        val key = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(spec.build())
            generateKey()
        }
        return Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(Cipher.ENCRYPT_MODE, key)
        }
    }

    /**
     * Wraps and atomically saves a verified vault credential after biometric confirmation.
     * @param cipher Encryption operation authorized by Android.
     * @param key Short-lived vault credential.
     */
    fun save(cipher: Cipher, key: VaultUnlockKey) {
        cipher.updateAAD(aad)
        val plain = key.encode()
        val encrypted = try { cipher.doFinal(plain) } finally { plain.fill(0) }
        require(cipher.iv.size == WRAP_NONCE_BYTES && encrypted.size == WRAPPED_KEY_BYTES)
        val output = file.startWrite()
        try {
            output.write(WRAP_VERSION.toInt())
            output.write(cipher.iv)
            output.write(encrypted)
            file.finishWrite(output)
        } catch (error: Throwable) {
            file.failWrite(output)
            throw error
        }
    }

    /** @return Stored ciphertext and its pending Keystore decryption when configured. */
    fun prepareUnlock(): Pair<Cipher, ByteArray>? {
        val record = read() ?: return null
        if (record.size != 1 + WRAP_NONCE_BYTES + WRAPPED_KEY_BYTES || record[0] != WRAP_VERSION) {
            throw GeneralSecurityException("Invalid biometric enrollment")
        }
        val key = keyStore().getKey(alias, null) as? SecretKey ?: return null
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, record, 1, WRAP_NONCE_BYTES))
        }
        return cipher to record.copyOfRange(1 + WRAP_NONCE_BYTES, record.size)
    }

    /**
     * Releases a vault credential from authenticated ciphertext.
     * @param cipher Keystore decryption authorized by biometrics.
     * @param ciphertext Previously wrapped vault credential.
     * @return Wipeable vault credential owned by the caller.
     */
    fun unwrap(cipher: Cipher, ciphertext: ByteArray): VaultUnlockKey {
        cipher.updateAAD(aad)
        val plain = cipher.doFinal(ciphertext)
        return try { VaultUnlockKey.decode(plain) } finally { plain.fill(0) }
    }

    /** Revokes this enrollment by deleting its Keystore key and wrapped credential. */
    fun revoke() {
        keyStore().deleteEntry(alias)
        file.delete()
    }

    /** @return Saved wrapped data, or null before enrollment. */
    private fun read(): ByteArray? = try { file.readFully() } catch (_: FileNotFoundException) { null }

    /** @return Open Android Keystore. */
    private fun keyStore(): KeyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
}
