package com.tldr.workspace.feature.chat.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tldr.workspace.core.design.EmptyPanel
import com.tldr.workspace.core.design.headingLabel
import com.tldr.workspace.feature.chat.data.CHAT_BODY_LIMIT
import com.tldr.workspace.feature.chat.data.ChatIdentity
import com.tldr.workspace.feature.chat.data.ChatMessage
import com.tldr.workspace.feature.chat.data.ChatPage
import com.tldr.workspace.feature.chat.data.ChatRepository
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlinx.coroutines.CancellationException

/**
 * Opens an authorized group or direct conversation, with a bounded live window and pageable history.
 * @param repository Chat transport.
 * @param identity Signed-in sender.
 * @param spaceId Shared chat the thread belongs to.
 * @param directId Private conversation ID, or null for the group.
 * @param title Visible group label or recipient name.
 */
@Composable
internal fun ChatThreadPage(
    repository: ChatRepository, identity: ChatIdentity, spaceId: String, directId: String?, title: String,
) {
    val access by remember(identity.uid, spaceId) { repository.link(identity.uid, spaceId) }.collectAsStateWithLifecycle(null)
    when {
        access == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
        access?.getOrNull() == null -> EmptyPanel("Chat is unavailable", "Check that you still have access to this project chat.")
        else -> ChatThread(repository, identity, spaceId, directId, title)
    }
}

/**
 * Shows live messages and sends user-composed text to an authorized conversation.
 * @param repository Chat transport.
 * @param identity Signed-in sender.
 * @param spaceId Project chat ID.
 * @param directId Private conversation ID, or null for the group.
 * @param title Visible group label or recipient name.
 */
@Composable
private fun ChatThread(repository: ChatRepository, identity: ChatIdentity, spaceId: String, directId: String?, title: String) {
    var retry by remember { mutableIntStateOf(0) }
    val result by remember(spaceId, directId, retry) { repository.messages(spaceId, directId) }
        .collectAsStateWithLifecycle(null)
    val roster by remember(spaceId) { repository.members(spaceId) }.collectAsStateWithLifecycle(null)
    val names = roster?.getOrNull().orEmpty().associate { it.uid to it.name }
    val recent = result?.getOrNull()
    var older by remember { mutableStateOf<ChatPage?>(null) }
    var observed by remember { mutableStateOf<List<ChatMessage>>(emptyList()) }
    LaunchedEffect(recent) {
        if (recent != null && older != null) {
            observed = (recent.messages + observed).distinctBy(ChatMessage::id).filterNot(ChatMessage::pending)
        }
    }
    val visible = if (recent == null) emptyList() else {
        (recent.messages + observed + older?.messages.orEmpty()).distinctBy(ChatMessage::id).sortedBy { it.time }
    }
    val pagination = rememberChatTask()
    val delivery = rememberChatTask()
    val composer = rememberTextFieldState()
    var failedDraft by rememberSaveable { mutableStateOf<String?>(null) }
    val oldest = older ?: recent

    Column(Modifier.fillMaxSize().imePadding()) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp)) {
            Text(title, Modifier.headingLabel(), style = MaterialTheme.typography.titleLarge)
            if (directId != null) Text("Direct message", style = MaterialTheme.typography.bodySmall)
        }
        HorizontalDivider()
        if (result?.isFailure == true) {
            EmptyPanel("Messages could not load", "Check your connection or chat access.", "Retry", { retry++ })
        } else {
            LazyColumn(
                Modifier.weight(1f).fillMaxWidth(),
                reverseLayout = true,
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(visible.asReversed(), key = { it.id }) { message ->
                    MessageBubble(message, names[message.sender] ?: "Project member", message.sender == identity.uid)
                }
                if (visible.isEmpty()) item {
                    if (result == null) LinearProgressIndicator(Modifier.fillMaxWidth())
                    else EmptyPanel("Start the conversation", "Messages will appear here as they arrive.")
                }
                val cursor = oldest?.oldest
                if (oldest?.hasMore == true && cursor != null) item {
                    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                        TextButton(enabled = !pagination.busy, onClick = {
                            pagination.run("Could not load earlier messages. Try again.") {
                                val page = repository.older(spaceId, directId, cursor)
                                observed = (recent?.messages.orEmpty() + observed + older?.messages.orEmpty())
                                    .distinctBy(ChatMessage::id).filterNot(ChatMessage::pending)
                                older = page
                            }
                        }) { Text(if (pagination.busy) "Loading…" else "Load earlier messages") }
                        ChatTaskError(pagination)
                    }
                }
            }
            Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp)) {
                    val failed = failedDraft
                    if (failed != null) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            ChatTaskError(delivery)
                            TextButton(enabled = composer.text.isEmpty(), onClick = {
                                composer.setTextAndPlaceCursorAtEnd(failed)
                                failedDraft = null
                            }) { Text("Restore text") }
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            state = composer, label = { Text("Message") }, modifier = Modifier.weight(1f),
                            lineLimits = TextFieldLineLimits.MultiLine(1, 4),
                            isError = composer.text.length > CHAT_BODY_LIMIT,
                        )
                        Button(
                            enabled = !delivery.busy && failedDraft == null && composer.text.isNotBlank() &&
                                composer.text.length <= CHAT_BODY_LIMIT && result?.isSuccess == true,
                            onClick = {
                                val text = composer.text.toString()
                                composer.clearText()
                                delivery.run("Message could not send.") {
                                    try {
                                        repository.send(spaceId, directId, identity.uid, text)
                                    } catch (error: Exception) {
                                        if (error is CancellationException) throw error
                                        failedDraft = text
                                        throw error
                                    }
                                }
                            },
                        ) { Text(if (delivery.busy) "Sending" else "Send") }
                    }
                    if (composer.text.length > CHAT_BODY_LIMIT) {
                        Text("Use 4,000 characters or fewer.", color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}

/**
 * Renders one selectable message with direction, sender, time, and local delivery state.
 * @param message Message document to display.
 * @param sender Visible name of the sender.
 * @param own Whether the current account sent it.
 */
@Composable
private fun MessageBubble(message: ChatMessage, sender: String, own: Boolean) {
    val date = remember { DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT).withZone(ZoneId.systemDefault()) }
    BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = if (own) Alignment.CenterEnd else Alignment.CenterStart) {
        Surface(
            Modifier.widthIn(max = minOf(520.dp, maxWidth * 0.86f)),
            shape = MaterialTheme.shapes.large,
            color = if (own) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer,
        ) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (!own) Text(sender, style = MaterialTheme.typography.labelMedium)
                SelectionContainer { Text(message.body, style = MaterialTheme.typography.bodyLarge) }
                val stamp = if (message.pending) "Sending…" else message.time?.let(date::format)
                if (stamp != null) Text(stamp, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
