package com.tldr.workspace.feature.vault.data

import com.tldr.workspace.core.workspace.value
import java.security.GeneralSecurityException
import java.util.Base64
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test

class VaultBiometricKeyTest {
    private val project = "project-a"
    private val password = "vault-test-password".toCharArray()

    /** Keeps an enrolled key valid after a password-authenticated vault edit. */
    @Test
    fun wrappedCredentialSurvivesVaultWrites() {
        val existing = VaultStore.create(project, password).envelope
        VaultCrypto.deriveForVault(password, existing).use { verified ->
            val payload = verified.encode()
            try {
                VaultUnlockKey.decode(payload).use { released ->
                    val updated = VaultStore.write(project, existing, password,
                        listOf(SecretDraft(null, "API_KEY", "test value", SecretEnvironment.Development)))
                    assertEquals("test value", VaultStore.unlock(project, updated.envelope, released).entries.single().value("value"))
                    assertEquals("test value", VaultStore.unlock(project, updated.envelope, password).entries.single().value("value"))
                    val before = Base64.getDecoder().decode(existing)
                    val after = Base64.getDecoder().decode(updated.envelope)
                    assertFalse(before.copyOfRange(17, 29).contentEquals(after.copyOfRange(17, 29)))
                }
            } finally {
                payload.fill(0)
            }
        }
    }

    /** Rejects a retired vault salt and an envelope bound to another project. */
    @Test
    fun credentialCannotUnlockAnotherVault() {
        val existing = VaultStore.create(project, password).envelope
        VaultCrypto.deriveForVault(password, existing).use { key ->
            assertThrows(GeneralSecurityException::class.java) { VaultStore.unlock("project-b", existing, key) }
            val replacement = VaultStore.create(project, password).envelope
            assertThrows(GeneralSecurityException::class.java) { VaultStore.unlock(project, replacement, key) }
        }
    }
}
