package com.tldr.workspace.feature.projects.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.NavKey
import com.tldr.workspace.core.design.ActionHeading
import com.tldr.workspace.core.design.ActionMenu
import com.tldr.workspace.core.design.MenuAction
import com.tldr.workspace.core.design.SelectableRow
import com.tldr.workspace.core.design.WorkspaceSheet
import com.tldr.workspace.feature.projects.data.Project
import com.tldr.workspace.ui.BugRoute
import com.tldr.workspace.ui.EditorRoute
import com.tldr.workspace.ui.ProjectTab
import com.tldr.workspace.ui.SectionRoute

/**
 * Shows project navigation and the active project's most useful actions.
 * @param projects Available project workspaces.
 * @param selected Currently open workspace.
 * @param dismiss Closes the sheet.
 * @param choose Switches to the selected project.
 * @param allProjects Returns to the searchable list.
 * @param quickAction Opens a destination in the current project.
 * @param delete Opens owner deletion confirmation.
 * @param actions Opens the selected row's contextual actions.
 */
@Composable
internal fun ProjectSwitcher(
    projects: List<Project>, selected: Project, dismiss: () -> Unit, choose: (String) -> Unit,
    allProjects: () -> Unit, quickAction: (NavKey) -> Unit, delete: () -> Unit, actions: (String) -> Unit,
) {
    WorkspaceSheet(dismiss) {
        LazyColumn(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(start = 24.dp, end = 24.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                ActionHeading("Switch project") {
                    ActionMenu("Current project actions", true, listOf(
                        MenuAction("New note") { quickAction(EditorRoute(selected.id)) },
                        MenuAction("Report bug") { quickAction(BugRoute(selected.id)) },
                        MenuAction("Open vault") { quickAction(SectionRoute(selected.id, ProjectTab.Vault)) },
                        MenuAction("Delete project", delete),
                    ))
                }
            }
            items(projects, key = { it.id }) { project ->
                SelectableRow(project.title, project.id == selected.id, longPress = { actions(project.id) }) {
                    if (project.id == selected.id) dismiss() else choose(project.id)
                }
            }
            item { TextButton(onClick = allProjects) { Text("Manage projects") } }
        }
    }
}
