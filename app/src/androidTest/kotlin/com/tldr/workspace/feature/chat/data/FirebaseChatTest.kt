package com.tldr.workspace.feature.chat.data

import android.os.Bundle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Source
import com.tldr.workspace.core.sync.ContextFirestore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

private class Fixture(val name: String, val email: String, val password: String)

@RunWith(AndroidJUnit4::class)
class FirebaseChatTest {
    /** Checks group and DM delivery, targeted invites, and isolation against deployed rules. */
    @Test
    fun groupAndDirectMessagesRespectMembership() = runBlocking {
        val arguments = InstrumentationRegistry.getArguments()
        val owner = arguments.fixture("Owner")
        val alice = arguments.fixture("Alice")
        val bob = arguments.fixture("Bob")
        val outsider = arguments.fixture("Outsider")
        assumeTrue(listOf(owner, alice, bob, outsider).all {
            it.email.matches(Regex("context-auth-smoke-[a-f0-9]{16}@example[.]invalid")) && it.password.isNotBlank()
        })
        val auth = FirebaseAuth.getInstance()
        val repo = ChatRepository(com.tldr.workspace.feature.projects.data.ProjectAccessRepository())
        try {
            val host = auth.signIn(owner)
            val spaceId = repo.createSpace(host, "chat-smoke", "Chat smoke test")
            assertEquals(projectChatId(host.uid, "chat-smoke"), spaceId)
            assertEquals(spaceId, repo.createSpace(host, "chat-smoke", "Chat smoke test"))
            val inviteAlice = repo.createInvite(spaceId, alice.email)
            val inviteBob = repo.createInvite(spaceId, bob.email)
            repo.send(spaceId, null, host.uid, "Project welcome")

            val space = ContextFirestore.database.collection("contextChatSpaces").document(spaceId)
            val outsiders = auth.signIn(outsider)
            denied { repo.join(outsiders, inviteAlice) }
            denied { space.collection("groupMessages").limit(40).get(Source.SERVER).await() }

            val first = auth.signIn(alice)
            assertEquals(spaceId, repo.join(first, inviteAlice))
            assertEquals(spaceId, repo.join(first, inviteAlice))
            withTimeout(30_000) {
                repo.messages(spaceId, null).first { it.getOrNull()?.messages?.any { message -> message.body == "Project welcome" } == true }
            }
            repo.send(spaceId, null, first.uid, "Alice joined")

            val second = auth.signIn(bob)
            assertEquals(spaceId, repo.join(second, inviteBob))
            val direct = repo.openDirect(spaceId, second.uid, first.uid)
            assertEquals(directChatId(first.uid, second.uid), direct)
            repo.send(spaceId, direct, second.uid, "Private follow-up")
            val privateMessages = space.collection("direct").document(direct).collection("directMessages")

            auth.signIn(alice)
            assertEquals(direct, repo.openDirect(spaceId, first.uid, second.uid))
            withTimeout(30_000) {
                repo.directs(spaceId, first.uid).first { it.getOrNull()?.any { chat -> chat.id == direct && chat.peer == second.uid } == true }
            }
            assertTrue(privateMessages.limit(40).get(Source.SERVER).await().documents.any {
                it.getString("body") == "Private follow-up"
            })

            auth.signIn(owner)
            denied { privateMessages.limit(40).get(Source.SERVER).await() }
            denied { repo.send(spaceId, direct, host.uid, "Unauthorized message") }
            assertTrue(space.collection("groupMessages").limit(40).get(Source.SERVER).await().documents.any {
                it.getString("body") == "Alice joined"
            })
            repo.removeMember(spaceId, first.uid)

            auth.signIn(alice)
            denied { space.collection("groupMessages").limit(40).get(Source.SERVER).await() }
            assertTrue(runCatching { repo.join(first, inviteAlice) }.isFailure)
            auth.signIn(bob)
            denied { privateMessages.limit(40).get(Source.SERVER).await() }
            repo.removeMember(spaceId, second.uid)
            denied { space.collection("groupMessages").limit(40).get(Source.SERVER).await() }
        } finally {
            auth.signOut()
        }
    }

    /**
     * Loads one test-only account configuration.
     * @param name Role used to prefix the instrumentation arguments.
     * @return Disposable test credentials.
     */
    private fun Bundle.fixture(name: String) =
        Fixture(name, getString("fixture${name}Email").orEmpty(), getString("fixture${name}Password").orEmpty())

    /**
     * Switches to a fresh Firebase token for a disposable, verified test account.
     * @param fixture Account to authenticate.
     * @return UID and display name for this test session.
     */
    private suspend fun FirebaseAuth.signIn(fixture: Fixture): ChatIdentity {
        signOut()
        val user = checkNotNull(signInWithEmailAndPassword(fixture.email, fixture.password).await().user)
        user.getIdToken(true).await()
        return ChatIdentity(user.uid, fixture.name)
    }

    /**
     * Verifies server rejection for a read or write by the active account.
     * @param action Operation requiring chat authorization.
     */
    private suspend fun denied(action: suspend () -> Unit) {
        val failure = runCatching { action() }.exceptionOrNull()
        assertEquals(FirebaseFirestoreException.Code.PERMISSION_DENIED, (failure as? FirebaseFirestoreException)?.code)
    }
}
