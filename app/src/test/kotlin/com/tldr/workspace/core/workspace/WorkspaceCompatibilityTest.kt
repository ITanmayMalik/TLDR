package com.tldr.workspace.core.workspace

import com.tldr.workspace.data.WorkStatus
import com.tldr.workspace.feature.drafts.data.GROUP_ID
import com.tldr.workspace.feature.drafts.data.saveDraft
import com.tldr.workspace.feature.notes.data.NoteImport
import com.tldr.workspace.feature.notes.data.comment
import com.tldr.workspace.feature.notes.data.importNotes
import com.tldr.workspace.feature.notes.data.replyToComment
import com.tldr.workspace.feature.notes.data.saveNote
import com.tldr.workspace.feature.notes.data.setCommentResolved
import com.tldr.workspace.feature.notes.data.toggleChecklist
import com.tldr.workspace.feature.projects.data.Project
import com.tldr.workspace.feature.projects.data.createProject
import com.tldr.workspace.feature.vault.data.VaultCrypto
import com.tldr.workspace.feature.work.data.WorkType
import com.tldr.workspace.feature.work.data.saveTask
import com.tldr.workspace.feature.work.data.setStatus
import java.security.GeneralSecurityException
import org.json.JSONArray
import org.junit.Assert.*
import org.junit.Test

class WorkspaceCompatibilityTest {
    /** Keeps original attribution through edits and attributes imported notes to the importer. */
    @Test
    fun preservesNoteCreator() {
        val projects = JSONArray()
        val workspace = Transaction(projects)
        val projectId = workspace.createProject("Project")
        val noteId = workspace.saveNote(projectId, null, "Planning", "First draft", addedBy = " Maya ")
        workspace.saveNote(projectId, noteId, "Planning", "Second draft", addedBy = "Alex")
        workspace.importNotes(projectId, listOf(NoteImport.Document("Imported", "Imported text")), "Jordan")
        val notes = projects.getJSONObject(0).getJSONArray("notes")
        assertEquals("Maya", notes.getJSONObject(0).getString("addedBy"))
        assertEquals("Jordan", notes.getJSONObject(1).getString("addedBy"))
    }

    /** Allocates a new issue number after legacy work and retains it across status changes. */
    @Test
    fun numbersIssuesAfterLegacyTasks() {
        val projects = JSONArray("""[{"id":"p","name":"Project","tasks":[{"id":"old","name":"Legacy"}]}]""")
        val workspace = Transaction(projects)
        val created = workspace.saveTask("p", null, null, WorkType.Task, "New issue", "")
        workspace.setStatus("p", created, WorkStatus.InProgress)
        val task = projects.getJSONObject(0).getJSONArray("tasks").getJSONObject(1)
        assertEquals(2, task.getInt("issueNumber"))
        assertEquals("In progress", task.getString("status"))
    }

    /**
     * Verifies OpenJDK and Android can open a deterministic Web Crypto AES-GCM envelope.
     */
    @Test
    fun decryptsWebCryptoVector() {
        val envelope = "AQABAgMEBQYHCAkKCwwNDg8QERITFBUWFxgZGhtV1GH5Vv7Sr2qCLI0TOIAcYa3Kchuz3p7Gm1hKC629MiVMqS2PLBd402xl5KSDsQ=="
        val password = "ApolloDemo!42".toCharArray()
        try {
            assertEquals("""{"value":"cross-platform 🟢"}""", VaultCrypto.decrypt(password, "demo-apollo", envelope))
            assertThrows(GeneralSecurityException::class.java) { VaultCrypto.decrypt(password, "another-project", envelope) }
        } finally {
            password.fill('\u0000')
        }
    }

    /** Retains version-one notes and shifts a selected duplicate when text is inserted before it. */
    @Test
    fun preservesLegacyAnchorsAndDrafts() {
        val projects = JSONArray("""
            [{
              "id":"p", "name":"Legacy project",
              "notes":[{"id":"n","name":"Release","body":"test 🟢 test",
                        "comments":[{"id":"c","name":"Second occurrence","quote":"test","start":8}]}],
              "group":{"id":"g","messages":[{"id":"d","name":"Existing draft"}]}
            }]
        """.trimIndent())
        val transaction = Transaction(projects)
        val body = "Ship test 🟢 test"
        transaction.saveNote("p", "n", "Release", body)
        transaction.replyToComment("p", "n", "c", "Confirmed")
        transaction.setCommentResolved("p", "n", "c", true)
        transaction.saveDraft("p", GROUP_ID, "New draft")
        val restored = JSONArray(projects.toString()).getJSONObject(0)
        val comment = restored.getJSONArray("notes").getJSONObject(0).getJSONArray("comments").getJSONObject(0)
        assertEquals(body.lastIndexOf("test"), comment.getInt("start"))
        assertEquals("Second occurrence", comment.getString("name"))
        assertTrue(comment.getBoolean("resolved"))
        assertEquals("Confirmed", comment.getJSONArray("replies").getJSONObject(0).getString("name"))
        assertEquals("Existing draft", restored.getJSONObject("group").getJSONArray("messages").getJSONObject(0).getString("name"))
    }

    /** Keeps an anchored checklist quote consistent with its toggled text. */
    @Test
    fun togglesChecklistWithoutMovingAnchor() {
        val projects = JSONArray()
        val transaction = Transaction(projects)
        val projectId = transaction.createProject("Project")
        val body = "- [ ] Run tests"
        val noteId = transaction.saveNote(projectId, null, "Checklist", body)
        transaction.comment(projectId, noteId, body, 2, 5, "This box")
        transaction.toggleChecklist(projectId, noteId, body, 3)
        val note = projects.getJSONObject(0).getJSONArray("notes").getJSONObject(0)
        assertEquals("- [x] Run tests", note.getString("body"))
        val anchor = note.getJSONArray("comments").getJSONObject(0)
        assertEquals("[x]", anchor.getString("quote"))
        assertEquals(2, anchor.getInt("start"))
    }
}
