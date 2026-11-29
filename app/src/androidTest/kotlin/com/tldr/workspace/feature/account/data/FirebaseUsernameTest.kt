package com.tldr.workspace.feature.account.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Source
import com.tldr.workspace.core.sync.ContextFirestore
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.tasks.await
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FirebaseUsernameTest {
    /** Verifies that only an atomic reservation can assign a unique, permanent username. */
    @Test
    fun usernamesAreUniqueAndImmutable() = runBlocking {
        val arguments = InstrumentationRegistry.getArguments()
        val firstEmail = arguments.getString("fixtureFirstEmail").orEmpty()
        val secondEmail = arguments.getString("fixtureSecondEmail").orEmpty()
        val firstPassword = arguments.getString("fixtureFirstPassword").orEmpty()
        val secondPassword = arguments.getString("fixtureSecondPassword").orEmpty()
        val fixtureAddress = Regex("context-auth-smoke-[a-f0-9]{16}@example[.]invalid")
        assumeTrue(fixtureAddress.matches(firstEmail) && fixtureAddress.matches(secondEmail) &&
            firstPassword.isNotEmpty() && secondPassword.isNotEmpty())

        val context = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext
        val repository = UsernameRepository(context)
        val auth = FirebaseAuth.getInstance()
        val database = ContextFirestore.database
        try {
            val owner = auth.signIn(firstEmail, firstPassword)
            val other = "qa_${secondEmail.substringBefore('@').takeLast(16)}"
            val chosen = "qa_${firstEmail.substringBefore('@').takeLast(16)}"
            val profile = database.collection("contextAccounts").document(owner).collection("identity").document("username")
            val registry = database.collection("contextUsernames")
            assertNull(repository.find(owner))
            denied { registry.document(chosen).set(mapOf("ownerUid" to owner, "claimedAt" to FieldValue.serverTimestamp())).await() }
            denied { profile.set(mapOf("username" to chosen, "claimedAt" to FieldValue.serverTimestamp())).await() }
            assertEquals(chosen, repository.claim(owner, chosen))
            assertEquals(chosen, repository.claim(owner, other))
            assertEquals(chosen, profile.get(Source.SERVER).await().getString("username"))
            denied { profile.update("username", other).await() }
            denied { profile.delete().await() }
            denied { registry.document(chosen).delete().await() }
            denied { registry.limit(10).get(Source.SERVER).await() }

            val next = auth.signIn(secondEmail, secondPassword)
            assertNull(repository.find(next))
            assertTrue(runCatching {
                repository.claim(next, checkNotNull(normalizeUsername(chosen.uppercase())))
            }.exceptionOrNull() is UsernameTakenException)
            assertNull(repository.find(next))
            denied { profile.get(Source.SERVER).await() }
            assertEquals(other, repository.claim(next, other))
            assertEquals(other, repository.find(next))
        } finally {
            auth.signOut()
        }
    }

    /**
     * Switches to the specified disposable Firebase identity.
     * @param email Disposable account email.
     * @param password Disposable account password.
     * @return Firebase user ID.
     */
    private suspend fun FirebaseAuth.signIn(email: String, password: String): String {
        signOut()
        val user = checkNotNull(signInWithEmailAndPassword(email, password).await().user)
        user.getIdToken(true).await()
        return user.uid
    }

    /**
     * Asserts that Firestore rejected the operation.
     * @param action Read or write to check.
     */
    private suspend fun denied(action: suspend () -> Unit) {
        val failure = runCatching { action() }.exceptionOrNull() as? FirebaseFirestoreException
        assertEquals(FirebaseFirestoreException.Code.PERMISSION_DENIED, failure?.code)
    }
}
