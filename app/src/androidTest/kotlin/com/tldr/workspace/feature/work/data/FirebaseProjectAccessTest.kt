package com.tldr.workspace.feature.work.data

import android.os.Bundle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Source
import com.tldr.workspace.core.sync.ContextFirestore
import com.tldr.workspace.data.WorkStatus
import com.tldr.workspace.feature.chat.data.ChatIdentity
import com.tldr.workspace.feature.chat.data.ChatRepository
import com.tldr.workspace.feature.projects.data.ProjectAccessRepository
import java.time.LocalDate
import java.time.ZoneOffset
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

private class AccessFixture(val email: String, val password: String)
private const val PROJECT_ID = "e38242d9-45d1-4061-b916-58dd5476a40a"
private const val PROJECT_TITLE = "Disposable permission test"

@RunWith(AndroidJUnit4::class)
class FirebaseProjectAccessTest {
    /** Exercises owner and member roles against deployed Firestore rules with disposable accounts. */
    @Test
    fun memberAddsWorkButOnlyOwnerCanDelete() = runBlocking {
        val arguments = InstrumentationRegistry.getArguments()
        val ownerAccount = arguments.fixture("Owner")
        val memberAccount = arguments.fixture("Member")
        assumeTrue(listOf(ownerAccount, memberAccount).all {
            it.email.matches(Regex("context-auth-smoke-[a-f0-9]{16}@example[.]invalid")) && it.password.isNotBlank()
        })
        val auth = FirebaseAuth.getInstance()
        val access = ProjectAccessRepository()
        val chat = ChatRepository(access)
        val board = SharedWorkRepository()
        try {
            val owner = auth.signIn(ownerAccount)
            val space = chat.createSpace(owner, PROJECT_ID, PROJECT_TITLE)
            val invite = chat.createInvite(space, memberAccount.email)
            val spare = chat.createInvite(space, memberAccount.email)
            val member = auth.signIn(memberAccount)
            assertEquals(space, chat.join(member, invite))
            val start = LocalDate.now(ZoneOffset.UTC)
            board.addSprint(space, member.uid, "Shared sprint", start, start.plusDays(7))
            val sprint = withTimeout(30_000) {
                board.sprints(space).first { !it.getOrNull().isNullOrEmpty() }.getOrThrow().single()
            }
            board.addIssue(space, member.uid, "Shared task", "Member contribution", WorkType.Task, sprint.id, points = 5)
            val issue = withTimeout(30_000) {
                board.allIssues(space).first { !it.getOrNull().isNullOrEmpty() }.getOrThrow().single()
            }
            assertEquals(5, issue.storyPoints)
            val issueRef = ContextFirestore.database.collection("contextChatSpaces").document(space)
                .collection("workIssues").document(issue.id)
            denied { issueRef.update(STORY_POINTS, 999L).await() }
            denied { issueRef.update(STORY_POINTS, 1000L).await() }
            board.estimate(space, issue.id, 8)
            board.status(space, issue.id, WorkStatus.Done)
            val completed = withTimeout(30_000) {
                board.pointHistory(space, sprint.id).first { it.getOrNull()?.size == 3 }.getOrThrow()
            }
            assertEquals(8, sprint.pointBurndown(completed).baseline?.remaining)
            assertEquals(0, sprint.pointBurndown(completed).points.last().remaining)
            board.status(space, issue.id, WorkStatus.InReview)
            board.estimate(space, issue.id, null)
            val cleared = withTimeout(30_000) {
                board.pointHistory(space, sprint.id).first { it.getOrNull()?.size == 5 }.getOrThrow()
            }
            assertEquals(0, sprint.pointBurndown(cleared).points.last().remaining)
            val roster = withTimeout(30_000) {
                chat.members(space).first { it.getOrNull()?.size == 2 }.getOrThrow()
            }
            assertEquals(setOf(owner.uid, member.uid), roster.map { it.uid }.toSet())
            board.assignMember(space, issue.id, owner.uid)
            assertEquals(owner.uid, withTimeout(30_000) {
                board.allIssues(space).first { it.getOrNull()?.singleOrNull()?.details?.assigneeUid == owner.uid }
                    .getOrThrow().single().details.assigneeUid
            })
            denied { board.assignMember(space, issue.id, "not-a-project-member") }
            board.assignMember(space, issue.id, member.uid)
            board.status(space, issue.id, WorkStatus.InProgress)
            denied { board.erase(space, issue.id, false) }
            denied { board.erase(space, sprint.id, true) }
            denied { access.closeProject(owner.uid, PROJECT_ID, PROJECT_TITLE) }
            val direct = chat.openDirect(space, member.uid, owner.uid)
            chat.sendToOwner(space, member.uid, "Please delete the shared task.")
            val root = ContextFirestore.database.collection("contextChatSpaces").document(space)
            denied { root.collection("workIssues").document(issue.id).delete().await() }

            auth.signIn(ownerAccount)
            denied { access.closeProject(owner.uid, PROJECT_ID, PROJECT_TITLE.lowercase()) }
            val request = root.collection("direct").document(direct).collection("directMessages").limit(20)
                .get(Source.SERVER).await().documents.single()
            assertEquals("Please delete the shared task.", request.getString("body"))
            assertEquals(member.uid, root.collection("workIssues").document(issue.id).get(Source.SERVER).await().getString("assigneeUid"))
            chat.removeMember(space, member.uid)
            board.erase(space, sprint.id, true)
            board.status(space, issue.id, WorkStatus.Done)
            board.assignMember(space, issue.id, null)
            assertEquals("", root.collection("workIssues").document(issue.id).get(Source.SERVER).await().getString("assigneeUid"))
            board.erase(space, issue.id, false)
            val erased = root.collection("workIssues").document(issue.id).get(Source.SERVER).await()
            assertEquals(true, erased.getBoolean("deleted"))
            assertFalse(erased.contains("body"))
            access.closeProject(owner.uid, PROJECT_ID, PROJECT_TITLE)
            access.closeProject(owner.uid, PROJECT_ID, PROJECT_TITLE)
            assertTrue(runCatching { chat.createSpace(owner, PROJECT_ID, PROJECT_TITLE) }.isFailure)

            auth.signIn(memberAccount)
            denied { root.get(Source.SERVER).await() }
            denied { board.addIssue(space, member.uid, "After deletion", "", WorkType.Task, null) }
            denied { chat.send(space, null, member.uid, "After deletion") }
            assertTrue(runCatching { chat.join(member, spare) }.isFailure)
            assertNull(withTimeout(30_000) { chat.link(member.uid, space).first { it.isSuccess }.getOrThrow() })
        } finally {
            auth.signOut()
        }
    }

    /**
     * Loads one disposable account from instrumentation arguments.
     * @param role Owner or member argument prefix.
     * @return Account credentials used only by this test.
     */
    private fun Bundle.fixture(role: String): AccessFixture =
        AccessFixture(getString("fixture${role}Email").orEmpty(), getString("fixture${role}Password").orEmpty())

    /**
     * Switches Firebase authentication to the supplied disposable account.
     * @param fixture Test account to authenticate.
     * @return Identity used by the app repositories.
     */
    private suspend fun FirebaseAuth.signIn(fixture: AccessFixture): ChatIdentity {
        signOut()
        val user = checkNotNull(signInWithEmailAndPassword(fixture.email, fixture.password).await().user)
        user.getIdToken(true).await()
        return ChatIdentity(user.uid, "Permission test")
    }

    /**
     * Confirms that Firestore rejected an unauthorized operation.
     * @param action Operation expected to fail.
     */
    private suspend fun denied(action: suspend () -> Unit) {
        val failure = runCatching { action() }.exceptionOrNull() as? FirebaseFirestoreException
        assertEquals(FirebaseFirestoreException.Code.PERMISSION_DENIED, failure?.code)
    }
}
