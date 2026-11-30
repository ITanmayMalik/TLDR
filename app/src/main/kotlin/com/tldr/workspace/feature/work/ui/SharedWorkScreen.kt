package com.tldr.workspace.feature.work.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tldr.workspace.core.design.ActionHeading
import com.tldr.workspace.core.design.ActionMenu
import com.tldr.workspace.core.design.EmptyPanel
import com.tldr.workspace.core.design.MenuAction
import com.tldr.workspace.core.design.WorkspaceSheet
import com.tldr.workspace.data.WorkStatus
import com.tldr.workspace.feature.chat.data.ChatIdentity
import com.tldr.workspace.feature.chat.data.ChatLink
import com.tldr.workspace.feature.chat.data.ChatMember
import com.tldr.workspace.feature.chat.data.ChatRepository
import com.tldr.workspace.feature.chat.ui.ChatTask
import com.tldr.workspace.feature.chat.ui.ChatTaskError
import com.tldr.workspace.feature.chat.ui.rememberChatTask
import com.tldr.workspace.feature.overview.ui.WorkListRow
import com.tldr.workspace.feature.work.data.SharedSprint
import com.tldr.workspace.feature.work.data.SharedWorkRepository
import com.tldr.workspace.feature.work.data.WorkItem
import com.tldr.workspace.feature.work.data.WorkType
import java.time.LocalDate
import java.time.ZoneOffset

private data class Removal(val kind: String, val title: String, val id: String? = null)

/**
 * Opens the shared board only while the account belongs to the active project.
 * @param chat Membership and direct-message transport.
 * @param identity Account accessing the board.
 * @param spaceId Shared project identifier.
 * @param deleteProject Opens exact-name confirmation for the local project owner.
 */
@Composable
internal fun SharedWorkPage(chat: ChatRepository, identity: ChatIdentity, spaceId: String, deleteProject: (() -> Unit)?) {
    var retry by remember { mutableIntStateOf(0) }
    val link by remember(chat, identity.uid, spaceId, retry) { chat.link(identity.uid, spaceId) }
        .collectAsStateWithLifecycle(null)
    val active = link?.getOrNull()
    when {
        active != null -> SharedWorkBoard(chat, identity, active, deleteProject)
        link == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
        link?.isFailure == true -> EmptyPanel("Shared work unavailable", "Check your connection or project access.", "Retry") { retry++ }
        else -> EmptyPanel("Project access ended", "Ask the project owner if you need a new invitation.")
    }
}

/**
 * Renders an authoritative shared board and relays changes to Firebase.
 * @param chat Transport used to send a deletion request directly to the owner.
 * @param identity Current member.
 * @param link Owner or invited-member access for this project.
 * @param deleteProject Shows project deletion confirmation when the owner has a local copy.
 */
