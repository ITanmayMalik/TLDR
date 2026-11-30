package com.tldr.workspace.feature.account.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FirebaseEmailVerificationTest {
    /** Applies a real Firebase Hosting action and refreshes the matching account in the app. */
    @Test
    fun hostingLinkVerifiesSignedInAccount() = runBlocking {
        val args = InstrumentationRegistry.getArguments()
        val email = args.getString("fixtureEmail").orEmpty()
        val password = args.getString("fixturePassword").orEmpty()
        val link = args.getString("fixtureActionLink").orEmpty()
        assumeTrue(email.matches(Regex("context-auth-smoke-[a-f0-9]{16}@example[.]invalid")) && password.isNotEmpty())
        val auth = AuthRepository(ApplicationProvider.getApplicationContext<Context>())
        try {
            val first = auth.signIn(email, password) as SignInResult.Authorized
            assertFalse(first.account.verified)
            val code = checkNotNull(auth.verificationCode(link))
            val result = auth.verifyEmailCode(code)
            val account = checkNotNull(result.account)
            assertEquals(first.account.uid, account.uid)
            assertTrue(account.verified)
            assertEquals(WorkspaceAccess.Ready, account.workspaceAccess())
            assertTrue(checkNotNull(auth.verifyEmailCode(code).account).verified)
        } finally { auth.signOut() }
    }
}
