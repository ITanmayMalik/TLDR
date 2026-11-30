package com.tldr.workspace.feature.overview.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tldr.workspace.core.design.ActionMenu
import com.tldr.workspace.core.design.AppIcon
import com.tldr.workspace.core.design.EmptyPanel
import com.tldr.workspace.core.design.EntryCard
import com.tldr.workspace.core.design.MenuAction
import com.tldr.workspace.core.design.TldrIcon
import com.tldr.workspace.core.design.WorkspaceSearchField
import com.tldr.workspace.core.design.accessibleLabel
import com.tldr.workspace.core.design.headingLabel
import com.tldr.workspace.core.workspace.Workspace
import com.tldr.workspace.data.WorkStatus
import com.tldr.workspace.feature.projects.data.Project
import com.tldr.workspace.feature.work.data.Sprint
import com.tldr.workspace.feature.work.data.WorkActivity
import com.tldr.workspace.feature.work.data.WorkItem
import com.tldr.workspace.feature.work.data.issueKey
import com.tldr.workspace.feature.work.data.issuePrefix
import com.tldr.workspace.feature.work.data.isAssignedTo
import com.tldr.workspace.feature.work.data.matchesIssueQuery
import com.tldr.workspace.feature.work.ui.BoardMenu
import com.tldr.workspace.feature.work.ui.WorkIndicators
import com.tldr.workspace.feature.work.ui.displayTime
import com.tldr.workspace.ui.HubTab
import com.tldr.workspace.ui.WorkView

private data class ProjectIssue(val project: Project, val issue: WorkItem)
private data class ProjectEvent(val item: ProjectIssue, val event: WorkActivity)

/**
 * Presents workspace-wide issue search, dashboard, activity, and project shortcuts.
 * @param tab Selected workspace destination.
 * @param projects Projects saved on this device.
 * @param accountUid Signed-in account for assignments.
 * @param actor Local display name used by assignment filters.
 * @param recentProjects IDs of projects opened during this session.
 * @param openProject Opens a project in its requested work view or Notes by default.
 * @param openIssue Opens an issue in its project.
 * @param projectActions Shows actions for a project card.
 * @param showProjects Switches to the project browser.
 * @param showAllWork Switches to the workspace issue list.
 */
