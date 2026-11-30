package com.tldr.workspace.feature.chat.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tldr.workspace.core.design.AppIcon
import com.tldr.workspace.core.design.EmptyPanel
import com.tldr.workspace.core.design.ItemAction
import com.tldr.workspace.core.design.ItemActionsSheet
import com.tldr.workspace.core.design.TldrIcon
import com.tldr.workspace.core.design.WorkspaceSearchField
import com.tldr.workspace.feature.chat.data.ChatContact
import com.tldr.workspace.feature.chat.data.ChatDirectory
import com.tldr.workspace.feature.chat.data.ChatLink
import com.tldr.workspace.feature.chat.data.ChatVisibility
import com.tldr.workspace.feature.chat.data.UserChatState
import com.tldr.workspace.feature.chat.data.chatStateId
import com.tldr.workspace.feature.chat.data.resolveChatVisibility
import com.tldr.workspace.feature.projects.data.Project
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

private data class InboxThreadTarget(
    val spaceId: String, val directId: String?, val title: String, val archived: Boolean,
)

/**
 * Lists actual conversations in two peer tabs, with direct navigation to each thread.
 * @param uid Signed-in Firebase account ID.
 * @param links Enabled project chats; null while loading.
 * @param directory Current members and existing private conversations.
 * @param chatStates Per-user archive/delete states keyed by [chatStateId].
 * @param unenabledProjects Local projects without an enabled chat yet.
 * @param retry Reconnects failed subscriptions.
 * @param observeDirects Enables DM subscriptions only while their tab is visible.
 * @param join Redeems an invitation and returns its chat ID.
 * @param startProjectChat Enables a local project's chat and opens its group thread.
 * @param setArchived Archives or unarchives a thread for this account only.
 * @param deleteForMe Clears and hides a thread for this account only.
 * @param openGroup Opens a project group thread directly.
 * @param openDirect Opens a private thread with the selected member.
 */
