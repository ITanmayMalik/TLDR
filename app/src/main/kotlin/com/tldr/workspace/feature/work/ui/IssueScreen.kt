package com.tldr.workspace.feature.work.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tldr.workspace.app.WorkspaceModel
import com.tldr.workspace.core.design.ActionMenu
import com.tldr.workspace.core.design.MenuAction
import com.tldr.workspace.core.design.headingLabel
import com.tldr.workspace.data.IssuePriority
import com.tldr.workspace.data.WorkStatus
import com.tldr.workspace.feature.chat.data.ChatIdentity
import com.tldr.workspace.feature.chat.data.ChatMember
import com.tldr.workspace.feature.chat.data.ChatRepository
import com.tldr.workspace.feature.chat.data.projectChatId
import com.tldr.workspace.feature.projects.data.Project
import com.tldr.workspace.feature.work.data.IssueDetails
import com.tldr.workspace.feature.work.data.Sprint
import com.tldr.workspace.feature.work.data.WorkChange
import com.tldr.workspace.feature.work.data.WorkEdit
import com.tldr.workspace.feature.work.data.WorkItem
import com.tldr.workspace.feature.work.data.addIssueComment
import com.tldr.workspace.feature.work.data.deleteTask
import com.tldr.workspace.feature.work.data.issueKey
import com.tldr.workspace.feature.work.data.issuePrefix
import com.tldr.workspace.feature.work.data.saveIssueDetails
import com.tldr.workspace.feature.work.data.saveTask
import com.tldr.workspace.feature.work.data.setCompletedOn
import com.tldr.workspace.feature.work.data.estimateTask
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/**
 * Displays an issue and its editable details, workflow controls, and local discussion.
 * @param project Project containing the issue.
 * @param issue Issue to display.
 * @param model Workspace write operations.
 * @param saving Whether another write is pending.
 * @param actor Local display name for edits and comments.
 * @param identity Signed-in project owner.
 * @param chat Source of the project's invited members.
 * @param afterDelete Returns to the issue list after the owner deletes it.
 */
