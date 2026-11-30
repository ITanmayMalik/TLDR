package com.tldr.workspace.feature.chat.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import com.tldr.workspace.feature.chat.data.ChatMember
import com.tldr.workspace.feature.chat.data.inviteLink
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp

/**
 * Creates a task controller bound to the current screen.
 * @return State and controls for a chat operation.
 */
@Composable
internal fun rememberChatTask(): ChatTask {
    val scope = rememberCoroutineScope()
    return remember(scope) { ChatTask(scope) }
}

/**
 * Shows a failure near the control that triggered it.
 * @param task Operation that may have failed.
 */
@Composable
internal fun ChatTaskError(task: ChatTask) {
    task.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
}

/**
 * Collects a code and joins the associated project chat.
 * @param dismiss Closes the dialog.
 * @param join Redeems the supplied code and opens the resulting chat.
 */
@Composable
internal fun JoinChatDialog(dismiss: () -> Unit, join: suspend (String) -> Unit) {
    val code = rememberTextFieldState()
    val task = rememberChatTask()
    AlertDialog(
        onDismissRequest = { if (!task.busy) dismiss() },
        title = { Text("Join project chat") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Paste the invite code or link your teammate shared. Sign in with the email they invited.")
                OutlinedTextField(
                    state = code, label = { Text("Invite code or link") }, enabled = !task.busy,
                    modifier = Modifier.fillMaxWidth(), lineLimits = TextFieldLineLimits.SingleLine,
                )
                ChatTaskError(task)
            }
        },
        confirmButton = {
            TextButton(enabled = !task.busy && code.text.isNotBlank(), onClick = {
                task.run("Could not join. Check the code, your sign-in email, and your connection.") {
                    join(code.text.toString())
                }
            }) { Text("Join chat") }
        },
        dismissButton = { TextButton(onClick = dismiss, enabled = !task.busy) { Text("Cancel") } },
    )
}

/**
 * Creates a code for one teammate and lets the user copy it for sharing.
 * @param dismiss Closes the dialog.
 * @param invite Creates an invitation for the entered address.
 */
@Composable
internal fun InviteChatDialog(dismiss: () -> Unit, invite: suspend (String) -> String) {
    val address = rememberTextFieldState()
    val task = rememberChatTask()
    var code by rememberSaveable { mutableStateOf<String?>(null) }
    var copied by rememberSaveable { mutableStateOf(false) }
    var shareFailed by remember { mutableStateOf(false) }
    var emailOpened by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val generated = code
    AlertDialog(
        onDismissRequest = { if (!task.busy) dismiss() },
        title = { Text(if (generated == null) "Invite teammate" else "Invite ready") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (generated == null) {
                    Text("Enter their Bulletin sign-in email.")
                    OutlinedTextField(
                        state = address, label = { Text("Teammate email") }, enabled = !task.busy,
                        modifier = Modifier.fillMaxWidth(), lineLimits = TextFieldLineLimits.SingleLine,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                    )
                    ChatTaskError(task)
                } else {
                    Text("Email a Join Bulletin link to this teammate. It expires in six days and works with their verified sign-in address. The temporary page explains how to create an account.")
                    SelectionContainer { Text(generated) }
                    TextButton(onClick = {
                        context.getSystemService(ClipboardManager::class.java)
                            ?.setPrimaryClip(ClipData.newPlainText("Bulletin invite", generated))
                        copied = true
                    }) { Text(if (copied) "Copied" else "Copy code") }
                    TextButton(onClick = {
                        emailOpened = composeInviteEmail(context, address.text.toString(), generated)
                        shareFailed = !emailOpened
                    }) { Text("Send invitation email") }
                    if (emailOpened) Text("The email draft is ready in your mail app. Send it to deliver the invitation.")
                    if (shareFailed) Text("Could not open an email or share app. Copy the code instead.", color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            if (generated == null) {
                TextButton(enabled = !task.busy && '@' in address.text, onClick = {
                    task.run("Could not create the invitation. Check the address and your connection.") {
                        code = invite(address.text.toString())
                        emailOpened = composeInviteEmail(context, address.text.toString(), checkNotNull(code))
                        shareFailed = !emailOpened
                    }
                }) { Text("Create invite") }
            } else {
                TextButton(onClick = {
                    val send = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, "Join my project in Bulletin. ${inviteLink(generated)}")
                    }
                    shareFailed = runCatching { context.startActivity(Intent.createChooser(send, null)) }.isFailure
                }) { Text("Share invite") }
            }
        },
        dismissButton = { TextButton(onClick = dismiss, enabled = !task.busy) { Text(if (generated == null) "Cancel" else "Done") } },
    )
}

/**
 * Lists members and confirms removals requested by the owner.
 * @param members Current roster.
 * @param loading Whether the roster is still loading.
 * @param owner Whether removal is available.
 * @param task Removal operation state.
 * @param dismiss Closes the roster.
 * @param remove Removes the selected member.
 */
@Composable
internal fun ChatMembersDialog(
    members: List<ChatMember>, loading: Boolean, owner: Boolean, task: ChatTask, dismiss: () -> Unit, remove: (String) -> Unit,
) {
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    val person = members.firstOrNull { it.uid == selected }
    AlertDialog(
        onDismissRequest = { if (!task.busy) if (person == null) dismiss() else selected = null },
        title = { Text(if (person == null) "Project members" else "Remove ${person.name}?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (loading && members.isEmpty()) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (person == null) {
                    LazyColumn(Modifier.heightIn(max = 300.dp)) {
                        items(members, key = { it.uid }) { member ->
                            ListItem(
                                supportingContent = { Text(if (member.owner) "Owner" else "Member") },
                                trailingContent = if (owner && !member.owner) {
                                    { TextButton(enabled = !task.busy, onClick = { selected = member.uid }) { Text("Remove") } }
                                } else null,
                            ) { Text(member.name) }
                        }
                    }
                } else Text("Their access to this project's group and direct messages ends immediately.")
                ChatTaskError(task)
            }
        },
        confirmButton = {
            if (person == null) TextButton(enabled = !task.busy, onClick = dismiss) { Text("Done") }
            else TextButton(enabled = !task.busy, onClick = { remove(person.uid) }) { Text("Remove member") }
        },
        dismissButton = {
            if (person != null) TextButton(enabled = !task.busy, onClick = { selected = null }) { Text("Cancel") }
        },
    )
}

/**
 * Confirms leaving a shared project chat.
 * @param task Leave operation state.
 * @param dismiss Closes the dialog.
 * @param leave Removes the signed-in member from the chat.
 */
@Composable
internal fun LeaveChatDialog(task: ChatTask, dismiss: () -> Unit, leave: () -> Unit) {
    AlertDialog(
        onDismissRequest = { if (!task.busy) dismiss() },
        title = { Text("Leave project chat?") },
        text = {
            Column {
                Text("You’ll need a new invitation to rejoin.")
                ChatTaskError(task)
            }
        },
        confirmButton = { TextButton(enabled = !task.busy, onClick = leave) { Text("Leave") } },
        dismissButton = { TextButton(enabled = !task.busy, onClick = dismiss) { Text("Cancel") } },
    )
}