@Composable
internal fun ChatInboxPage(
    uid: String, links: Result<List<ChatLink>>?, directory: ChatDirectory?,
    chatStates: Map<String, UserChatState>, unenabledProjects: List<Project>,
    retry: () -> Unit, observeDirects: (Boolean) -> Unit, join: suspend (String) -> String,
    startProjectChat: suspend (Project) -> Unit, setArchived: suspend (String, String?, Boolean) -> Unit,
    deleteForMe: suspend (String, String?) -> Unit,
    openGroup: (String, String) -> Unit, openDirect: suspend (ChatContact) -> Unit,
) {
    var directTab by rememberSaveable { mutableStateOf(false) }
    var showArchivedGroups by rememberSaveable { mutableStateOf(false) }
    var showArchivedDirects by rememberSaveable { mutableStateOf(false) }
    var joining by rememberSaveable { mutableStateOf(false) }
    var starting by rememberSaveable { mutableStateOf(false) }
    var composing by rememberSaveable { mutableStateOf(false) }
    var menuTarget by remember { mutableStateOf<InboxThreadTarget?>(null) }
    var deletingTarget by remember { mutableStateOf<InboxThreadTarget?>(null) }
    val query = rememberTextFieldState()
    val search = query.text.toString().trim()
    LaunchedEffect(directTab) { observeDirects(directTab) }
    DisposableEffect(Unit) { onDispose { observeDirects(false) } }

    val matchingGroups = links?.getOrNull().orEmpty().filter { it.title.contains(search, ignoreCase = true) }
        .sortedWith(compareByDescending<ChatLink> { it.lastMessageAt ?: Instant.MIN }.thenBy { it.title.lowercase() })
    val groupBuckets = matchingGroups.groupBy { link ->
        resolveChatVisibility(chatStates[chatStateId(link.id, null)], link.lastMessageAt, link.lastSender, uid)
    }
    val activeGroups = groupBuckets[ChatVisibility.Active].orEmpty()
    val archivedGroups = groupBuckets[ChatVisibility.Archived].orEmpty()

    val matchingDirects = directory?.contacts.orEmpty().filter {
        it.direct != null && (it.name.contains(search, true) || it.project.contains(search, true))
    }.sortedWith(
        compareByDescending<ChatContact> { it.lastMessageAt ?: Instant.MIN }
            .thenBy { it.name.lowercase() }
            .thenBy { it.project.lowercase() },
    )
    val directBuckets = matchingDirects.groupBy { contact ->
        resolveChatVisibility(chatStates[chatStateId(contact.space, contact.direct)], contact.lastMessageAt, contact.lastSender, uid)
    }
    val activeDirects = directBuckets[ChatVisibility.Active].orEmpty()
    val archivedDirects = directBuckets[ChatVisibility.Archived].orEmpty()

    val task = rememberChatTask()
    Column(Modifier.fillMaxSize()) {
        PrimaryTabRow(selectedTabIndex = if (directTab) 1 else 0) {
            Tab(selected = !directTab, onClick = { directTab = false }, text = { Text("Project Chats") })
            Tab(selected = directTab, onClick = { directTab = true }, text = { Text("Direct Messages") })
        }
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
            LazyColumn(
                Modifier.widthIn(max = 760.dp).fillMaxSize(), contentPadding = PaddingValues(vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                item {
                    WorkspaceSearchField(query, "Search chats", Modifier.padding(horizontal = 16.dp))
                }
                item {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.End),
                    ) {
                        if (directTab) {
                            TextButton(onClick = { composing = true }, enabled = !task.busy) { Text("New message") }
                        } else {
                            if (unenabledProjects.isNotEmpty()) {
                                TextButton(onClick = { starting = true }, enabled = !task.busy) { Text("Start chat") }
                            }
                            TextButton(onClick = { joining = true }, enabled = !task.busy) { Text("Join chat") }
                        }
                    }
                    ChatTaskError(task)
                }
                if (links == null || (directTab && links.isSuccess && directory == null)) item {
                    LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 16.dp))
                }
                val failedProjects = directory?.failedProjects.orEmpty()
                if (links?.isFailure == true || (directTab && failedProjects.isNotEmpty())) item {
                    val detail = if (directTab && failedProjects.isNotEmpty()) {
                        "Could not load chats for ${failedProjects.joinToString(", ")}. Check your connection and try again."
                    } else "Check your connection and project access."
                    EmptyPanel("Some chats could not load", detail, "Retry", retry)
                }
                if (directTab) {
                    if (archivedDirects.isNotEmpty()) item {
                        ArchivedToggleRow(archivedDirects.size, showArchivedDirects) {
                            showArchivedDirects = !showArchivedDirects
                        }
                    }
                    if (showArchivedDirects) {
                        items(archivedDirects, key = { "archived-${it.space}/${it.direct}" }) { contact ->
                            ConversationRow(
                                contact.name, contact.project, false, !task.busy,
                                modifier = Modifier.animateItem(),
                                lastMessageAt = contact.lastMessageAt, archived = true,
                                longPress = { menuTarget = InboxThreadTarget(contact.space, contact.direct, contact.name, true) },
                            ) {
                                task.run("Could not open this conversation. Check your connection and try again.") { openDirect(contact) }
                            }
                        }
                    }
                    items(activeDirects, key = { "${it.space}/${it.direct}" }) { contact ->
                        ConversationRow(
                            contact.name, contact.project, false, !task.busy,
                            modifier = Modifier.animateItem(),
                            lastMessageAt = contact.lastMessageAt,
                            longPress = { menuTarget = InboxThreadTarget(contact.space, contact.direct, contact.name, false) },
                        ) {
                            task.run("Could not open this conversation. Check your connection and try again.") { openDirect(contact) }
                        }
                    }
                    if (directory != null && activeDirects.isEmpty() && archivedDirects.isEmpty()) item {
                        EmptyPanel(if (search.isBlank()) "No direct messages yet" else "No matching messages",
                            if (search.isBlank()) "Choose New message to talk privately with a project teammate." else "Try another name or project.")
                    }
                } else {
                    if (archivedGroups.isNotEmpty()) item {
                        ArchivedToggleRow(archivedGroups.size, showArchivedGroups) {
                            showArchivedGroups = !showArchivedGroups
                        }
                    }
                    if (showArchivedGroups) {
                        items(archivedGroups, key = { "archived-${it.id}" }) { link ->
                            ConversationRow(
                                link.title, "Project chat", true, !task.busy,
                                modifier = Modifier.animateItem(),
                                lastMessageAt = link.lastMessageAt, archived = true,
                                longPress = { menuTarget = InboxThreadTarget(link.id, null, link.title, true) },
                            ) { openGroup(link.id, link.title) }
                        }
                    }
                    items(activeGroups, key = { it.id }) { link ->
                        ConversationRow(
                            link.title, "Project chat", true, !task.busy,
                            modifier = Modifier.animateItem(),
                            lastMessageAt = link.lastMessageAt,
                            longPress = { menuTarget = InboxThreadTarget(link.id, null, link.title, false) },
                        ) { openGroup(link.id, link.title) }
                    }
                    if (links?.isSuccess == true && activeGroups.isEmpty() && archivedGroups.isEmpty()) item {
                        EmptyPanel(if (search.isBlank()) "No project chats yet" else "No matching chats",
                            if (search.isBlank()) "Start a chat for a project, join an invitation, or invite a teammate from Projects." else "Try another project name.")
                    }
                }
            }
        }
    }
    menuTarget?.let { target ->
        ItemActionsSheet(target.title, listOf(
            ItemAction(if (target.archived) "Unarchive chat" else "Archive chat", AppIcon.Archive) {
                task.run("Could not update archive status. Try again.") {
                    setArchived(target.spaceId, target.directId, !target.archived)
                }
            },
            ItemAction("Delete chat for me", AppIcon.Delete, destructive = true) { deletingTarget = target },
        )) { menuTarget = null }
    }
    deletingTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { if (!task.busy) deletingTarget = null },
            title = { Text("Delete chat on your device?") },
            text = {
                Text("This clears the chat history on your account only. Other members keep their history, and a new message will reopen the chat.")
            },
            confirmButton = {
                TextButton(enabled = !task.busy, onClick = {
                    deletingTarget = null
                    task.run("Could not delete this chat. Try again.") {
                        deleteForMe(target.spaceId, target.directId)
                    }
                }) { Text("Delete for me", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(enabled = !task.busy, onClick = { deletingTarget = null }) { Text("Cancel") }
            },
        )
    }
    if (joining) JoinChatDialog({ joining = false }) { code ->
        val space = join(code)
        joining = false
        openGroup(space, "Project chat")
    }
    if (starting) StartProjectChatSheet(unenabledProjects, dismiss = { starting = false }) { project ->
        startProjectChat(project)
        starting = false
    }
    if (composing) DirectMessageSheet(directory, retry, dismiss = { composing = false }) { contact ->
        openDirect(contact)
        composing = false
    }
}

