package com.tldr.workspace.feature.drafts.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.tldr.workspace.app.AppActions
import com.tldr.workspace.app.WorkspaceModel
import com.tldr.workspace.core.design.ActionHeading
import com.tldr.workspace.core.design.AppIcon
import com.tldr.workspace.core.design.EmptyPanel
import com.tldr.workspace.core.design.EntryCard
import com.tldr.workspace.core.design.PageHeading
import com.tldr.workspace.feature.drafts.data.Conversation
import com.tldr.workspace.feature.drafts.data.GROUP_ID
import com.tldr.workspace.feature.drafts.data.createConversation
import com.tldr.workspace.feature.drafts.data.saveDraft
import com.tldr.workspace.feature.projects.data.Project
import com.tldr.workspace.ui.ConversationRoute

/**
 * Lists local draft conversations by channel or recipient.
 * @param project Project that owns the drafts.
 * @param model Workspace write operations.
 * @param actions Typed navigation actions.
 * @param saving Whether a workspace operation is in progress.
 */
@Composable
internal fun DraftsPage(project: Project, model: WorkspaceModel, actions: AppActions, saving: Boolean) {
    var direct by rememberSaveable(project.id) { mutableStateOf(false) }
    var addRecipient by rememberSaveable(project.id) { mutableStateOf(false) }
    val channels = project.conversations.filter { (it.id != GROUP_ID) == direct }.asReversed()

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 24.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            ActionHeading("Saved drafts", "Private to your account") {
                if (direct) Button(onClick = { addRecipient = true }, enabled = !saving) { Text("New draft") }
            }
        }
        item {
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(selected = !direct, onClick = { direct = false }, label = { Text("Channels") })
                FilterChip(selected = direct, onClick = { direct = true }, label = { Text("Direct") })
            }
        }
        if (channels.isEmpty()) {
            item { EmptyPanel("No direct drafts", "Choose a recipient to start a draft conversation.") }
        }
        items(channels, key = { it.id }) { channel ->
            val count = channel.messages.size
            val preview = channel.messages.lastOrNull() ?: "No drafts yet"
            val summary = if (count > 0) "$count ${if (count == 1) "draft" else "drafts"} · $preview" else preview
            EntryCard(channel.title, summary, AppIcon.Drafts) {
                actions.open(ConversationRoute(project.id, channel.id))
            }
        }
    }
    if (addRecipient) {
        RecipientDialog(saving, { addRecipient = false }) { recipient ->
            model.saveRecord({ createConversation(project.id, recipient) }) { id ->
                addRecipient = false
                actions.open(ConversationRoute(project.id, id))
            }
        }
    }
}

/**
 * Prompts for the intended recipient of a local draft.
 * @param saving Whether the create operation is running.
 * @param close Dismisses the dialog.
 * @param submit Creates a local conversation for the entered recipient.
 */
@Composable
private fun RecipientDialog(saving: Boolean, close: () -> Unit, submit: (String) -> Unit) {
    val recipient = rememberTextFieldState()
    AlertDialog(
        onDismissRequest = { if (!saving) close() },
        title = { Text("New direct draft") },
        text = {
            OutlinedTextField(
                state = recipient,
                enabled = !saving,
                label = { Text("Recipient name") },
                lineLimits = TextFieldLineLimits.SingleLine,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(enabled = !saving && recipient.text.isNotBlank(), onClick = { submit(recipient.text.trim().toString()) }) {
                Text("Create draft")
            }
        },
        dismissButton = { TextButton(enabled = !saving, onClick = close) { Text("Cancel") } },
    )
}

/**
 * Displays saved draft messages and a persistent composer.
 * @param projectId Project that owns the conversation.
 * @param channel Local conversation to display.
 * @param model Workspace write operations.
 * @param saving Whether a save is pending.
 */
@Composable
internal fun ConversationPage(projectId: String, channel: Conversation, model: WorkspaceModel, saving: Boolean) {
    val message = rememberTextFieldState()
    val listState = rememberLazyListState()
    LaunchedEffect(channel.messages.size) {
        if (channel.messages.isNotEmpty()) listState.scrollToItem(channel.messages.lastIndex)
    }
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.padding(horizontal = 24.dp, vertical = 12.dp)) {
            PageHeading(channel.title, "Private drafts")
        }
        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            state = listState,
            contentPadding = PaddingValues(horizontal = 24.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (channel.messages.isEmpty()) {
                item { EmptyPanel("No drafts yet", "Write a message and save it for later.") }
            } else {
                items(channel.messages) { draft ->
                    SelectionContainer {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            shape = MaterialTheme.shapes.large,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(draft, Modifier.padding(16.dp), style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
            }
        }
        Surface(color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    state = message,
                    enabled = !saving,
                    label = { Text("Write a draft") },
                    modifier = Modifier.fillMaxWidth(),
                    lineLimits = TextFieldLineLimits.MultiLine(2, 5),
                )
                Button(
                    enabled = message.text.isNotBlank() && !saving,
                    onClick = {
                        val body = message.text.trim().toString()
                        model.save({ saveDraft(projectId, channel.id, body) }) { message.clearText() }
                    },
                    modifier = Modifier.align(Alignment.End),
                ) { Text("Save draft") }
            }
        }
    }
}
