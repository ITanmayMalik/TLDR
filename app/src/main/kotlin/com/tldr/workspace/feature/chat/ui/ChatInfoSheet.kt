package com.tldr.workspace.feature.chat.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import com.tldr.workspace.core.design.AppIcon
import com.tldr.workspace.core.design.TldrIcon
import com.tldr.workspace.core.design.accessibleLabel
import com.tldr.workspace.core.design.headingLabel
import com.tldr.workspace.core.design.scrimEnterTransition
import com.tldr.workspace.core.design.scrimExitTransition
import com.tldr.workspace.core.design.sheetEnterTransition
import com.tldr.workspace.core.design.sheetExitTransition
import com.tldr.workspace.feature.chat.data.ChatIdentity
import com.tldr.workspace.feature.chat.data.ChatLink
import com.tldr.workspace.feature.chat.data.ChatMember
import com.tldr.workspace.feature.chat.data.ChatRepository
import com.tldr.workspace.feature.chat.data.inviteLink

private data class ChatInfoPalette(
    val sheetBackground: Color,
    val cardBackground: Color,
    val onSurface: Color,
    val accent: Color,
    val onAccent: Color,
    val muted: Color,
    val border: Color,
    val danger: Color,
)

@Composable
private fun rememberChatInfoPalette(): ChatInfoPalette {
    val scheme = MaterialTheme.colorScheme
    val isDark = scheme.surface.luminance() < 0.45f
    return if (isDark) {
        ChatInfoPalette(
            sheetBackground = scheme.surface,
            cardBackground = scheme.surfaceContainer,
            onSurface = scheme.onSurface,
            accent = scheme.primary,
            onAccent = scheme.onPrimary,
            muted = scheme.onSurfaceVariant,
            border = scheme.outlineVariant,
            danger = scheme.error,
        )
    } else {
        ChatInfoPalette(
            sheetBackground = Color(0xFFF8F7F1),
            cardBackground = Color(0xFFFFFFFF),
            onSurface = Color(0xFF202319),
            accent = Color(0xFF354E2C),
            onAccent = Color.White,
            muted = Color(0xFF39492D),
            border = Color(0xFF75816A),
            danger = Color(0xFF9D3E37),
        )
    }
}

/**
 * Displays the OliveBranch-style in-window Chat Info overlay with participant management,
 * inline teammate invitation, and project/chat tools.
 */
