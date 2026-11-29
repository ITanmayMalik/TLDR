package com.tldr.workspace.feature.projects.data

import com.tldr.workspace.core.workspace.item
import com.tldr.workspace.feature.drafts.data.addDirectDraft
import com.tldr.workspace.feature.drafts.data.addMessageDraft
import com.tldr.workspace.feature.drafts.data.groupDrafts
import com.tldr.workspace.feature.notes.data.addComment
import com.tldr.workspace.feature.notes.data.setNoteAuthor
import com.tldr.workspace.feature.notes.data.writeNote
import com.tldr.workspace.feature.vault.data.SecretDraft
import com.tldr.workspace.feature.vault.data.SecretEnvironment
import com.tldr.workspace.feature.vault.data.VaultStore
import com.tldr.workspace.feature.work.data.addSprint
import com.tldr.workspace.feature.work.data.updateStatus
import com.tldr.workspace.feature.work.data.writeTask
import java.time.LocalDate
import org.json.JSONObject

internal const val DEMO_PASSWORD = "ApolloDemo!42"

/**
 * Builds a sample workspace in the existing storage format.
 * @param projectId Stable ID used for the sample and its vault.
 * @return Project Apollo with notes, work, drafts, and an encrypted sample vault.
 */
internal fun demoProject(projectId: String = DEMO_ID): JSONObject {
    val project = item("Project Apollo").put("id", projectId).put("demo", true)
    val body = """
        # Release checklist

        Ship the staging build by Friday.

        - [x] Verify Android sign-in
        - [ ] Review the build logs

        ```sh
        ./gradlew :app:assembleDebug
        ```
    """.trimIndent()
    val note = project.writeNote(null, "Release checklist", body)
    note.setNoteAuthor("Maya")
    val quote = "Ship the staging build by Friday."
    val start = body.indexOf(quote)
    note.addComment(body, start, start + quote.length, "Confirm the build with QA before Friday.")
    project.writeNote(null, "API handoff", "The staging API is intentionally represented by demo values.")
        .setNoteAuthor("Alex")
    val today = LocalDate.now()
    val sprint = project.addSprint("Mobile launch", today.minusDays(4), today.plusDays(6))
    val review = project.writeTask(null, "Task", sprint, "Review release notes", "Verify the changelog and install instructions.")
    val done = project.writeTask(null, "Task", sprint, "Build a signed debug APK", "Record the signature verification.")
    project.updateStatus(review, "In review")
    project.updateStatus(done, "Done")
    project.writeTask(null, "Bug", sprint, "Keyboard overlaps the search field", "Severity: Medium\nReproduce on a compact device.")
    sprint.optJSONObject("history")?.apply {
        put(today.minusDays(4).toString(), 4)
        put(today.minusDays(2).toString(), 3)
    }
    project.groupDrafts().addMessageDraft("Staging is ready for the device smoke test.")
    project.addDirectDraft("Maya").addMessageDraft("Could you review the launch checklist?")
    val password = DEMO_PASSWORD.toCharArray()
    try {
        val vault = VaultStore.create(projectId, password)
        val example = SecretDraft(null, "DEMO_API_KEY", "apollo-demo-value", SecretEnvironment.Development)
        project.put("vault", VaultStore.write(projectId, vault.envelope, password, listOf(example)).envelope)
    } finally {
        password.fill('\u0000')
    }
    return project
}
