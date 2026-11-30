package com.tldr.workspace.feature.chat.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.firebase.auth.FirebaseAuth
import com.tldr.workspace.feature.projects.data.ProjectAccessRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FirebaseInboxTest {
    /** Verifies live group membership, new-DM contacts, and the existing-DM directory using disposable accounts. */
    @Test
    fun directoryOpensActualGroupAndPrivateThreads() = runBlocking {
        val args = InstrumentationRegistry.getArguments()
        val ownerEmail = args.getString("fixtureOwnerEmail").orEmpty()
        val peerEmail = args.getString("fixturePeerEmail").orEmpty()
        assumeTrue(listOf(ownerEmail, peerEmail).all { it.matches(Regex("context-auth-smoke-[a-f0-9]{16}@example[.]invalid")) })
        val auth = FirebaseAuth.getInstance()
        val repo = ChatRepository(ProjectAccessRepository())
        try {
            val owner = auth.signInWithEmailAndPassword(ownerEmail, args.getString("fixtureOwnerPassword").orEmpty()).await().user!!
            val identity = ChatIdentity(owner.uid, "Inbox owner")
            val space = repo.createSpace(identity, "inbox-smoke", "Launch team")
            repo.send(space, null, owner.uid, "Welcome to the project chat")
            val invite = repo.createInvite(space, peerEmail)
            auth.signOut()
            val peer = auth.signInWithEmailAndPassword(peerEmail, args.getString("fixturePeerPassword").orEmpty()).await().user!!
            repo.join(ChatIdentity(peer.uid, "Alex Morgan"), invite)
            val initial = withTimeout(30_000) {
                repo.directDirectory(peer.uid, listOf(ChatLink(space, "Launch team", false)))
                    .first { it.contacts.any { person -> person.uid == owner.uid } }
            }
            assertNull(initial.contacts.single().direct)
            val direct = repo.openDirect(space, peer.uid, owner.uid)
            repo.send(space, direct, peer.uid, "Private follow-up")
            auth.signOut()
            auth.signInWithEmailAndPassword(ownerEmail, args.getString("fixtureOwnerPassword").orEmpty()).await()
            val directory = withTimeout(30_000) {
                repo.directDirectory(owner.uid, listOf(ChatLink(space, "Launch team", true)))
                    .first { it.contacts.any { person -> person.direct == direct } }
            }
            assertEquals("Alex Morgan", directory.contacts.single().name)
            assertEquals(direct, directory.contacts.single().direct)
            assertEquals(emptyList<String>(), directory.failedProjects)
        } finally { auth.signOut() }
    }
}
