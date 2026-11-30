package com.tldr.workspace.feature.account.data

import org.junit.Assert.assertEquals
import org.junit.Test

internal class WriterIdentityTest {
    private val account = AuthAccount(
        uid = "fixture", email = "tanmay@sample.invalid", passwordAccount = false,
        googleAccount = true, verified = true, hasAuthenticator = false, displayName = "Tanmay",
    )

    /** Checks preferred display name, username fallback, and refusal to use email prefixes. */
    @Test
    fun resolvesDisplayNameThenUsernameNeverEmail() {
        assertEquals("Preferred Name", account.writerName(" Preferred Name ", "tanmay_dev"))
        assertEquals("tanmay_dev", account.writerName(" ", " tanmay_dev "))
        assertEquals("tanmay_dev", account.copy(displayName = "Other").writerName("", "tanmay_dev"))
        assertEquals("Bulletin user", account.copy(displayName = "").writerName("", ""))
        assertEquals("Bulletin user", account.copy(displayName = "Other", email = "tanmay@sample.invalid").writerName("", "  "))
    }
}
