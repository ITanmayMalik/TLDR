package com.tldr.workspace.feature.account.data

import java.net.URLEncoder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EmailVerificationLinksTest {
    private val key = "fixture-api-key"
    private val action = "https://context-haveitall.firebaseapp.com/__/auth/action?mode=verifyEmail&apiKey=$key&oobCode=fixture_code-1"

    /** Accepts both supported Hosting wrappers and the matching Firebase email action. */
    @Test
    fun readsDirectAndWrappedVerificationActions() {
        assertEquals("fixture_code-1", emailVerificationCode(action, key))
        val nested = URLEncoder.encode(action, "UTF-8")
        assertEquals("fixture_code-1", emailVerificationCode("https://$EMAIL_LINK_HOST/__/auth/links?link=$nested", key))
        assertEquals("fixture_code-1", emailVerificationCode("https://context-haveitall.firebaseapp.com/__/auth/links?link=$nested", key))
        assertTrue(isEmailVerificationReturnLink("https://$EMAIL_LINK_HOST/auth/verified"))
        assertFalse(isEmailVerificationReturnLink("https://other.test/auth/verified"))
    }

    /** Rejects other project keys, reset links, ambiguous parameters, and foreign nested URLs. */
    @Test
    fun rejectsUnrelatedOrMalformedActions() {
        assertNull(emailVerificationCode(action, "other-key"))
        assertNull(emailVerificationCode(action.replace("verifyEmail", "resetPassword"), key))
        assertNull(emailVerificationCode(action.replace("https:", "http:"), key))
        assertNull(emailVerificationCode(action + "&oobCode=another", key))
        assertNull(emailVerificationCode(action.replace("fixture_code-1", "%00"), key))
        assertNull(emailVerificationCode(action.replace("context-haveitall.firebaseapp.com", "foreign.test"), key))
        val nested = URLEncoder.encode(action.replace("context-haveitall.firebaseapp.com", "foreign.test"), "UTF-8")
        assertNull(emailVerificationCode("https://$EMAIL_LINK_HOST/__/auth/links?link=$nested", key))
    }
}