@Composable
internal fun ChatInfoSheet(
    visible: Boolean,
    link: ChatLink,
    directId: String?,
    title: String,
    identity: ChatIdentity,
    members: List<ChatMember>,
    membersLoading: Boolean,
    isArchived: Boolean,
    task: ChatTask,
    repository: ChatRepository,
    openWork: () -> Unit,
    showDrafts: (() -> Unit)?,
    onToggleArchive: () -> Unit,
    onDeleteForMe: () -> Unit,
    onLeaveChat: () -> Unit,
    dismiss: () -> Unit,
) {
    val palette = rememberChatInfoPalette()
    val inviteTask = rememberChatTask()
    val busy = task.busy || inviteTask.busy
    var showInvite by rememberSaveable(link.id) { mutableStateOf(false) }
    var removingMember by remember(link.id) { mutableStateOf<ChatMember?>(null) }
    var confirmingLeave by rememberSaveable(link.id) { mutableStateOf(false) }
    var confirmingDelete by rememberSaveable(link.id) { mutableStateOf(false) }
    var actionError by remember(link.id) { mutableStateOf<String?>(null) }
    val visibleMembers = remember(members, directId) {
        if (directId == null) members
        else {
            val participants = directId.split('~').toSet()
            members.filter { it.uid in participants }.ifEmpty { members }
        }
    }
    val scope = rememberCoroutineScope()
    val dragOffset = remember { Animatable(0f) }
    val dismissThresholdPx = with(LocalDensity.current) { 140.dp.toPx() }
    LaunchedEffect(visible) {
        if (visible) {
            dragOffset.snapTo(0f)
            showInvite = false
            actionError = null
        }
    }
    val settleOrDismiss: (Float) -> Unit = { velocity ->
        scope.launch {
            if (!busy && (dragOffset.value > dismissThresholdPx || velocity > 1200f)) dismiss()
            else dragOffset.animateTo(0f, spring())
        }
    }
    val nestedScrollConnection = remember(busy, dismissThresholdPx) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (busy || dragOffset.value <= 0f || available.y >= 0f) return Offset.Zero
                val next = (dragOffset.value + available.y).coerceAtLeast(0f)
                val consumedY = next - dragOffset.value
                scope.launch { dragOffset.snapTo(next) }
                return Offset(0f, consumedY)
            }

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (busy || source != NestedScrollSource.UserInput || available.y <= 0f) return Offset.Zero
                val next = dragOffset.value + available.y
                scope.launch { dragOffset.snapTo(next) }
                return Offset(0f, available.y)
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                if (!busy && dragOffset.value > 0f) {
                    if (dragOffset.value > dismissThresholdPx || available.y > 1200f) dismiss()
                    else dragOffset.animateTo(0f, spring())
                    return available
                }
                return Velocity.Zero
            }
        }
    }

    BackHandler(enabled = visible && !busy) {
        if (showInvite) showInvite = false else dismiss()
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val sheetMaxHeight = maxHeight * 0.94f
        val scrimAlpha = 0.32f * (1f - (dragOffset.value / (dismissThresholdPx * 3f)).coerceIn(0f, 1f))
        AnimatedVisibility(
            visible = visible,
            enter = scrimEnterTransition(),
            exit = scrimExitTransition(),
        ) {
            Box(
                Modifier.fillMaxSize()
                    .background(MaterialTheme.colorScheme.scrim.copy(alpha = scrimAlpha))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClickLabel = "Close",
                    ) { if (!busy) dismiss() },
            )
        }
        AnimatedVisibility(
            visible = visible,
            modifier = Modifier.align(Alignment.BottomCenter),
            enter = sheetEnterTransition(),
            exit = sheetExitTransition(),
        ) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 640.dp)
                    .heightIn(max = sheetMaxHeight)
                    .graphicsLayer { translationY = dragOffset.value }
                    .nestedScroll(nestedScrollConnection)
                    .testTag("chat_info_screen")
                    .semantics { paneTitle = if (showInvite) "Invite teammate" else "Chat info" }
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) {},
                shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
                color = palette.sheetBackground,
                contentColor = palette.onSurface,
            ) {
                Column(Modifier.fillMaxWidth()) {
                    Column(
                        Modifier.fillMaxWidth().background(palette.cardBackground).draggable(
                            orientation = Orientation.Vertical,
                            enabled = !busy,
                            state = rememberDraggableState { delta ->
                                scope.launch { dragOffset.snapTo((dragOffset.value + delta).coerceAtLeast(0f)) }
                            },
                            onDragStopped = { velocity -> settleOrDismiss(velocity) },
                        ),
                    ) {
                        Box(Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 2.dp), contentAlignment = Alignment.Center) {
                            Box(Modifier.size(width = 36.dp, height = 4.dp).background(palette.muted.copy(alpha = 0.35f), CircleShape))
                        }
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (!showInvite) {
                                IconButton(
                                    onClick = { if (!busy) dismiss() },
                                    enabled = !busy,
                                    modifier = Modifier.testTag("chat_info_back").accessibleLabel("Close"),
                                ) { TldrIcon(AppIcon.Close) }
                                Text("Chat info", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                            } else {
                                Text(
                                    "Invite teammate",
                                    Modifier.weight(1f).padding(start = 8.dp),
                                    style = MaterialTheme.typography.titleLarge,
                                )
                                TextButton(onClick = { showInvite = false }, enabled = !busy) { Text("Cancel") }
                            }
                        }
                    }
                    if (busy || membersLoading) {
                        LinearProgressIndicator(Modifier.fillMaxWidth(), color = palette.accent)
                    }
                    val displayedError = actionError ?: task.error ?: inviteTask.error
                    displayedError?.let { errorText ->
                        Text(
                            errorText,
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
                                .semantics { liveRegion = LiveRegionMode.Polite },
                        )
                    }

                    AnimatedContent(
                        targetState = showInvite,
                        transitionSpec = {
                            val dir = if (targetState) 1 else -1
                            (slideInHorizontally(tween(220)) { dir * it / 4 } + fadeIn(tween(180))) togetherWith
                                (slideOutHorizontally(tween(180)) { -dir * it / 4 } + fadeOut(tween(140)))
                        },
                        label = "chat-info-mode",
                    ) { inviteMode ->
                        if (!inviteMode) {
                            ChatInfoDetailsList(
                                palette = palette,
                                link = link,
                                directId = directId,
                                title = title,
                                identity = identity,
                                members = visibleMembers,
                                busy = busy,
                                isArchived = isArchived,
                                onRemoveMember = { removingMember = it },
                                onOpenInvite = {
                                    actionError = null
                                    showInvite = true
                                },
                                onOpenWork = {
                                    dismiss()
                                    openWork()
                                },
                                onOpenDrafts = showDrafts?.let { open ->
                                    {
                                        dismiss()
                                        open()
                                    }
                                },
                                onToggleArchive = onToggleArchive,
                                onRequestDelete = { confirmingDelete = true },
                                onRequestLeave = if (!link.owner) ({ confirmingLeave = true }) else null,
                            )
                        } else {
                            InlineInviteView(
                                palette = palette,
                                task = inviteTask,
                                createInvite = { email -> repository.createInvite(link.id, email) },
                                done = { showInvite = false },
                            )
                        }
                    }
                }
            }
        }
    }

    removingMember?.let { member ->
        AlertDialog(
            onDismissRequest = { if (!busy) removingMember = null },
            title = { Text("Remove ${member.name}?") },
            text = { Text("Their access to this project's group and direct messages ends immediately.") },
            confirmButton = {
                TextButton(
                    enabled = !busy,
                    onClick = {
                        val uid = member.uid
                        removingMember = null
                        actionError = null
                        task.run("Could not remove the member. Try again.") {
                            repository.removeMember(link.id, uid)
                        }
                    },
                ) { Text("Remove member", color = palette.danger) }
            },
            dismissButton = {
                TextButton(enabled = !busy, onClick = { removingMember = null }) { Text("Cancel") }
            },
        )
    }
    if (confirmingLeave) {
        LeaveChatDialog(task, { confirmingLeave = false }) {
            confirmingLeave = false
            onLeaveChat()
        }
    }
    if (confirmingDelete) {
        AlertDialog(
            onDismissRequest = { if (!busy) confirmingDelete = false },
            title = { Text("Delete chat on your device?") },
            text = {
                Text("This clears the chat history on your account only. Other members keep their history, and a new message will reopen the chat.")
            },
            confirmButton = {
                TextButton(
                    enabled = !busy,
                    onClick = {
                        confirmingDelete = false
                        onDeleteForMe()
                    },
                ) { Text("Delete for me", color = palette.danger) }
            },
            dismissButton = {
                TextButton(enabled = !busy, onClick = { confirmingDelete = false }) { Text("Cancel") }
            },
        )
    }
}

