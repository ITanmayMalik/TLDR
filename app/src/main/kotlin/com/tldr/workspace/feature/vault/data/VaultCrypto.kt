package com.tldr.workspace.feature.vault.data

import java.nio.ByteBuffer
import java.security.GeneralSecurityException
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

internal const val VAULT_SALT_BYTES = 16
private const val VAULT_KEY_BYTES = 32

/** Short-lived credential for a single password vault's salt. */
internal class VaultUnlockKey internal constructor(internal val salt: ByteArray, internal val bytes: ByteArray) : AutoCloseable {
    /** @return A wipeable payload for local Keystore wrapping. */
    fun encode(): ByteArray = salt + bytes

    /**
     * Copies a live credential for an independently cancellable operation.
     * @return A key that the caller must close.
     */
    fun copyCredential(): VaultUnlockKey = VaultUnlockKey(salt.copyOf(), bytes.copyOf())

    /** Clears the key when the operation finishes. */
    override fun close() { bytes.fill(0) }

    companion object {
        /**
         * Decodes the credential released by Android Keystore.
         * @param payload Authenticated local key bytes.
         * @return Credential owned by the caller.
         */
        fun decode(payload: ByteArray): VaultUnlockKey {
            require(payload.size == VAULT_SALT_BYTES + VAULT_KEY_BYTES) { "Invalid biometric vault key." }
            return VaultUnlockKey(payload.copyOfRange(0, VAULT_SALT_BYTES), payload.copyOfRange(VAULT_SALT_BYTES, payload.size))
        }
    }
}

internal object VaultCrypto {
    private val random = SecureRandom()
    private const val VERSION: Byte = 1
    private const val NONCE_BYTES = 12
    private const val TAG_BITS = 128
    private const val HEADER_BYTES = 1 + VAULT_SALT_BYTES + NONCE_BYTES
    private class Envelope(val salt: ByteArray, val nonce: ByteArray, val ciphertext: ByteArray)

    /**
     * Encrypts plaintext using a fresh salt, AES-GCM nonce, and the supplied context.
     *
     * @param password Password used to derive the encryption key.
     * @param scope Context bound to the envelope, such as a project identifier.
     * @param plaintext Text to encrypt.
     * @return A Base64-encoded authenticated envelope.
     */
    fun encrypt(password: CharArray, scope: String, plaintext: String): String =
        derive(password, ByteArray(VAULT_SALT_BYTES).also(random::nextBytes)).use { encrypt(it, scope, plaintext) }

    /**
     * Encrypts a revision with the existing vault key and a fresh nonce.
     * @param key Credential bound to the original vault salt.
     * @param scope Context bound to this envelope.
     * @param plaintext Updated vault contents.
     * @return A version-one envelope readable with the original password.
     */
    fun encrypt(key: VaultUnlockKey, scope: String, plaintext: String): String {
        val nonce = ByteArray(NONCE_BYTES).also(random::nextBytes)
        val utf8 = plaintext.toByteArray(Charsets.UTF_8)
        val encrypted = try {
            cipher(Cipher.ENCRYPT_MODE, key, scope, nonce).doFinal(utf8)
        } finally {
            utf8.fill(0)
        }
        val envelope = ByteBuffer.allocate(HEADER_BYTES + encrypted.size)
            .put(VERSION).put(key.salt).put(nonce).put(encrypted).array()
        return Base64.getEncoder().encodeToString(envelope)
    }

    /**
     * Authenticates and decrypts an encrypted envelope.
     *
     * @param password Password used to derive the encryption key.
     * @param scope Context that was bound to the envelope at encryption time.
     * @param envelope Base64-encoded encrypted envelope.
     * @return The authenticated plaintext.
     */
    fun decrypt(password: CharArray, scope: String, envelope: String): String {
        val record = parse(envelope)
        return derive(password, record.salt).use { decrypt(it, scope, record) }
    }

    /**
     * Derives a credential for a saved vault.
     * @param password Password supplied for this vault.
     * @param envelope Current vault envelope.
     * @return Credential that must be verified by decrypting the vault before use.
     */
    fun deriveForVault(password: CharArray, envelope: String): VaultUnlockKey = derive(password, parse(envelope).salt)

    /**
     * Authenticates and decrypts a vault with a derived credential.
     * @param key Password-derived or Keystore-released credential.
     * @param scope Context bound to the original vault.
     * @param envelope Current encrypted contents.
     * @return Authenticated plaintext.
     */
    fun decrypt(key: VaultUnlockKey, scope: String, envelope: String): String = decrypt(key, scope, parse(envelope))

    /**
     * Extracts and validates the version-one header.
     * @param envelope Encoded vault or transfer.
     * @return Salt, nonce, and ciphertext.
     */
    private fun parse(envelope: String): Envelope {
        val input = ByteBuffer.wrap(Base64.getDecoder().decode(envelope.filterNot(Char::isWhitespace)))
        if (input.remaining() < HEADER_BYTES + TAG_BITS / 8 || input.get() != VERSION) {
            throw GeneralSecurityException("Invalid vault envelope")
        }
        val salt = ByteArray(VAULT_SALT_BYTES).also { input.get(it) }
        val nonce = ByteArray(NONCE_BYTES).also { input.get(it) }
        val encrypted = ByteArray(input.remaining()).also { input.get(it) }
        return Envelope(salt, nonce, encrypted)
    }

    /**
     * Authenticates ciphertext against the credential and scope.
     * @param key Vault credential.
     * @param scope Context bound to the ciphertext.
     * @param record Parsed encrypted contents.
     * @return Authenticated plaintext.
     */
    private fun decrypt(key: VaultUnlockKey, scope: String, record: Envelope): String {
        if (!record.salt.contentEquals(key.salt)) throw GeneralSecurityException("Vault key has changed")
        val decoded = cipher(Cipher.DECRYPT_MODE, key, scope, record.nonce).doFinal(record.ciphertext)
        return try {
            decoded.toString(Charsets.UTF_8)
        } finally {
            decoded.fill(0)
        }
    }

    /**
     * Derives the encryption credential for one vault salt.
     * @param password Vault password.
     * @param salt Unique salt from the envelope.
     * @return Wipeable credential.
     */
    private fun derive(password: CharArray, salt: ByteArray): VaultUnlockKey {
        val spec = PBEKeySpec(password, salt, 600_000, VAULT_KEY_BYTES * 8)
        val key = try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
        return VaultUnlockKey(salt, key)
    }

    /**
     * Prepares AES-GCM for the original vault or transfer format.
     * @param mode Cipher operation mode.
     * @param key Derived encryption credential.
     * @param scope Context included in authenticated data.
     * @param nonce Per-write random nonce.
     * @return Initialized cipher.
     */
    private fun cipher(mode: Int, key: VaultUnlockKey, scope: String, nonce: ByteArray): Cipher =
        Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(mode, SecretKeySpec(key.bytes, "AES"), GCMParameterSpec(TAG_BITS, nonce))
            updateAAD("TLDR/1/$scope".toByteArray(Charsets.UTF_8))
        }
}