@Composable
internal fun IssuePage(
    project: Project, issue: WorkItem, model: WorkspaceModel, saving: Boolean, actor: String,
    identity: ChatIdentity, chat: ChatRepository, afterDelete: () -> Unit,
) {
    var editing by rememberSaveable { mutableStateOf(false) }
    var editingFields by rememberSaveable { mutableStateOf(false) }
    var editingPoints by rememberSaveable { mutableStateOf(false) }
    var deleting by rememberSaveable { mutableStateOf(false) }
    val comment = rememberTextFieldState()
    val context = LocalContext.current
    val sprint = project.sprints.firstOrNull { it.id == issue.sprintId }
    val key = issue.issueKey(project.issuePrefix())
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 760.dp).fillMaxSize()) {
            LazyColumn(
                Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        WorkIndicators(issue.status, issue.type)
                        Text("$key  ·  ${issue.type.name}", Modifier.weight(1f), style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        ActionMenu("Issue actions", !saving, listOf(
                            MenuAction("Edit title and description") { editing = true },
                            MenuAction("Edit details") { editingFields = true },
                            MenuAction("Delete task") { deleting = true },
                        ))
                    }
                    Text(issue.title, Modifier.padding(top = 10.dp, bottom = 8.dp).headingLabel(),
                        style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        BoardMenu(issue.status.storedValue, WorkStatus.entries.map { it.storedValue }, !saving) { index ->
                            model.updateWork(WorkChange(project.id, issue.id, WorkEdit.Status(issue.status, WorkStatus.entries[index])), actor)
                        }
                        BoardMenu(sprint?.title ?: "Backlog", listOf("Backlog") + project.sprints.map { it.title }, !saving) { index ->
                            val next = project.sprints.getOrNull(index - 1)?.id
                            model.updateWork(WorkChange(project.id, issue.id, WorkEdit.Sprint(issue.sprintId, next)), actor)
                        }
                    }
                }
                item {
                    IssueSection("Description") {
                        Text(issue.description.ifBlank { "No description added." })
                        issue.attachment?.let { file ->
                            OutlinedButton(onClick = { openBugAttachment(context, model.attachmentFile(file), file.mime) },
                                enabled = !saving) { Text(file.name) }
                        }
                    }
                }
                item {
                    IssueSection("Details") {
                        IssueField("Assignee", issue.details.assignee.ifBlank { "Unassigned" })
                        OutlinedButton(onClick = { editingPoints = true }, enabled = !saving) {
                            Text("Story points · ${issue.storyPoints ?: "Unestimated"}")
                        }
                        IssueField("Priority", issue.details.priority.name)
                        IssueField("Due date", issue.details.due?.displayDate() ?: "No due date")
                        if (issue.status == WorkStatus.Done) {
                            NativeDateButton(
                                label = "Date completed",
                                date = issue.details.completedOn ?: LocalDate.now(),
                                enabled = !saving,
                                showDate = issue.details.completedOn != null,
                            ) { date ->
                                model.save({ setCompletedOn(project.id, issue.id, date, actor) })
                            }
                        } else {
                            IssueField("Date completed", issue.details.completedOn?.displayDate() ?: "Not completed")
                        }
                        IssueField("Labels", issue.details.labels.joinToString(" · ").ifBlank { "No labels" })
                    }
                }
                item {
                    Text("Comments · ${issue.comments.size}", Modifier.headingLabel(), style = MaterialTheme.typography.titleMedium)
                    if (issue.comments.isEmpty()) Text("Start the discussion below.",
                        Modifier.padding(top = 4.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                items(issue.comments, key = { it.id }) { message ->
                    Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainer) {
                        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("${message.author} · ${message.at.displayTime()}", style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(message.body)
                        }
                    }
                }
            }
            HorizontalDivider()
            Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 8.dp)) {
                OutlinedTextField(
                    state = comment, enabled = !saving, modifier = Modifier.fillMaxWidth(), label = { Text("Add a comment") },
                    lineLimits = TextFieldLineLimits.MultiLine(1, 3), isError = comment.text.length > 4_000,
                    supportingText = if (comment.text.length > 4_000) { { Text("Limit of 4,000 characters") } } else null,
                )
                TextButton(
                    modifier = Modifier.align(Alignment.End),
                    enabled = !saving && comment.text.isNotBlank() && comment.text.length <= 4_000,
                    onClick = {
                        val body = comment.text.toString()
                        model.save({ addIssueComment(project.id, issue.id, actor, body) }) {
                            comment.setTextAndPlaceCursorAtEnd("")
                        }
                    },
                ) { Text("Post comment") }
            }
        }
    }
    if (editing) TaskDialog(issue, saving, { editing = false }) { title, description, _ ->
        model.save({ saveTask(project.id, issue.id, issue.sprintId, issue.type, title, description, actor) }) { editing = false }
    }
    if (editingPoints) StoryPointsDialog(issue.storyPoints, saving, { editingPoints = false }) { points ->
        model.save({ estimateTask(project.id, issue.id, points, actor) }) { editingPoints = false }
    }
    if (editingFields) IssueDetailsDialog(project.id, issue.status, issue.details, identity, chat, saving, { editingFields = false }) { details ->
        model.save({ saveIssueDetails(project.id, issue.id, details, actor) }) { editingFields = false }
    }
    if (deleting) WorkRemovalDialog("task", issue.title, true, saving, { deleting = false }) {
        model.save({ deleteTask(project.id, issue.id) }, afterDelete)
    }
}

/**
 * Presents related information in an issue overview.
 * @param title Section heading.
 * @param content Section body.
 */
@Composable
private fun IssueSection(title: String, content: @Composable ColumnScope.() -> Unit) {
    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, Modifier.headingLabel(), style = MaterialTheme.typography.titleMedium)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
        }
    }
}

/**
 * Pairs a field label with its current value.
 * @param label Human-readable field name.
 * @param value Current field value.
 */
@Composable
private fun IssueField(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(label, Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, Modifier.weight(2f))
    }
}

/**
 * Collects issue metadata in one form.
 * @param projectId ID of the private project.
 * @param current Saved issue details.
 * @param identity Signed-in owner, available even for projects without chat.
 * @param chat Source of the project's live membership.
 * @param saving Whether a save is pending.
 * @param close Closes the form.
 * @param submit Receives the edited issue details.
 */
