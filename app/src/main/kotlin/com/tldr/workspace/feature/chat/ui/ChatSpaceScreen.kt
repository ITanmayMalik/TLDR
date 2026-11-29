package com.tldr.workspace.feature.chat.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tldr.workspace.core.design.ActionHeading
import com.tldr.workspace.core.design.ActionMenu
import com.tldr.workspace.core.design.AppIcon
import com.tldr.workspace.core.design.EmptyPanel
import com.tldr.workspace.core.design.EntryCard
import com.tldr.workspace.core.design.MenuAction
import com.tldr.workspace.core.design.headingLabel
import com.tldr.workspace.feature.chat.data.ChatIdentity
import com.tldr.workspace.feature.chat.data.ChatLink
import com.tldr.workspace.feature.chat.data.ChatMember
import com.tldr.workspace.feature.chat.data.ChatRepository
import com.tldr.workspace.feature.projects.data.Project

private enum class SpaceDialog { Members, Invite, Direct, Join, Leave }

/**
 * Opens a local project's chat or a conversation shared by another account.
 * @param repository Chat transport and membership operations.
 * @param identity Current member's Firebase ID and display name.
 * @param spaceId Stable shared chat ID.
 * @param project Local project when the account owns the space.
 * @param openThread Opens a group or private conversation.
 * @param openJoined Opens a newly joined shared chat.
 * @param openWork Opens the work board protected by the project's membership.
 * @param showDrafts Opens private drafts saved by an earlier version.
 * @param back Returns from a shared chat after leaving it.
 */
@Composable
internal fun ChatSpacePage(
    repository: ChatRepository, identity: ChatIdentity, spaceId: String, project: Project?,
    openThread: (String?, String) -> Unit, openJoined: (String) -> Unit,
    showDrafts: (() -> Unit)?, openWork: () -> Unit, back: () -> Unit,
) {
    var retry by remember { mutableIntStateOf(0) }
    val linkResult by remember(identity.uid, spaceId, retry) { repository.link(identity.uid, spaceId) }
        .collectAsStateWithLifecycle(initialValue = null)
    val link = linkResult?.getOrNull()
    val task = rememberChatTask()
    var dialog by rememberSaveable { mutableStateOf<SpaceDialog?>(null) }
    if (link != null) {
        JoinedChat(
            repository, identity, link, if (project == null) link.title else "Chat",
            task, openThread, showDrafts, openWork, { dialog = it }, dialog, back,
        )
    } else {
        Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            ActionHeading("Chat") {
                ActionMenu("Chat actions", !task.busy, buildList {
                    add(MenuAction("Join chat") { dialog = SpaceDialog.Join })
                    showDrafts?.let { add(MenuAction("Saved drafts", it)) }
                })
            }
            when {
                linkResult == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                linkResult?.isFailure == true -> EmptyPanel(
                    "Chat is unavailable", "Check your connection and try again.", "Retry", { retry++ },
                )
                project == null -> EmptyPanel("Chat access ended", "Ask the project owner for a new invitation.")
                else -> EmptyPanel("Set up project chat", "Enable a group chat and invite your teammates.",
                    if (task.busy) null else "Enable chat") {
                    task.run("Could not enable chat. Check your connection and try again.") {
                        repository.createSpace(identity, project.id, project.title)
                    }
                }
            }
            ChatTaskError(task)
        }
    }
    if (dialog == SpaceDialog.Join) JoinChatDialog({ dialog = null }) { code ->
        val joined = repository.join(identity, code)
        dialog = null
        if (joined != spaceId) openJoined(joined)
    }
}

/**
 * Shows a project's group thread, current members, and the user's existing direct conversations.
 * @param repository Chat transport and membership operations.
 * @param identity Signed-in member identity.
 * @param link Private entry for this shared chat.
 * @param heading Heading appropriate to the project or shared-chat route.
 * @param task Membership and DM creation operation state.
 * @param openThread Opens a group or private conversation.
 * @param showDrafts Opens private legacy drafts when available.
 * @param openWork Opens the shared project board.
 * @param dialog Sets the displayed dialog.
 * @param activeDialog Current modal.
 * @param back Leaves the project chat page.
 */
