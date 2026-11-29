package com.tldr.workspace.core.sync

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Source
import com.tldr.workspace.core.workspace.WorkspaceOwner
import com.tldr.workspace.core.workspace.WorkspaceRepository
import com.tldr.workspace.feature.account.data.AuthRepository
import com.tldr.workspace.feature.account.data.SignInResult
import com.tldr.workspace.feature.account.data.WorkspaceAccess
import com.tldr.workspace.feature.account.data.codeFor
import com.tldr.workspace.feature.account.data.workspaceAccess
import com.tldr.workspace.feature.drafts.data.GROUP_ID
import com.tldr.workspace.feature.drafts.data.saveDraft
import com.tldr.workspace.feature.notes.data.saveNote
import com.tldr.workspace.feature.projects.data.DEMO_PASSWORD
import com.tldr.workspace.feature.projects.data.openDemo
import com.tldr.workspace.feature.work.data.BugAttachment
import com.tldr.workspace.feature.work.data.bugAttachmentFile
import com.tldr.workspace.feature.work.data.reportBug
import java.util.Base64
import java.util.Random
import java.util.UUID
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FirebaseWorkspaceSyncTest {
    /** Exercises owner rules and data round trips using two separately initialized device databases. */
    @Test
    fun restoresAndMergesTwoDevices() = runBlocking {
        val args = InstrumentationRegistry.getArguments()
        val email = args.getString("fixtureEmail").orEmpty()
        val password = args.getString("fixturePassword").orEmpty()
        assumeTrue(email.matches(Regex("context-auth-smoke-[a-f0-9]{16}@example[.]invalid")) && password.isNotBlank())

        val context = ApplicationProvider.getApplicationContext<Context>()
        val auth = AuthRepository(context)
        val remote = FirestoreWorkspaceSync(context)
        val cloud = WorkspaceSync(remote)
        val firstOwner = WorkspaceOwner("sync-test-a-${UUID.randomUUID()}", false)
        val secondOwner = WorkspaceOwner("sync-test-b-${UUID.randomUUID()}", false)
        val first = WorkspaceRepository(context).apply { bind(firstOwner) }
        val second = WorkspaceRepository(context).apply { bind(secondOwner) }
        val fixtureId = UUID.randomUUID().toString()
        val image = Base64.getDecoder().decode("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+aAbcAAAAASUVORK5CYII=")
        val jobs = mutableListOf<Job>()
        try {
            auth.signOut()
            val account = (auth.signIn(email, password) as SignInResult.Authorized).account
            val setup = auth.beginEnrollment()
            assertEquals(WorkspaceAccess.Ready, setup.enroll(codeFor(setup.key)).workspaceAccess())

            first.prepareSync("Sync Tester")
            second.prepareSync("")
            val largeNote = ByteArray(600_000).also(Random(42)::nextBytes).let(Base64.getEncoder()::encodeToString)
            val attachment = BugAttachment(fixtureId, "sample.png", "image/png")
            first.attachmentFile(attachment).apply { parentFile?.mkdirs(); writeBytes(image) }
            val (demoId, _) = first.commit {
                val project = openDemo()
                saveNote(project, null, "Portable note", largeNote, addedBy = "Sync Tester")
                reportBug(project, null, "Portable image", "Attachment test", attachment)
                project
            }

            val firstStatus = MutableStateFlow(WorkspaceSyncStatus())
            jobs += launch { cloud.run(account.uid, first, { firstStatus.value = it }) {} }
            withTimeout(90_000) { firstStatus.first { it.phase == WorkspaceSyncPhase.Synced } }

            val secondStatus = MutableStateFlow(WorkspaceSyncStatus())
            jobs += launch { cloud.run(account.uid, second, { secondStatus.value = it }) {} }
            withTimeout(90_000) { secondStatus.first { it.phase == WorkspaceSyncPhase.Synced } }
            assertEquals("Sync Tester", second.prepareSync(""))
            assertEquals(largeNote, second.load().single().notes.first { it.title == "Portable note" }.body)
            assertTrue(second.load().single().notes.any { it.comments.isNotEmpty() })
            assertTrue(second.load().single().sprints.isNotEmpty())
            assertArrayEquals(image, second.attachmentFile(attachment).readBytes())
            val vaultPassword = DEMO_PASSWORD.toCharArray()
            try {
                assertTrue(second.unlock(demoId, vaultPassword).any { it.label == "DEMO_API_KEY" })
            } finally {
                vaultPassword.fill('\u0000')
            }

            val firestore = FirebaseFirestore.getInstance()
            firestore.disableNetwork().await()
            try {
                first.commit { saveNote(demoId, null, "First offline note", "A") }
                second.commit { saveDraft(demoId, GROUP_ID, "Second offline draft") }
            } finally {
                firestore.enableNetwork().await()
            }
            withTimeout(90_000) {
                while (!hasBothChanges(first) || !hasBothChanges(second)) delay(250)
            }
            val outsider = firestore.collection("contextAccounts").document("unrelated-${account.uid}")
                .collection("workspace").document("current")
            val denied = runCatching { outsider.get(Source.SERVER).await() }.exceptionOrNull()
            assertEquals(FirebaseFirestoreException.Code.PERMISSION_DENIED, (denied as? FirebaseFirestoreException)?.code)
        } finally {
            for (job in jobs) job.cancelAndJoin()
            first.close()
            second.close()
            context.deleteDatabase(firstOwner.databaseName)
            context.deleteDatabase(secondOwner.databaseName)
            bugAttachmentFile(context, fixtureId, firstOwner).delete()
            bugAttachmentFile(context, fixtureId, secondOwner).delete()
            auth.signOut()
        }
    }

    /**
     * Verifies that neither offline edit disappeared while the remote revision was updated.
     * @param repository Device copy to inspect.
     * @return Whether both new records are present.
     */
    private suspend fun hasBothChanges(repository: WorkspaceRepository): Boolean {
        val project = repository.load().single()
        return project.notes.any { it.title == "First offline note" } &&
            project.conversations.any { "Second offline draft" in it.messages }
    }
}
