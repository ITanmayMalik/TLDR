package com.tldr.workspace.feature.account.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.nio.ByteBuffer
import java.time.Instant
import java.util.Locale
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FirebaseAuthenticatorTest {
    /** Checks Firebase enrollment and the next sign-in using an explicitly supplied disposable account. */
    @Test
    fun enrolledPasswordAccountRequiresItsAuthenticator() = runBlocking {
        val arguments = InstrumentationRegistry.getArguments()
        val email = arguments.getString("fixtureEmail").orEmpty()
        val password = arguments.getString("fixturePassword").orEmpty()
        assumeTrue(email.matches(Regex("context-auth-smoke-[a-f0-9]{16}@example[.]invalid")) && password.isNotEmpty())
        val repository = AuthRepository(ApplicationProvider.getApplicationContext<Context>())
        check(repository.currentAccount() == null) { "This test requires a signed-out Android test installation." }
        try {
            val first = repository.signIn(email, password) as SignInResult.Authorized
            assertEquals(WorkspaceAccess.Ready, first.account.workspaceAccess())
            assertFalse(repository.vaultDeviceApproved())
            val setup = repository.beginEnrollment()
            assertEquals(WorkspaceAccess.Ready, setup.enroll(codeFor(setup.key)).workspaceAccess())
            repository.approveVaultDevice()
            assertTrue(repository.vaultDeviceApproved())
            // Reuse across enrollment and sign-in can be rejected, so use the next code window.
            val nextWindow = (30 - Instant.now().epochSecond % 30) * 1_000 + 300
            kotlinx.coroutines.delay(nextWindow)
            repository.signOut()
            val second = repository.signIn(email, password) as SignInResult.VerifyAuthenticator
            val factor = second.challenge.choices.single()
            assertEquals(WorkspaceAccess.Ready, second.challenge.verify(factor.id, codeFor(setup.key)).workspaceAccess())
            val nextFreshWindow = (30 - Instant.now().epochSecond % 30) * 1_000 + 300
            kotlinx.coroutines.delay(nextFreshWindow)
            val fresh = repository.reauthenticatePassword(password) as SignInResult.VerifyAuthenticator
            val verified = fresh.challenge.verify(fresh.challenge.choices.single().id, codeFor(setup.key))
            assertEquals(first.account.uid, verified.uid)
            assertTrue(verified.hasAuthenticator)
        } finally {
            repository.signOut()
        }
    }

}

/**
 * Derives the current six-digit code from a disposable Firebase enrollment key.
 * @param key Base32 key returned by Firebase for this test account.
 * @return Current authenticator code.
 */
internal fun codeFor(key: String): String {
    val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"
    val binary = key.trimEnd('=').map { character ->
        alphabet.indexOf(character).also { require(it >= 0) }.toString(2).padStart(5, '0')
    }.joinToString("")
    val secret = binary.chunked(8).filter { it.length == 8 }.map { it.toInt(2).toByte() }.toByteArray()
    val counter = ByteBuffer.allocate(8).putLong(Instant.now().epochSecond / 30).array()
    val hash = Mac.getInstance("HmacSHA1").apply { init(SecretKeySpec(secret, "HmacSHA1")) }.doFinal(counter)
    secret.fill(0)
    val offset = hash.last().toInt() and 0x0f
    val code = ByteBuffer.wrap(hash, offset, 4).int and Int.MAX_VALUE
    return "%06d".format(Locale.ROOT, code % 1_000_000)
}