@Composable
internal fun WorkspaceHub(
    tab: HubTab, projects: List<Project>, accountUid: String, actor: String, recentProjects: List<String>,
    openProject: (String, WorkView?) -> Unit, openIssue: (String, String) -> Unit, projectActions: (String) -> Unit,
    showProjects: () -> Unit, showAllWork: () -> Unit,
) {
    val query = rememberTextFieldState()
    var openOnly by rememberSaveable { mutableStateOf(true) }
    var mineOnly by rememberSaveable { mutableStateOf(false) }
    var selectedProject by rememberSaveable { mutableStateOf<String?>(null) }
    val issues = remember(projects) { projects.flatMap { project -> project.tasks.map { ProjectIssue(project, it) } } }
    val activity = remember(projects) {
        projects.flatMap { project ->
            val byId = project.tasks.associateBy { it.id }
            project.workActivity.mapNotNull { event ->
                byId[event.issueId]?.let { ProjectEvent(ProjectIssue(project, it), event) }
            }
        }.sortedByDescending { it.event.at }
    }
    val openCount = remember(issues) { issues.count { it.issue.status != WorkStatus.Done } }
    val assignments = remember(issues, accountUid, actor) {
        issues.filter {
            it.issue.status != WorkStatus.Done && it.issue.details.isAssignedTo(accountUid, actor)
        }
    }
    val search = query.text.toString().trim()
    val projectOrder = recentProjects.mapNotNull { id -> projects.firstOrNull { it.id == id } }
        .ifEmpty { projects.take(4) }
    val pick = { item: ProjectIssue -> openIssue(item.project.id, item.issue.id) }

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(Modifier.widthIn(max = 880.dp).fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(if (tab == HubTab.Work) 6.dp else 12.dp)) {
            when (tab) {
                HubTab.Home -> {
                    item {
                        Surface(shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.primaryContainer) {
                            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text("Your workspace", Modifier.headingLabel(), style = MaterialTheme.typography.headlineSmall,
                                        fontWeight = FontWeight.SemiBold)
                                    if (projects.isNotEmpty()) {
                                        Text(
                                            "${projects.size} ${if (projects.size == 1) "project" else "projects"} · $openCount open",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                                        )
                                    }
                                }
                                HubSearch(query, onAccent = true)
                            }
                        }
                    }
                    if (search.isNotBlank()) {
                        val matches = issues.filter { it.issue.matchesIssueQuery(search, it.project.issuePrefix()) }
                        val projectMatches = projects.filter { it.title.contains(search, ignoreCase = true) }
                        items(projectMatches, key = { "project-${it.id}" }) { project ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.weight(1f)) {
                                    EntryCard(project.title, "${project.notes.size} notes · ${project.tasks.size} issues", AppIcon.Projects,
                                        longPress = { projectActions(project.id) }) {
                                        openProject(project.id, null)
                                    }
                                }
                                ActionMenu("Actions for ${project.title}", true, listOf(
                                    MenuAction("Open board") { openProject(project.id, WorkView.Board) },
                                ))
                            }
                        }
                        items(matches, key = { "issue-${it.project.id}-${it.issue.id}" }) { HubIssue(it, pick) }
                        if (projectMatches.isEmpty() && matches.isEmpty()) item {
                            EmptyPanel("No results", "Search for a project, issue title, or issue key.")
                        }
                    } else {
                        item {
                            HubHeading(if (recentProjects.isEmpty()) "Projects" else "Recent projects",
                                if (projectOrder.isNotEmpty()) "Browse" else null, showProjects)
                        }
                        if (projectOrder.isEmpty()) item {
                            EmptyPanel("No projects yet", "Open the demo or create a project.", "Browse projects", showProjects)
                        }
                        items(projectOrder.take(4), key = { it.id }) { project ->
                            EntryCard(project.title, "${project.notes.size} notes · ${project.tasks.size} issues", AppIcon.Projects,
                                longPress = { projectActions(project.id) }) {
                                openProject(project.id, null)
                            }
                        }
                        if (activity.isNotEmpty()) {
                            item { HubHeading("Recent work") }
                            items(activity.take(4), key = { it.event.id }) { HubEvent(it, pick) }
                        }
                    }
                }
                HubTab.Work -> {
                    item { HubSearch(query) }
                    item {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            FilterChip(openOnly, { openOnly = !openOnly }, { Text("Open only") })
                            FilterChip(mineOnly, { mineOnly = !mineOnly }, { Text("Assigned to me") })
                            if (projects.size > 1) {
                                val project = projects.firstOrNull { it.id == selectedProject }
                                BoardMenu(project?.title ?: "All projects", listOf("All projects") + projects.map { it.title }, true) {
                                    selectedProject = projects.getOrNull(it - 1)?.id
                                }
                            }
                        }
                    }
                    val matching = issues.filter {
                        (!openOnly || it.issue.status != WorkStatus.Done) &&
                            (!mineOnly || it.issue.details.isAssignedTo(accountUid, actor)) &&
                            (selectedProject == null || it.project.id == selectedProject) &&
                            it.issue.matchesIssueQuery(search, it.project.issuePrefix())
                    }
                    if (matching.isEmpty()) item { EmptyPanel("No matching issues", "Try clearing a filter or searching for another issue.") }
                    WorkStatus.entries.forEach { status ->
                        val group = matching.filter { it.issue.status == status }
                        if (group.isNotEmpty()) {
                            item(key = status.name) { WorkListHeading(status, group.size) }
                            items(group, key = { "${it.project.id}-${it.issue.id}" }) { HubIssue(it, pick) }
                        }
                    }
                }
                HubTab.Insights -> {
                    item { StatusBreakdown("Workspace overview", issues.map { it.issue }) }
                    item { HubHeading("Assigned to me", "All Works", showAllWork) }
                    if (assignments.isEmpty()) item {
                        EmptyPanel("No open assignments", "Open issues assigned to you will appear here.")
                    }
                    items(assignments, key = { "${it.project.id}-${it.issue.id}" }) { HubIssue(it, pick) }
                    if (projects.any { it.sprints.isNotEmpty() }) item { HubHeading("Sprint reports") }
                    items(projects.filter { it.sprints.isNotEmpty() }, key = { it.id }) { project ->
                        EntryCard(project.title, "${project.sprints.size} sprints", AppIcon.Insights) {
                            openProject(project.id, WorkView.Reports)
                        }
                    }
                }
                HubTab.Projects, HubTab.Chats -> Unit
            }
        }
    }
}

