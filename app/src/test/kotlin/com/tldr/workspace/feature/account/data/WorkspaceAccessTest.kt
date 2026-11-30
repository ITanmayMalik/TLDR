package com.tldr.workspace.feature.account.data

import org.junit.Assert.assertEquals
import org.junit.Test

class WorkspaceAccessTest {
    private val passwordAccount = AuthAccount(
        uid = "account", email = "fixture@example.test", passwordAccount = true, googleAccount = false,
        verified = true, hasAuthenticator = true,
    )

    /** Requires verified email while making authenticator enrollment optional for workspace access. */
    @Test
    fun passwordAccountMustVerifyEmail() {
        assertEquals(WorkspaceAccess.VerifyEmail, passwordAccount.copy(verified = false).workspaceAccess())
        assertEquals(WorkspaceAccess.Ready, passwordAccount.copy(hasAuthenticator = false).workspaceAccess())
        assertEquals(WorkspaceAccess.Ready, passwordAccount.workspaceAccess())
    }

    /** Allows an authenticated Google-only user and rejects unrelated Firebase identities. */
    @Test
    fun googleOnlyAccountCanEnterWithoutPasswordEnrollment() {
        val google = passwordAccount.copy(passwordAccount = false, googleAccount = true, hasAuthenticator = false)
        assertEquals(WorkspaceAccess.Ready, google.workspaceAccess())
        assertEquals(WorkspaceAccess.Unsupported, google.copy(googleAccount = false).workspaceAccess())
        assertEquals(WorkspaceAccess.Ready, google.copy(passwordAccount = true).workspaceAccess())
    }
}
