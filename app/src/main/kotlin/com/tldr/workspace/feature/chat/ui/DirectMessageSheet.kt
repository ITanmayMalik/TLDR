package com.tldr.workspace.feature.chat.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.tldr.workspace.core.design.WorkspaceSearchField
import com.tldr.workspace.core.design.WorkspaceSheet
import com.tldr.workspace.core.design.EmptyPanel
import com.tldr.workspace.feature.chat.data.ChatContact
import com.tldr.workspace.feature.chat.data.ChatDirectory
import com.tldr.workspace.feature.projects.data.Project

/**
 * Selects a teammate directly without navigating through project folders.
 * @param directory Authorized project contacts, or null while loading.
 * @param retry Reconnects failed directory subscriptions.
 * @param dismiss Closes the swipeable sheet.
 * @param open Opens the selected private thread.
 */
@Composable
internal fun DirectMessageSheet(
    directory: ChatDirectory?, retry: () -> Unit, dismiss: () -> Unit, open: suspend (ChatContact) -> Unit,
) {
    val query = rememberTextFieldState()
    val task = rememberChatTask()
    val search = query.text.toString().trim()
    val contacts = directory?.contacts.orEmpty().filter { it.name.contains(search, true) || it.project.contains(search, true) }
        .sortedWith(compareBy({ it.name.lowercase() }, { it.project.lowercase() }))
    WorkspaceSheet(dismiss, canDismiss = !task.busy) {
        Text("New message", Modifier.padding(horizontal = 24.dp, vertical = 12.dp), style = MaterialTheme.typography.titleLarge)
        WorkspaceSearchField(query, "Search people", Modifier.padding(horizontal = 16.dp))
        ChatTaskError(task)
        if (directory == null) LinearProgressIndicator(Modifier.fillMaxWidth())
        LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false), contentPadding = PaddingValues(vertical = 12.dp)) {
            if (directory?.failedProjects?.isNotEmpty() == true) item {
                EmptyPanel("Some teammates could not load", "Check your connection and project access.", "Retry", retry)
            }
            items(contacts, key = { "${it.space}/${it.uid}" }) { contact ->
                ConversationRow(contact.name, contact.project, false, !task.busy) {
                    task.run("Could not open this message. Check project access and try again.") { open(contact) }
                }
            }
            if (directory != null && contacts.isEmpty()) item {
                EmptyPanel("No teammates found", "Invite a teammate to a project to start a private conversation.")
            }
        }
    }
}

/**
 * Picks a local project without an active chat and enables its shared group chat.
 * @param projects Local projects that do not yet have a shared chat.
 * @param dismiss Closes the swipeable sheet.
 * @param start Enables chat for the selected project and opens its group thread.
 */
@Composable
internal fun StartProjectChatSheet(projects: List<Project>, dismiss: () -> Unit, start: suspend (Project) -> Unit) {
    val query = rememberTextFieldState()
    val task = rememberChatTask()
    val search = query.text.toString().trim()
    val matching = projects.filter { it.title.contains(search, ignoreCase = true) }
        .sortedBy { it.title.lowercase() }
    WorkspaceSheet(dismiss, canDismiss = !task.busy) {
        Text("Start project chat", Modifier.padding(horizontal = 24.dp, vertical = 12.dp), style = MaterialTheme.typography.titleLarge)
        WorkspaceSearchField(query, "Search projects", Modifier.padding(horizontal = 16.dp))
        ChatTaskError(task)
        LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false), contentPadding = PaddingValues(vertical = 12.dp)) {
            items(matching, key = Project::id) { project ->
                ConversationRow(project.title, "Enable project chat", true, !task.busy) {
                    task.run("Could not start chat. Check your connection and try again.") { start(project) }
                }
            }
            if (matching.isEmpty()) item {
                EmptyPanel("No matching projects", "Try another project name.")
            }
        }
    }
}
