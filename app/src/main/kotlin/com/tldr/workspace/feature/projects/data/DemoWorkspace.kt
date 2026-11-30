package com.tldr.workspace.feature.projects.data

import com.tldr.workspace.core.workspace.item
import com.tldr.workspace.core.workspace.value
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
import com.tldr.workspace.feature.work.data.moveTask
import com.tldr.workspace.feature.work.data.recordProgress
import com.tldr.workspace.feature.work.data.updateStatus
import com.tldr.workspace.feature.work.data.writeTask
import java.time.LocalDate
import kotlin.random.Random
import org.json.JSONObject

internal const val DEMO_PASSWORD = "ApolloDemo!42"
internal const val DEMO_SPRINT_STORY_POINTS = 371
internal const val DEMO_SPRINT_SPAN_DAYS = 21L
internal const val DEMO_SPRINT_DAYS_LEFT = 1L
internal const val DEMO_TASK_MIN_POINTS = 7
internal const val DEMO_TASK_MAX_POINTS = 20

private val demoCompletedTasks = listOf(
    "Harden sign-in session persistence" to "Verify Firebase token refresh across cold restarts.",
    "Configure encrypted Room backup rules" to "Exclude local datastore files from Android cloud backup.",
    "Implement markdown reader code blocks" to "Support fenced syntax blocks and horizontal scrolling.",
    "Add inline note comment anchoring" to "Persist UTF-16 selection bounds across note edits.",
    "Build sprint burndown step chart" to "Plot remaining story points against ideal linear guideline.",
    "Add story point estimation picker" to "Allow preset Fibonacci and custom estimates up to 999.",
    "Implement vault biometric unlock" to "Release hardware-backed AES keys via BiometricPrompt.",
    "Build encrypted secret sharing" to "Wrap exported secrets using scrypt + AES-GCM payloads.",
    "Add project switcher quick actions" to "Jump straight to Notes, Work, or New bug from any screen.",
    "Wire Firestore workspace sync" to "Merge local offline edits with remote project snapshots.",
    "Implement drag-and-drop issue lanes" to "Move cards cleanly between Not started and Done columns.",
    "Support bug screenshot attachments" to "Store compressed PNG images via scoped FileProvider URIs.",
    "Add direct message thread composer" to "Support message replies, unsend, and delivery receipts.",
    "Implement live typing indicators" to "Publish ephemeral member presence in group and DM threads.",
    "Add chat archive and delete-for-me" to "Reopen conversations automatically when new messages arrive.",
    "Build notification-safe invite links" to "Parse deep links and manual project invite codes.",
    "Add DOCX workspace note import" to "Convert uploaded Word documents cleanly into Markdown.",
    "Tune navigation transition surfaces" to "Render opaque screen cards during predictive back swipes.",
    "Audit Firestore collection rules" to "Lock member presence and issue history subcollections.",
    "Verify R8 release build minification" to "Keep serialized Navigation 3 routes and enum names intact.",
    "Add burndown chart PDF export" to "Generate landscape Letter reports via PdfDocument.",
    "Add burndown chart PNG export" to "Export high-DPI charts for sprint status updates.",
    "Refine predictive back card deck" to "Keep opaque surfaces stacked cleanly without bleed-through.",
    "Add chat unread count badges" to "Track latest seen timestamps per conversation member.",
    "Verify wireless Pixel smoke test" to "Confirm cold startup, offline edits, and cloud sync.",
)

private val demoDailyCompletionCounts = listOf(0, 1, 3, 3, 2, 0, 0, 1, 0, 0, 1, 3, 3, 3, 2, 0, 0, 1, 1, 1)

/**
 * Generates [count] random integers in [min]..[max] whose sum equals [total].
 * @param count Number of slots to fill.
 * @param total Exact target sum across all slots.
 * @param min Minimum value per slot.
 * @param max Maximum value per slot.
 * @param random Source of randomness.
 * @return List of [count] values summing to [total].
 */
internal fun distributeRandomPoints(
    count: Int,
    total: Int,
    min: Int,
    max: Int,
    random: Random = Random.Default,
): List<Int> {
    require(count > 0 && min <= max && total in (count * min)..(count * max))
    val values = IntArray(count) { min }
    var remaining = total - count * min
    val order = (0 until count).shuffled(random)
    val maxPerSlot = max - min
    for (i in order.indices) {
        val slot = order[i]
        val slotsLeft = count - i - 1
        val minNeeded = maxOf(0, remaining - slotsLeft * maxPerSlot)
        val maxAllowed = minOf(maxPerSlot, remaining)
        val add = if (minNeeded >= maxAllowed) minNeeded else random.nextInt(minNeeded, maxAllowed + 1)
        values[slot] += add
        remaining -= add
    }
    return values.toList()
}

/**
 * Builds a sample workspace in the existing storage format.
 * @param projectId Stable ID used for the sample and its vault.
 * @param today Reference calendar date for the 3-week demo sprint.
 * @param random Source of randomness for daily task point distribution.
 * @return Project Apollo with notes, work, drafts, and an encrypted sample vault.
 */
internal fun demoProject(
    projectId: String = DEMO_ID,
    today: LocalDate = LocalDate.now(),
    random: Random = Random.Default,
): JSONObject {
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

    val sprintStart = today.minusDays(DEMO_SPRINT_SPAN_DAYS - DEMO_SPRINT_DAYS_LEFT)
    val sprintEnd = today.plusDays(DEMO_SPRINT_DAYS_LEFT)
    val sprint = project.addSprint("Mobile launch", sprintStart, sprintEnd)
    val sprintId = sprint.value("id")
    val remainingPoints = random.nextInt(21, 37)
    val completedPoints = DEMO_SPRINT_STORY_POINTS - remainingPoints
    val taskPoints = distributeRandomPoints(demoCompletedTasks.size, completedPoints, DEMO_TASK_MIN_POINTS, DEMO_TASK_MAX_POINTS, random)
    val openPoints = distributeRandomPoints(3, remainingPoints, DEMO_TASK_MIN_POINTS, DEMO_TASK_MAX_POINTS, random)

    // Create without an assigned sprint first so writeTask does not stamp today's date onto opening history.
    val completedTasks = demoCompletedTasks.mapIndexed { index, (title, description) ->
        project.writeTask(null, "Task", null, title, description, points = taskPoints[index])
    }
    val review = project.writeTask(null, "Task", null, "Review release notes", "Verify the changelog and install instructions.", points = openPoints[0])
    val inProgress = project.writeTask(null, "Task", null, "Finalize store listing screenshots", "Capture dark and light device frames for the release.", points = openPoints[1])
    val bug = project.writeTask(null, "Bug", null, "Keyboard overlaps the search field", "Severity: Medium\nReproduce on a compact device.", points = openPoints[2])

    val openingDate = sprintStart.minusDays(1)
    review.put("status", "In review")
    inProgress.put("status", "In progress")
    (completedTasks + listOf(review, inProgress, bug)).forEach { task ->
        project.moveTask(task, sprint, openingDate)
    }
    var taskCursor = 0
    demoDailyCompletionCounts.forEachIndexed { dayOffset, count ->
        val day = sprintStart.plusDays(dayOffset.toLong() + 1)
        if (count == 0) {
            project.recordProgress(sprintId, day, pointsOnly = false)
        } else {
            repeat(count) {
                project.updateStatus(completedTasks[taskCursor++], "Done", day)
            }
        }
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
