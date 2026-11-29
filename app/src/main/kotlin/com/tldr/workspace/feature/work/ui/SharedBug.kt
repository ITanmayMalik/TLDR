package com.tldr.workspace.feature.work.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.tldr.workspace.app.WorkspaceModel
import com.tldr.workspace.app.WorkspaceState
import com.tldr.workspace.feature.projects.data.createProject
import com.tldr.workspace.feature.projects.ui.ChooseDestination
import com.tldr.workspace.ui.IncomingNote

/**
 * Turns a shared image or stack trace into a prefilled bug report.
 * @param incoming Content sent to Bulletin by Android.
 * @param state Workspace projects and save status.
 * @param model Workspace operations.
 * @param dismiss Cancels the incoming share.
 * @param done Opens the backlog of the project that received the report.
 */
@Composable
internal fun SharedBug(
    incoming: IncomingNote, state: WorkspaceState, model: WorkspaceModel, dismiss: () -> Unit, done: (String) -> Unit,
) {
    var destination by rememberSaveable { mutableStateOf<String?>(null) }
    val project = destination
    if (project == null) {
        ChooseDestination(
            "Report a bug in", "Continue", state.projects, state.saving, dismiss,
        ) { id, newName ->
            if (id != null) destination = id
            else model.saveRecord({ createProject(newName.orEmpty()) }) { destination = it }
        }
    } else {
        val hasImage = incoming.uri != null
        val initial = BugReportDraft(
            title = if (hasImage) "Bug from screenshot" else incoming.text.lineSequence().firstOrNull()?.take(100).orEmpty(),
            actual = if (hasImage) "" else incoming.text,
            deviceDetails = incoming.deviceDetails,
            attachmentName = if (hasImage) "Shared image" else null,
        )
        BugReportDialog(initial, state.saving, dismiss) { report ->
            model.reportSharedBug(project, report.title, report.description(), incoming.uri) {
                dismiss()
                done(project)
            }
        }
    }
}