@Composable
private fun ChatInfoDetailsList(
    palette: ChatInfoPalette,
    link: ChatLink,
    directId: String?,
    title: String,
    identity: ChatIdentity,
    members: List<ChatMember>,
    busy: Boolean,
    isArchived: Boolean,
    onRemoveMember: (ChatMember) -> Unit,
    onOpenInvite: () -> Unit,
    onOpenWork: () -> Unit,
    onOpenDrafts: (() -> Unit)?,
    onToggleArchive: () -> Unit,
    onRequestDelete: () -> Unit,
    onRequestLeave: (() -> Unit)?,
) {
    val countLabel = if (directId != null) "Direct message · ${link.title}"
    else if (members.size == 1) "1 person" else "${members.size} people"

    LazyColumn(
        Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(start = 20.dp, top = 16.dp, end = 20.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Surface(
                    Modifier.size(72.dp),
                    shape = RoundedCornerShape(22.dp),
                    color = palette.accent,
                    contentColor = palette.onAccent,
                    shadowElevation = 5.dp,
                ) {
                    Box(Modifier.padding(20.dp), contentAlignment = Alignment.Center) {
                        TldrIcon(if (directId == null) AppIcon.Group else AppIcon.Account, Modifier.size(32.dp))
                    }
                }
                Spacer(Modifier.height(12.dp))
                Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                Text(countLabel, style = MaterialTheme.typography.bodySmall, color = palette.muted)
            }
        }
        item {
            HorizontalDivider(color = palette.border)
            Text(
                "PEOPLE IN THIS CHAT",
                Modifier.padding(top = 8.dp).headingLabel(),
                style = MaterialTheme.typography.labelLarge,
                color = palette.muted,
            )
        }
        items(members, key = ChatMember::uid) { member ->
            val roleLabel = when {
                member.uid == identity.uid && member.owner -> "You · Owner"
                member.uid == identity.uid -> "You"
                member.owner -> "Owner"
                else -> null
            }
            Card(
                Modifier.fillMaxWidth().testTag("chat_member_${member.uid}"),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = palette.cardBackground, contentColor = palette.onSurface),
                border = BorderStroke(1.dp, palette.border),
            ) {
                ListItem(
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent, headlineColor = palette.onSurface,
                        supportingColor = palette.muted),
                    supportingContent = roleLabel?.let { { Text(it) } },
                    leadingContent = {
                        Surface(
                            Modifier.size(42.dp),
                            shape = CircleShape,
                            color = palette.accent.copy(alpha = 0.14f),
                            contentColor = palette.accent,
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    member.name.trim().take(1).uppercase().ifEmpty { "?" },
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }
                    },
                    trailingContent = if (link.owner && !member.owner && member.uid != identity.uid) {
                        {
                            IconButton(
                                onClick = { onRemoveMember(member) },
                                enabled = !busy,
                                modifier = Modifier.testTag("chat_remove_${member.uid}")
                                    .accessibleLabel("Remove ${member.name} from this group"),
                            ) { TldrIcon(AppIcon.PersonRemove) }
                        }
                    } else null,
                ) { Text(member.name, fontWeight = FontWeight.Medium) }
            }
        }
        if (link.owner) {
            item {
                HorizontalDivider(color = palette.border)
                Spacer(Modifier.height(12.dp))
                OutlinedButton(
                    onClick = onOpenInvite,
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth().height(52.dp).testTag("chat_add_people"),
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, palette.border),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = palette.accent),
                ) {
                    TldrIcon(AppIcon.PersonAdd, Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Invite teammate")
                }
            }
        }
        item {
            HorizontalDivider(color = palette.border)
            Text(
                "Project & chat tools",
                Modifier.padding(top = 12.dp).headingLabel(),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = onOpenWork,
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = palette.onAccent),
                ) {
                    TldrIcon(AppIcon.Work, Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Shared work")
                }
                if (onOpenDrafts != null) {
                    OutlinedButton(
                        onClick = onOpenDrafts,
                        enabled = !busy,
                        modifier = Modifier.fillMaxWidth().height(52.dp),
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, palette.border),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = palette.onSurface),
                    ) {
                        TldrIcon(AppIcon.Notes, Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Saved drafts")
                    }
                }
                OutlinedButton(
                    onClick = onToggleArchive,
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, palette.border),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = palette.onSurface),
                ) {
                    TldrIcon(AppIcon.Archive, Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(if (isArchived) "Unarchive chat" else "Archive chat")
                }
                OutlinedButton(
                    onClick = onRequestDelete,
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, palette.danger.copy(alpha = 0.45f)),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = palette.danger),
                ) {
                    TldrIcon(AppIcon.Delete, Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Delete chat for me")
                }
                if (onRequestLeave != null) {
                    OutlinedButton(
                        onClick = onRequestLeave,
                        enabled = !busy,
                        modifier = Modifier.fillMaxWidth().height(52.dp).testTag("chat_leave_group"),
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, palette.danger.copy(alpha = 0.45f)),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = palette.danger),
                    ) {
                        TldrIcon(AppIcon.PersonRemove, Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Leave project chat")
                    }
                }
            }
        }
    }
}

