package com.tldr.workspace.feature.projects.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.tldr.workspace.core.design.SelectableRow
import com.tldr.workspace.feature.projects.data.Project

/**
 * Offers a workspace destination for content shared through Android.
 * @param heading Dialog title.
 * @param action Confirmation label.
 * @param projects Existing destination projects.
 * @param saving Whether a project creation is in progress.
 * @param dismiss Cancels the import.
 * @param importInto Receives a project ID or the name of a new project.
 */
@Composable
internal fun ChooseDestination(
    heading: String, action: String, projects: List<Project>, saving: Boolean, dismiss: () -> Unit,
    importInto: (String?, String?) -> Unit,
) {
    var id by rememberSaveable { mutableStateOf(projects.firstOrNull()?.id) }
    val name = rememberTextFieldState()
    AlertDialog(
        onDismissRequest = { if (!saving) dismiss() },
        title = { Text(heading) },
        text = {
            if (projects.isEmpty()) OutlinedTextField(state = name, enabled = !saving, label = { Text("New project name") })
            else LazyColumn(Modifier.heightIn(max = 320.dp)) {
                items(projects, key = { it.id }) { project ->
                    SelectableRow(project.title, id == project.id) { id = project.id }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = !saving && (id != null || name.text.isNotBlank()),
                onClick = { importInto(id, name.text.toString().trim()) }) { Text(action) }
        },
        dismissButton = { TextButton(onClick = dismiss, enabled = !saving) { Text("Cancel") } },
    )
}