@Composable
private fun SharedWorkBoard(chat: ChatRepository, identity: ChatIdentity, link: ChatLink, deleteProject: (() -> Unit)?) {
    val repository = remember { SharedWorkRepository() }
    var retry by remember { mutableIntStateOf(0) }
    val issues by remember(link.id, retry) { repository.allIssues(link.id) }.collectAsStateWithLifecycle(null)
    val sprints by remember(link.id, retry) { repository.sprints(link.id) }.collectAsStateWithLifecycle(null)
    val members by remember(chat, link.id, retry) { chat.members(link.id) }.collectAsStateWithLifecycle(null)
    val task = rememberChatTask()
    var sprintId by rememberSaveable(link.id) { mutableStateOf<String?>(null) }
    var reportSprintId by rememberSaveable(link.id) { mutableStateOf<String?>(null) }
    var showReports by rememberSaveable(link.id) { mutableStateOf(false) }
    var issueId by rememberSaveable(link.id) { mutableStateOf<String?>(null) }
    var creatingSprint by rememberSaveable(link.id) { mutableStateOf(false) }
    var creatingIssue by rememberSaveable(link.id) { mutableStateOf<WorkType?>(null) }
    var estimatingIssue by rememberSaveable(link.id, issueId) { mutableStateOf(false) }
    var removal by remember(link.id) { mutableStateOf<Removal?>(null) }
    var message by remember(link.id) { mutableStateOf<String?>(null) }
    LaunchedEffect(message) {
        if (message != null) {
            delay(4_000L)
            message = null
        }
    }
    val records = issues?.getOrNull().orEmpty()
    val roster = members?.getOrNull()
    val rosterMessage = when {
        members?.isFailure == true -> "Could not load project members."
        roster == null -> "Loading project members…"
        else -> null
    }
    val sprintRecords = sprints?.getOrNull().orEmpty()
    val sprint = sprintRecords.firstOrNull { it.id == sprintId }
    val reportSprint = sprintRecords.firstOrNull { it.id == reportSprintId }
        ?: sprint ?: sprintRecords.firstOrNull { LocalDate.now(ZoneOffset.UTC) in it.start..it.end } ?: sprintRecords.lastOrNull()
    val activeSprints = remember(sprintRecords) { sprintRecords.map(SharedSprint::id).toSet() }
    val selected = records.firstOrNull { it.id == issueId }
    val grouped = remember(records, activeSprints, sprint?.id) {
        records.filter { issue -> issue.sprintId?.takeIf { it in activeSprints } == sprint?.id }.groupBy(WorkItem::status)
    }
    val move: (String, WorkStatus) -> Boolean = { id, status ->
        if (task.busy || records.firstOrNull { it.id == id }?.status == status) false
        else {
            task.run("Could not change the status.") { repository.status(link.id, id, status) }
            true
        }
    }
    val label: (String) -> String = { kind -> if (link.owner) "Delete $kind" else "Ask owner to delete $kind" }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            Modifier.widthIn(max = 960.dp).fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                ActionHeading("Shared work", link.title) {
                    Button({ creatingIssue = WorkType.Task }, enabled = !task.busy) { Text("Add task") }
                    ActionMenu("Shared work actions", !task.busy, buildList {
                        add(MenuAction("New sprint") { creatingSprint = true })
                        add(MenuAction("Report bug") { creatingIssue = WorkType.Bug })
                        (if (showReports) reportSprint else sprint)?.let { selectedSprint ->
                            add(MenuAction(label("sprint")) { removal = Removal("sprint", selectedSprint.title, selectedSprint.id) })
                        }
                        if (link.owner && deleteProject != null) add(MenuAction("Delete project", deleteProject))
                        if (!link.owner) add(MenuAction(label("project")) { removal = Removal("project", link.title) })
                    })
                }
                ChatTaskError(task)
                message?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(!showReports, { showReports = false }, { Text("Board") })
                    FilterChip(showReports, { showReports = true }, { Text("Reports") })
                }
            }
            when {
                issues?.isFailure == true || sprints?.isFailure == true -> item {
                    EmptyPanel("Shared board could not load", "Check your connection and project access.", "Retry") { retry++ }
                }
                issues == null || sprints == null -> item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                showReports -> {
                    if (reportSprint == null) item { EmptyPanel("No sprints yet", "Create a sprint to track remaining story points.") }
                    else {
                        item {
                            BoardMenu(reportSprint.title, sprintRecords.map(SharedSprint::title), !task.busy) {
                                reportSprintId = sprintRecords[it].id
                            }
                        }
                        item {
                            key(reportSprint.id) { SharedSprintReport(repository, link.id, reportSprint, records, projectTitle = link.title) }
                        }
                    }
                }
                else -> {
                    item {
                        BoardMenu(sprint?.title ?: "Backlog", listOf("Backlog") + sprintRecords.map(SharedSprint::title), !task.busy) {
                            sprintId = sprintRecords.getOrNull(it - 1)?.id
                        }
                    }
                    item {
                        IssueLanes(link.id, WorkStatus.entries, grouped, false, move, null) { issue ->
                            val assignee = issue.details.assigneeLabel(roster).takeUnless { issue.details.assigneeUid.isBlank() }.orEmpty()
                            WorkListRow(issue, issue.id.take(8).uppercase(), assignee) { issueId = issue.id }
                        }
                    }
                }
            }
        }
    }
    if (creatingSprint) SprintDialog(task.busy, { creatingSprint = false }) { title, start, end ->
        task.run("Could not add the sprint. Check the name and dates.") {
            repository.addSprint(link.id, identity.uid, title, start, end)
            creatingSprint = false
        }
    }
    creatingIssue?.let { type ->
        TaskDialog(null, task.busy, { creatingIssue = null }, type = type) { title, body, points ->
            task.run("Could not add the issue. Check project access and the text length.") {
                repository.addIssue(link.id, identity.uid, title, body, type, (if (showReports) reportSprint else sprint)?.id, points)
                creatingIssue = null
            }
        }
    }
    if (selected != null && removal == null && !estimatingIssue) SharedIssueSheet(
        selected, sprintRecords, roster, rosterMessage, { retry++ }, identity.uid, task, { issueId = null },
        label(if (selected.type == WorkType.Bug) "bug report" else "task"),
        destructive = link.owner,
        move = { move(selected.id, it) },
        assign = { destination ->
            task.run("Could not move the issue.") { repository.assign(link.id, selected.id, destination) }
        },
        assignMember = { member ->
            val uid = member?.uid
            if (selected.details.assigneeUid != uid.orEmpty()) task.run("Could not update the assignee. Check project membership and try again.") {
                repository.assignMember(link.id, selected.id, uid)
            }
        },
        editEstimate = { estimatingIssue = true },
        setCompletedOn = { date ->
            task.run("Could not update the completion date.") { repository.setCompletedOn(link.id, selected.id, date) }
        },
        remove = { removal = Removal(if (selected.type == WorkType.Bug) "bug report" else "task", selected.title, selected.id) },
    )
    if (selected != null && estimatingIssue) {
        StoryPointsDialog(selected.storyPoints, task.busy, { estimatingIssue = false }, task.error) { points ->
            task.run("Could not save the story points. Check your connection and try again.") {
                repository.estimate(link.id, selected.id, points)
                estimatingIssue = false
            }
        }
    }
    removal?.let { target ->
        WorkRemovalDialog(target.kind, target.title, link.owner, task.busy, { removal = null }) {
            task.run(if (link.owner) "Could not delete this item." else "Could not send the request. Try again.") {
                if (link.owner) {
                    repository.erase(link.id, checkNotNull(target.id), target.kind == "sprint")
                    if (issueId == target.id) issueId = null
                    message = "Deleted."
                } else {
                    val reference = target.id?.take(8)?.uppercase()?.let { " ($it)" }.orEmpty()
                    chat.sendToOwner(link.id, identity.uid,
                        "Please delete the ${target.kind} “${target.title}”$reference in “${link.title}”.")
                    message = "Request sent to the project owner."
                }
                removal = null
            }
        }
    }
}

