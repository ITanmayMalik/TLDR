package com.tldr.workspace.feature.work.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tldr.workspace.app.WorkspaceModel
import com.tldr.workspace.core.design.ActionMenu
import com.tldr.workspace.core.design.AppIcon
import com.tldr.workspace.core.design.EmptyPanel
import com.tldr.workspace.core.design.MenuAction
import com.tldr.workspace.core.design.TldrIcon
import com.tldr.workspace.core.design.accessibleLabel
import com.tldr.workspace.data.WorkStatus
import com.tldr.workspace.feature.overview.ui.StatusBreakdown
import com.tldr.workspace.feature.overview.ui.WorkListHeading
import com.tldr.workspace.feature.overview.ui.WorkListRow
import com.tldr.workspace.feature.projects.data.Project
import com.tldr.workspace.feature.work.data.WorkChange
import com.tldr.workspace.feature.work.data.WorkEdit
import com.tldr.workspace.feature.work.data.WorkItem
import com.tldr.workspace.feature.work.data.WorkType
import com.tldr.workspace.feature.work.data.createSprint
import com.tldr.workspace.feature.work.data.deleteSprint
import com.tldr.workspace.feature.work.data.issueKey
import com.tldr.workspace.feature.work.data.issuePrefix
import com.tldr.workspace.feature.work.data.matchesIssueQuery
import com.tldr.workspace.feature.work.data.move
import com.tldr.workspace.feature.work.data.reportBug
import com.tldr.workspace.feature.work.data.saveTask
import com.tldr.workspace.feature.work.data.setStatus
import com.tldr.workspace.ui.WorkView
import java.time.LocalDate

/**
 * Displays the project board, backlog, or sprint reports.
 * @param project Active project and work records.
 * @param model Workspace write operations.
 * @param saving Whether a write is in progress.
 * @param actor Local name attributed to issue updates.
 * @param initialView Starting work destination.
 * @param openIssue Opens an issue by ID.
 */