@Composable
private fun ArchivedToggleRow(count: Int, expanded: Boolean, toggle: () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Row(
            Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = toggle)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            TldrIcon(AppIcon.Archive)
            Text("Archived ($count)", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium)
            Text(if (expanded) "Hide" else "Show", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
        }
    }
}

/**
 * Shows a conversation with a round identity badge instead of a project folder.
 * @param title Project chat name or person's name.
 * @param subtitle Conversation context.
 * @param group Whether the conversation is a project group.
 * @param enabled Whether the row accepts input.
 * @param lastMessageAt Optional latest activity timestamp.
 * @param archived Whether the conversation is currently in the archived section.
 * @param longPress Optional long-press callback for archive/delete actions.
 * @param open Opens the actual message thread.
 */
@Composable
internal fun ConversationRow(
    title: String, subtitle: String, group: Boolean, enabled: Boolean,
    modifier: Modifier = Modifier,
    lastMessageAt: Instant? = null, archived: Boolean = false,
    longPress: (() -> Unit)? = null, open: () -> Unit,
) {
    val clickModifier = if (longPress == null) Modifier.clickable(enabled = enabled, role = Role.Button, onClick = open)
    else Modifier.combinedClickable(
        enabled = enabled, role = Role.Button, onClick = open, onLongClick = longPress, onLongClickLabel = "Chat options",
    )
    ListItem(
        modifier = modifier.then(clickModifier),
        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surface),
        supportingContent = { Text(subtitle, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        trailingContent = if (lastMessageAt != null || archived) {
            {
                Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    lastMessageAt?.let {
                        Text(formatInboxTimestamp(it), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (archived) Text("Archived", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                }
            }
        } else null,
        leadingContent = {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            ) {
                Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
                    if (group) TldrIcon(AppIcon.Drafts)
                    else Text(title.trim().take(1).uppercase(), style = MaterialTheme.typography.titleMedium)
                }
            }
        },
    ) { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) }
}

private fun formatInboxTimestamp(instant: Instant): String {
    val zone = ZoneId.systemDefault()
    val date = instant.atZone(zone).toLocalDate()
    val today = LocalDate.now(zone)
    val pattern = if (date == today) DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)
    else DateTimeFormatter.ofLocalizedDate(FormatStyle.SHORT)
    return pattern.withZone(zone).format(instant)
}
