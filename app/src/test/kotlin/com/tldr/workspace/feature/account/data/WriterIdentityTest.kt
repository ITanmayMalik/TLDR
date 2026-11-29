package com.tldr.workspace.feature.account.data

import org.junit.Assert.assertEquals
import org.junit.Test

internal class WriterIdentityTest {
    private val account = AuthAccount(
        uid = "fixture", email = "tanmay@sample.invalid", passwordAccount = false,
        googleAccount = true, verified = true, hasAuthenticator = false, displayName = "Tanmay",
    )

    /** Checks the account preference, profile, and email fallbacks in order. */
    @Test
    fun resolvesNamesWithoutAddingTheEmailDomain() {
        assertEquals("Preferred Name", account.writerName(" Preferred Name "))
        assertEquals("Tanmay", account.writerName(" "))
        assertEquals("tanmay", account.copy(displayName = "").writerName(""))
        assertEquals("Bulletin user", account.copy(displayName = "", email = "").writerName(""))
    }
}