/**
 * Presents a shared project and issue search field.
 * @param query Search text and selection.
 */
@Composable
private fun HubSearch(query: TextFieldState, onAccent: Boolean = false) {
    WorkspaceSearchField(
        query,
        "Search",
        containerColor = if (onAccent) MaterialTheme.colorScheme.surface else Color.Unspecified,
    )
}

/**
 * Displays an issue with its project context.
 * @param item Project and issue shown in the row.
 * @param open Navigates to the selected issue.
 */
@Composable
private fun HubIssue(item: ProjectIssue, open: (ProjectIssue) -> Unit) {
    WorkListRow(item.issue, item.issue.issueKey(item.project.issuePrefix()), item.project.title) { open(item) }
}

/**
 * Displays a local issue change and links to the issue.
 * @param item Event and its linked issue.
 * @param open Navigates to the event's issue.
 */
@Composable
private fun HubEvent(item: ProjectEvent, open: (ProjectIssue) -> Unit) {
    val event = item.event
    val issue = item.item.issue
    val project = item.item.project
    Card(onClick = { open(item.item) }, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            WorkIndicators(event.status ?: issue.status, issue.type)
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text("${event.actor} ${event.action}", style = MaterialTheme.typography.bodyMedium)
                Text("${issue.issueKey(project.issuePrefix())} · ${issue.title}",
                    style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text("${project.title} · ${event.at.displayTime()}", style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/**
 * Displays a section heading with an optional navigation action.
 * @param title Heading label.
 * @param action Visible label of the optional action.
 * @param open Runs the optional action.
 */
@Composable
private fun HubHeading(title: String, action: String? = null, open: () -> Unit = {}) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f).headingLabel(), style = MaterialTheme.typography.titleMedium)
        if (action != null) TextButton(onClick = open) { Text(action) }
    }
}

/**
 * Displays a compact navigable issue row.
 * @param issue Issue to show.
 * @param key Project-prefixed issue identifier.
 * @param context Project name or assignee, if present.
 * @param open Opens the full issue.
 */
@Composable
internal fun WorkListRow(issue: WorkItem, key: String, context: String, open: () -> Unit) {
    Card(onClick = open, shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            WorkIndicators(issue.status, issue.type)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(issue.title, style = MaterialTheme.typography.titleSmall, overflow = TextOverflow.Ellipsis, maxLines = 2)
                Text(listOfNotNull(key, context.takeIf(String::isNotBlank), issue.storyPoints?.let { "$it pts" }).joinToString(" · "),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, overflow = TextOverflow.Ellipsis, maxLines = 1)
            }
            TldrIcon(AppIcon.Arrow)
        }
    }
}

/**
 * Displays a workflow status above its filtered issue group.
 * @param status Workflow state represented by the group.
 * @param count Number of matching issues.
 */
@Composable
internal fun WorkListHeading(status: WorkStatus, count: Int) {
    Text("${status.storedValue} · $count", Modifier.padding(top = 6.dp).headingLabel(),
        style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/**
 * Shows current issue totals with labeled indicators for each status.
 * @param title Section name.
 * @param issues The reported set of work items.
 */
@Composable
internal fun StatusBreakdown(title: String, issues: List<WorkItem>) {
    val counts = remember(issues) { issues.groupingBy { it.status }.eachCount() }
    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, Modifier.headingLabel(), style = MaterialTheme.typography.titleMedium)
            Text("${issues.size} issues · ${counts[WorkStatus.Done] ?: 0} done",
                color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
            WorkStatus.entries.forEach { status ->
                val count = counts[status] ?: 0
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(status.storedValue, style = MaterialTheme.typography.labelLarge)
                    Text(count.toString(), style = MaterialTheme.typography.labelLarge)
                }
                LinearProgressIndicator(
                    progress = { count.toFloat() / issues.size.coerceAtLeast(1) },
                    modifier = Modifier.fillMaxWidth().height(8.dp).clip(CircleShape).accessibleLabel(status.storedValue),
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                )
            }
        }
    }
}