@Composable
internal fun WorkPage(
    project: Project, model: WorkspaceModel, saving: Boolean, actor: String,
    initialView: WorkView, openIssue: (String) -> Unit,
) {
    val today = LocalDate.now()
    val activeSprint = project.sprints.firstOrNull { today in it.chart.start..it.chart.end }
    var sprintId by rememberSaveable(project.id) { mutableStateOf(activeSprint?.id) }
    var reportSprintId by rememberSaveable(project.id) { mutableStateOf(activeSprint?.id ?: project.sprints.lastOrNull()?.id) }
    var reportByPoints by rememberSaveable(project.id) { mutableStateOf(true) }
    var view by rememberSaveable(project.id, initialView) { mutableStateOf(initialView) }
    var status by rememberSaveable(project.id) { mutableStateOf<WorkStatus?>(null) }
    var panel by rememberSaveable(project.id) { mutableStateOf<String?>(null) }
    val search = rememberTextFieldState()
    val focus = LocalFocusManager.current
    val sprint = project.sprints.firstOrNull { it.id == sprintId }.takeIf { view == WorkView.Board }
    val reportSprint = project.sprints.firstOrNull { it.id == reportSprintId } ?: project.sprints.lastOrNull()
    val prefix = project.issuePrefix()
    val query = search.text.toString().trim()
    val work = remember(project.tasks, sprint?.id, query, prefix) {
        project.tasks.filter { it.sprintId == sprint?.id && it.matchesIssueQuery(query, prefix) }
    }
    val grouped = remember(work) { work.groupBy(WorkItem::status) }
    val moveIssue: (String, WorkStatus) -> Boolean = { id, next ->
        val issue = work.firstOrNull { it.id == id }
        if (saving || issue == null || issue.status == next) false
        else model.updateWork(WorkChange(project.id, id, WorkEdit.Status(issue.status, next)), actor) {
                if (status != null) status = next
        }
    }
    val dismiss = { panel = null }

    Column(Modifier.fillMaxSize()) {
        SecondaryTabRow(selectedTabIndex = view.ordinal) {
            WorkView.entries.forEach { destination ->
                Tab(selected = view == destination, onClick = {
                    focus.clearFocus()
                    view = destination
                    status = null
                }, text = { Text(destination.label) })
            }
        }
        key(view) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                item {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.Center) {
                        when (view) {
                            WorkView.Board -> BoardMenu(sprint?.title ?: "Backlog", listOf("Backlog") + project.sprints.map { it.title },
                                !saving) { index -> sprintId = project.sprints.getOrNull(index - 1)?.id; status = null }
                            WorkView.Reports -> if (reportSprint != null) {
                                BoardMenu(reportSprint.title, project.sprints.map { it.title }, !saving) { index ->
                                    reportSprintId = project.sprints[index].id
                                }
                            }
                            WorkView.Backlog -> Unit
                        }
                        if (view == WorkView.Reports) {
                            TextButton(enabled = !saving, onClick = { panel = "sprint" }) { Text("New sprint") }
                            if (reportSprint != null) ActionMenu("Sprint actions", !saving, listOf(
                                MenuAction("Delete sprint") { panel = "delete:${reportSprint.id}" },
                            ))
                        } else {
                            Button(enabled = !saving, onClick = { panel = "task" }, contentPadding = PaddingValues(horizontal = 13.dp)) {
                                TldrIcon(AppIcon.Add)
                                Text("Issue", Modifier.padding(start = 4.dp))
                            }
                            ActionMenu("Work actions", !saving, buildList {
                                add(MenuAction("Report bug") { panel = "bug" })
                                add(MenuAction("New sprint") { panel = "sprint" })
                                sprint?.let { add(MenuAction("Delete sprint") { panel = "delete:${it.id}" }) }
                            })
                        }
                    }
                }
                if (view == WorkView.Reports) {
                    if (reportSprint == null) {
                        item { EmptyPanel("No sprints yet", "Create a sprint to track remaining work over time.") }
                    } else {
                        val sprintIssues = project.tasks.filter { it.sprintId == reportSprint.id }
                        item {
                            BoardMenu(if (reportByPoints) "Story points" else "Issue count", listOf("Story points", "Issue count"), true) {
                                reportByPoints = it == 0
                            }
                            SprintBurndown(if (reportByPoints) reportSprint.pointChart else reportSprint.chart, reportByPoints,
                                sprintIssues.count { it.status != WorkStatus.Done && it.storyPoints == null })
                        }
                        item { StatusBreakdown("Work by status", sprintIssues) }
                    }
                } else {
                    item {
                        OutlinedTextField(state = search, label = { Text("Search issues") }, modifier = Modifier.fillMaxWidth(),
                            leadingIcon = { TldrIcon(AppIcon.Search) }, lineLimits = TextFieldLineLimits.SingleLine)
                    }
                    if (view == WorkView.Board) {
                        item {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                item { FilterChip(status == null, { status = null }, { Text("All ${work.size}") }) }
                                items(WorkStatus.entries, key = { it.name }) { candidate ->
                                    val drop = rememberIssueDrop(project.id, candidate, moveIssue)
                                    FilterChip(
                                        selected = status == candidate || drop.highlighted,
                                        modifier = drop.modifier,
                                        onClick = { status = candidate },
                                        label = { Text("${candidate.storedValue} ${grouped[candidate].orEmpty().size}") },
                                    )
                                }
                            }
                        }
                        item {
                            IssueLanes(project.id, status?.let(::listOf) ?: WorkStatus.entries, grouped, query.isNotBlank(),
                                moveIssue, create = if (!saving) { lane -> panel = lane.name } else null) { task ->
                                val issueKey = task.issueKey(prefix)
                                BoardIssueCard(task, issueKey, saving,
                                    Modifier.issueCardGestures(project.id, task.id, issueKey, !saving) { openIssue(task.id) }) { next ->
                                    moveIssue(task.id, next)
                                }
                            }
                        }
                    } else {
                        item {
                            BoardMenu(status?.storedValue ?: "All statuses",
                                listOf("All statuses") + WorkStatus.entries.map { it.storedValue }, !saving) { index ->
                                status = WorkStatus.entries.getOrNull(index - 1)
                            }
                        }
                        val backlog = if (status == null) work else grouped[status].orEmpty()
                        if (backlog.isEmpty()) item {
                            EmptyPanel(if (query.isBlank()) "No matching work" else "No matching issues",
                                "Try another filter or add an issue to the backlog.")
                        }
                        WorkStatus.entries.forEach { candidate ->
                            val issues = grouped[candidate].orEmpty()
                            if (issues.isNotEmpty() && (status == null || status == candidate)) {
                                item(key = candidate.name) { WorkListHeading(candidate, issues.size) }
                                items(issues, key = { it.id }) { issue ->
                                    WorkListRow(issue, issue.issueKey(prefix), issue.details.assignee) { openIssue(issue.id) }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    val requestedStatus = WorkStatus.entries.firstOrNull { it.name == panel }
    val deleting = project.sprints.firstOrNull { "delete:${it.id}" == panel }
    when {
        deleting != null -> WorkRemovalDialog("sprint", deleting.title, true, saving, dismiss) {
            model.save({ deleteSprint(project.id, deleting.id) }, dismiss)
        }
        panel == "sprint" -> SprintDialog(saving, dismiss) { title, start, end ->
            model.saveRecord({ createSprint(project.id, title, start, end) }) { id ->
                sprintId = id
                reportSprintId = id
                status = null
                if (view == WorkView.Backlog) view = WorkView.Board
                dismiss()
            }
        }
        panel == "task" || requestedStatus != null -> TaskDialog(null, saving, dismiss) { title, description, points ->
            model.saveRecord({
                val id = saveTask(project.id, null, sprint?.id, WorkType.Task, title, description, actor, points)
                if (requestedStatus != null && requestedStatus != WorkStatus.NotStarted)
                    setStatus(project.id, id, requestedStatus, actor)
                id
            }) { id -> dismiss(); openIssue(id) }
        }
        panel == "bug" -> BugReportDialog(BugReportDraft(), saving, dismiss) { report ->
            model.saveRecord({ reportBug(project.id, sprint?.id, report.title, report.description(), null, actor) }) { id ->
                dismiss()
                openIssue(id)
            }
        }
    }
}

/**
 * Shows a compact card that opens the issue and offers a quick status menu.
 * @param issue Issue to display.
 * @param key Project-prefixed issue identifier.
 * @param saving Whether the menu is disabled.
 * @param modifier Card click and drag interactions.
 * @param move Changes issue status.
 */
@Composable
private fun BoardIssueCard(issue: WorkItem, key: String, saving: Boolean, modifier: Modifier,
    move: (WorkStatus) -> Unit) {
    Card(modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest)) {
        Column(Modifier.padding(start = 12.dp, top = 12.dp, end = 6.dp)) {
            Text(issue.title, Modifier.padding(end = 6.dp), style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold, maxLines = 3, overflow = TextOverflow.Ellipsis)
            if (issue.details.labels.isNotEmpty()) Text(issue.details.labels.first(), Modifier.padding(top = 5.dp),
                color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelMedium,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                WorkIndicators(issue.status, issue.type)
                Column(Modifier.weight(1f)) {
                    Text(listOfNotNull(key, issue.storyPoints?.let { "$it pts" }).joinToString(" · "),
                        color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
                    if (issue.details.assignee.isNotBlank()) Text(issue.details.assignee, style = MaterialTheme.typography.labelSmall,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Box {
                    var expanded by remember { mutableStateOf(false) }
                    IconButton(enabled = !saving, onClick = { expanded = true },
                        modifier = Modifier.accessibleLabel("Change status for $key")) { TldrIcon(AppIcon.More) }
                    DropdownMenu(expanded && !saving, { expanded = false }) {
                        WorkStatus.entries.forEach { next ->
                            DropdownMenuItem(text = { Text(next.storedValue) }, enabled = next != issue.status, onClick = {
                                expanded = false
                                move(next)
                            })
                        }
                    }
                }
            }
        }
    }
}