/**
 * Shows a shared issue's details, assignment, and role-aware deletion action.
 * @param issue Active shared issue.
 * @param sprints Available destinations.
 * @param members Current project roster, if loaded.
 * @param rosterMessage Feedback when the roster has not loaded.
 * @param retryMembers Retries a failed roster load.
 * @param currentUid Signed-in account.
 * @param task Tracks a mutation and its error.
 * @param dismiss Closes the sheet.
 * @param removeLabel Owner deletion or member request label.
 * @param move Updates workflow status.
 * @param assign Updates the sprint assignment.
 * @param assignMember Updates or clears the assignee.
 * @param editEstimate Opens the story points editor.
 * @param setCompletedOn Updates or clears the completion date.
 * @param remove Opens confirmation for the role-aware action.
 */
@Composable
private fun SharedIssueSheet(
    issue: WorkItem, sprints: List<SharedSprint>, members: List<ChatMember>?, rosterMessage: String?,
    retryMembers: () -> Unit, currentUid: String, task: ChatTask, dismiss: () -> Unit, removeLabel: String,
    destructive: Boolean = false, move: (WorkStatus) -> Unit, assign: (String?) -> Unit,
    assignMember: (ChatMember?) -> Unit, editEstimate: () -> Unit, setCompletedOn: (LocalDate?) -> Unit, remove: () -> Unit,
) {
    WorkspaceSheet(dismiss, canDismiss = !task.busy) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            ActionHeading(issue.title) {
                WorkIndicators(issue.status, issue.type)
            }
            Text(issue.description.ifBlank { "No description added." })
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BoardMenu(issue.status.storedValue, WorkStatus.entries.map(WorkStatus::storedValue), !task.busy) {
                    move(WorkStatus.entries[it])
                }
                BoardMenu(sprints.firstOrNull { it.id == issue.sprintId }?.title ?: "Backlog",
                    listOf("Backlog") + sprints.map(SharedSprint::title), !task.busy) {
                    assign(sprints.getOrNull(it - 1)?.id)
                }
            }
            AssigneeDropdown(members.orEmpty(), currentUid, issue.details.assigneeLabel(members), !task.busy && members != null,
                rosterMessage, select = assignMember)
            if (members == null && rosterMessage == "Could not load project members.") {
                TextButton(retryMembers, enabled = !task.busy) { Text("Retry members") }
            }
            OutlinedButton(editEstimate, enabled = !task.busy) { Text("Story points · ${issue.storyPoints ?: "Unestimated"}") }
            NativeDateButton(
                label = "Date completed",
                date = issue.details.completedOn ?: LocalDate.now(),
                enabled = !task.busy,
                showDate = issue.details.completedOn != null,
            ) { date -> setCompletedOn(date) }
            if (issue.details.completedOn != null && issue.status != WorkStatus.Done) {
                TextButton(onClick = { setCompletedOn(null) }, enabled = !task.busy) { Text("Clear date completed") }
            }
            ChatTaskError(task)
            TextButton(remove, enabled = !task.busy) {
                Text(removeLabel, color = if (destructive && !task.busy) MaterialTheme.colorScheme.error else LocalContentColor.current)
            }
        }
    }
}