@Composable
private fun InlineInviteView(
    palette: ChatInfoPalette,
    task: ChatTask,
    createInvite: suspend (String) -> String,
    done: () -> Unit,
) {
    val address = rememberTextFieldState()
    var code by rememberSaveable { mutableStateOf<String?>(null) }
    var copied by rememberSaveable { mutableStateOf(false) }
    var emailOpened by remember { mutableStateOf(false) }
    var shareFailed by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val generated = code

    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
            .padding(start = 20.dp, top = 16.dp, end = 20.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (generated == null) {
            Text(
                "Enter your teammate's Bulletin sign-in email. They can join the project chat and shared work with this single-use invite.",
                color = palette.muted,
                style = MaterialTheme.typography.bodyMedium,
            )
            OutlinedTextField(
                state = address,
                label = { Text("Teammate email") },
                enabled = !task.busy,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                lineLimits = TextFieldLineLimits.SingleLine,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = palette.cardBackground,
                    unfocusedContainerColor = palette.cardBackground,
                ),
            )
            Button(
                enabled = !task.busy && '@' in address.text,
                onClick = {
                    task.run("Could not create the invitation. Check the address and your connection.") {
                        val created = createInvite(address.text.toString())
                        code = created
                        emailOpened = composeInviteEmail(context, address.text.toString(), created)
                        shareFailed = !emailOpened
                    }
                },
                modifier = Modifier.fillMaxWidth().height(52.dp),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = palette.onAccent),
            ) {
                TldrIcon(AppIcon.PersonAdd, Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text("Create invite")
            }
        } else {
            Text(
                "Invite ready for ${address.text.toString().trim()}. It expires in six days.",
                color = palette.muted,
                style = MaterialTheme.typography.bodyMedium,
            )
            Card(
                Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = palette.cardBackground, contentColor = palette.onSurface),
                border = BorderStroke(1.dp, palette.border),
            ) {
                SelectionContainer {
                    Text(
                        generated,
                        Modifier.padding(16.dp),
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
            if (emailOpened) {
                Text("The email draft is ready in your mail app. Send it to deliver the invitation.", color = palette.muted)
            }
            if (shareFailed) {
                Text("Could not open an email or share app. Copy the code instead.", color = palette.danger)
            }
            Button(
                onClick = {
                    emailOpened = composeInviteEmail(context, address.text.toString(), generated)
                    shareFailed = !emailOpened
                },
                modifier = Modifier.fillMaxWidth().height(52.dp),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = palette.onAccent),
            ) { Text("Send invitation email") }
            OutlinedButton(
                onClick = {
                    context.getSystemService(ClipboardManager::class.java)
                        ?.setPrimaryClip(ClipData.newPlainText("Bulletin invite", generated))
                    copied = true
                },
                modifier = Modifier.fillMaxWidth().height(52.dp),
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, palette.border),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = palette.onSurface),
            ) { Text(if (copied) "Copied" else "Copy code") }
            OutlinedButton(
                onClick = {
                    val send = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, "Join my project in Bulletin. ${inviteLink(generated)}")
                    }
                    shareFailed = runCatching { context.startActivity(Intent.createChooser(send, null)) }.isFailure
                },
                modifier = Modifier.fillMaxWidth().height(52.dp),
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, palette.border),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = palette.onSurface),
            ) { Text("Share invite") }
            TextButton(
                onClick = {
                    address.clearText()
                    code = null
                    done()
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Done", color = palette.accent) }
        }
    }
}