@Composable
private fun JoinedChat(
    repository: ChatRepository, identity: ChatIdentity, link: ChatLink, heading: String, task: ChatTask,
    openThread: (String?, String) -> Unit, showDrafts: (() -> Unit)?, openWork: () -> Unit,
    dialog: (SpaceDialog?) -> Unit, activeDialog: SpaceDialog?, back: () -> Unit,
) {
    var retry by remember { mutableIntStateOf(0) }
    val membersResult by remember(link.id, retry) { repository.members(link.id) }.collectAsStateWithLifecycle(null)
    val directsResult by remember(link.id, identity.uid, retry) { repository.directs(link.id, identity.uid) }
        .collectAsStateWithLifecycle(null)
    val members = membersResult?.getOrNull().orEmpty()
    val people = members.associateBy(ChatMember::uid)
    val peers = members.filter { it.uid != identity.uid }
    val directs = directsResult?.getOrNull().orEmpty().filter { it.peer in people }
        .sortedBy { people[it.peer]?.name?.lowercase() }

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            Modifier.widthIn(max = 760.dp).fillMaxSize(),
            contentPadding = PaddingValues(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                ActionHeading(heading) {
                    ActionMenu("Chat actions", !task.busy, buildList {
                        add(MenuAction("Members") { dialog(SpaceDialog.Members) })
                        if (link.owner) add(MenuAction("Invite teammate") { dialog(SpaceDialog.Invite) })
                        else add(MenuAction("Leave chat") { dialog(SpaceDialog.Leave) })
                        add(MenuAction("Join chat") { dialog(SpaceDialog.Join) })
                        showDrafts?.let { add(MenuAction("Saved drafts", it)) }
                    })
                }
            }
            item {
                EntryCard("Shared work", "Tasks, sprints, and backlog", AppIcon.Work, click = openWork)
            }
            item {
                EntryCard("Group chat", if (members.isEmpty()) "Project conversation" else "${members.size} members", AppIcon.Drafts) {
                    openThread(null, "Group chat")
                }
            }
            if (link.owner && members.size == 1) item {
                TextButton(onClick = { dialog(SpaceDialog.Invite) }) { Text("Invite teammate") }
            }
            item {
                Row(
                    Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text("Direct messages", Modifier.weight(1f).headingLabel(), style = MaterialTheme.typography.titleMedium)
                    TextButton(enabled = peers.isNotEmpty() && !task.busy, onClick = { dialog(SpaceDialog.Direct) }) {
                        Text("New DM")
                    }
                }
                ChatTaskError(task)
            }
            if (membersResult?.isFailure == true || directsResult?.isFailure == true) item {
                EmptyPanel("Some chat details could not load", "Check your connection.", "Retry", { retry++ })
            }
            if (directsResult?.isSuccess == true && directs.isEmpty()) item {
                Text("Choose a project member to start a private conversation.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            items(directs, key = { it.id }) { thread ->
                val name = people.getValue(thread.peer).name
                EntryCard(name, "Direct message", AppIcon.Account) { openThread(thread.id, name) }
            }
        }
    }

    when (activeDialog) {
        SpaceDialog.Invite -> InviteChatDialog({ dialog(null) }) { repository.createInvite(link.id, it) }
        SpaceDialog.Members -> ChatMembersDialog(
            members, link.owner, task, { dialog(null) },
        ) { uid ->
            task.run("Could not remove the member. Try again.") { repository.removeMember(link.id, uid) }
        }
        SpaceDialog.Direct -> DirectMemberDialog(peers, task, { dialog(null) }) { person ->
            task.run("Could not open that direct message. Check your connection and try again.") {
                val id = repository.openDirect(link.id, identity.uid, person.uid)
                dialog(null)
                openThread(id, person.name)
            }
        }
        SpaceDialog.Leave -> AlertDialog(
            onDismissRequest = { if (!task.busy) dialog(null) },
            title = { Text("Leave project chat?") },
            text = {
                Column {
                    Text("You’ll need a new invitation to rejoin.")
                    ChatTaskError(task)
                }
            },
            confirmButton = {
                TextButton(enabled = !task.busy, onClick = {
                    task.run("Could not leave the chat. Try again.") {
                        repository.removeMember(link.id, identity.uid)
                        dialog(null)
                        back()
                    }
                }) { Text("Leave") }
            },
            dismissButton = { TextButton(enabled = !task.busy, onClick = { dialog(null) }) { Text("Cancel") } },
        )
        else -> Unit
    }
}

/**
 * Lists members and confirms removals requested by the owner.
 * @param members Current roster.
 * @param owner Whether removal is available.
 * @param task Removal operation state.
 * @param dismiss Closes the roster.
 * @param remove Removes the selected member.
 */
@Composable
private fun ChatMembersDialog(
    members: List<ChatMember>, owner: Boolean, task: ChatTask, dismiss: () -> Unit, remove: (String) -> Unit,
) {
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    val person = members.firstOrNull { it.uid == selected }
    AlertDialog(
        onDismissRequest = { if (!task.busy) if (person == null) dismiss() else selected = null },
        title = { Text(if (person == null) "Project members" else "Remove ${person.name}?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
 * Lets the user choose an existing member as a private recipient.
 * @param peers Current members other than the signed-in account.
 * @param task Open-conversation operation state.
 * @param dismiss Closes the picker.
 * @param open Opens a conversation with the selected member.
 */
@Composable
private fun DirectMemberDialog(peers: List<ChatMember>, task: ChatTask, dismiss: () -> Unit, open: (ChatMember) -> Unit) {
    AlertDialog(
        onDismissRequest = { if (!task.busy) dismiss() },
        title = { Text("New direct message") },
        text = {
            Column {
                LazyColumn(Modifier.heightIn(max = 300.dp)) {
                    items(peers, key = { it.uid }) { peer ->
                        TextButton(enabled = !task.busy, onClick = { open(peer) }) { Text(peer.name) }
                    }
                }
                ChatTaskError(task)
            }
        },
        confirmButton = { TextButton(enabled = !task.busy, onClick = dismiss) { Text("Cancel") } },
    )
}