@Composable
private fun IssueDetailsDialog(
    projectId: String, status: WorkStatus, current: IssueDetails, identity: ChatIdentity, chat: ChatRepository,
    saving: Boolean, close: () -> Unit, submit: (IssueDetails) -> Unit,
) {
    val space = projectChatId(identity.uid, projectId)
    val link by remember(chat, identity.uid, space) { chat.link(identity.uid, space) }.collectAsStateWithLifecycle(null)
    val shared = link?.getOrNull() != null
    val roster = if (shared) {
        val members by remember(chat, space) { chat.members(space) }.collectAsStateWithLifecycle(null)
        members
    } else null
    val self = ChatMember(identity.uid, identity.name, true)
    val available = listOf(self) + roster?.getOrNull().orEmpty().filterNot { it.uid == identity.uid }
    val rosterMessage = when {
        link?.isFailure == true || roster?.isFailure == true -> "Could not load project members."
        link == null || (shared && roster == null) -> "Loading project members…"
        else -> null
    }
    var assigneeUid by rememberSaveable { mutableStateOf(current.assigneeUid) }
    var assigneeName by rememberSaveable { mutableStateOf(current.assignee) }
    var assignmentChanged by rememberSaveable { mutableStateOf(false) }
    val assignee = current.copy(assignee = assigneeName, assigneeUid = assigneeUid)
    val selectedMember = available.firstOrNull { it.uid == assigneeUid }
    val canSaveAssignment = !assignmentChanged || assigneeUid.isBlank() || selectedMember != null
    val labels = rememberTextFieldState(current.labels.joinToString(", "))
    var priority by rememberSaveable { mutableStateOf(current.priority) }
    var dueDay by rememberSaveable { mutableStateOf(current.due?.toEpochDay()) }
    val due = dueDay?.let(LocalDate::ofEpochDay)
    var completedDay by rememberSaveable { mutableStateOf(current.completedOn?.toEpochDay()) }
    val completedOn = completedDay?.let(LocalDate::ofEpochDay)
    AlertDialog(
        onDismissRequest = { if (!saving) close() },
        title = { Text("Edit issue details") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                AssigneeDropdown(available, identity.uid, selectedMember?.name
                    ?: assignee.assigneeLabel(available.takeIf { rosterMessage == null }), !saving, rosterMessage) { member ->
                    assigneeUid = member?.uid.orEmpty()
                    assigneeName = member?.name.orEmpty()
                    assignmentChanged = true
                }
                BoardMenu("Priority · ${priority.name}", IssuePriority.entries.map { it.name }, !saving) {
                    priority = IssuePriority.entries[it]
                }
                NativeDateButton("Due date", due ?: LocalDate.now(), !saving, showDate = due != null) { dueDay = it.toEpochDay() }
                if (due != null) TextButton(onClick = { dueDay = null }, enabled = !saving) { Text("Clear due date") }
                NativeDateButton("Date completed", completedOn ?: LocalDate.now(), !saving, showDate = completedOn != null) {
                    completedDay = it.toEpochDay()
                }
                if (completedOn != null && status != WorkStatus.Done) {
                    TextButton(onClick = { completedDay = null }, enabled = !saving) { Text("Clear date completed") }
                }
                BoardField("Labels, separated by commas", labels, saving, singleLine = true)
            }
        },
        confirmButton = {
            TextButton(enabled = !saving && canSaveAssignment, onClick = {
                submit(assignee.copy(assignee = selectedMember?.name ?: assigneeName,
                    priority = priority, due = due, completedOn = completedOn, labels = labels.text.toString().split(',')))
            }) { Text("Save details") }
        },
        dismissButton = { TextButton(onClick = close, enabled = !saving) { Text("Cancel") } },
    )
}

/**
 * Formats an event timestamp in the device's time zone and locale.
 * @return A localized short date and time.
 */
internal fun Instant.displayTime(): String = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT)
    .withZone(ZoneId.systemDefault()).format(this)
