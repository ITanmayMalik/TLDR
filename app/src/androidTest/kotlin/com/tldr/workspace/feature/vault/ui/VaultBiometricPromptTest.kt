package com.tldr.workspace.feature.vault.ui

import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.tldr.workspace.feature.vault.data.VaultCrypto
import com.tldr.workspace.feature.vault.data.VaultStore
import com.tldr.workspace.ui.MainActivity
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class VaultBiometricPromptTest {
    /** Verifies the real Android prompts, decryption, and opt-out on a prepared test emulator. */
    @Test
    fun biometricCredentialUnlocksOnlyAfterAndroidAuthorization() = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("fingerprintFixture") == "1")
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            lateinit var activity: MainActivity
            scenario.onActivity { activity = it }
            val project = "biometric-device-test"
            val unlock = VaultUnlockBiometrics(activity, "instrumentation-account", project)
            val password = "fixture-vault-password".toCharArray()
            try {
                val envelope = VaultStore.create(project, password).envelope
                withTimeout(75_000) {
                    assertTrue(VaultBiometrics(activity).available())
                    assertFalse(unlock.enabled())
                    VaultCrypto.deriveForVault(password, envelope).use { key -> assertTrue(unlock.enroll(key)) }
                    assertTrue(unlock.enabled())
                    assertFalse(VaultUnlockBiometrics(activity, "different-account", project).enabled())
                    assertEquals(VaultBiometricResult.Verified, unlock.unlock("Unlock biometric test vault") {
                        VaultStore.unlock(project, envelope, it).entries.isEmpty()
                    })
                    assertEquals(VaultBiometricResult.UsePassword, unlock.unlock("Check password fallback") {
                        error("A password fallback must never release the key")
                    })
                    assertTrue(unlock.disable())
                    assertFalse(unlock.enabled())
                }
            } finally {
                password.fill('\u0000')
                unlock.disable()
            }
        }
    }
}
