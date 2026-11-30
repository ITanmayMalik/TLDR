package com.tldr.workspace.feature.notes.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.tldr.workspace.app.AppActions
import com.tldr.workspace.app.WorkspaceModel
import com.tldr.workspace.core.design.ActionHeading
import com.tldr.workspace.core.design.ActionMenu
import com.tldr.workspace.core.design.AppIcon
import com.tldr.workspace.core.design.EmptyPanel
import com.tldr.workspace.core.design.EntryCard
import com.tldr.workspace.core.design.ItemAction
import com.tldr.workspace.core.design.ItemActionsSheet
import com.tldr.workspace.core.design.MenuAction
import com.tldr.workspace.core.design.TldrIcon
import com.tldr.workspace.core.design.WorkspaceSearchField
import com.tldr.workspace.core.design.headingLabel
import com.tldr.workspace.core.design.WorkspaceFeedbackHost
import com.tldr.workspace.feature.notes.data.Note
import com.tldr.workspace.feature.notes.data.NoteComment
import com.tldr.workspace.feature.notes.data.NoteExport
import com.tldr.workspace.feature.notes.data.comment
import com.tldr.workspace.feature.notes.data.deleteNote
import com.tldr.workspace.feature.notes.data.deleteNoteFolder
import com.tldr.workspace.feature.notes.data.isInNoteFolder
import com.tldr.workspace.feature.notes.data.replyToComment
import com.tldr.workspace.feature.notes.data.setCommentResolved
import com.tldr.workspace.feature.notes.data.toggleChecklist
import com.tldr.workspace.feature.notes.markdown.readerBlocks
import com.tldr.workspace.feature.notes.markdown.notePreview
import com.tldr.workspace.feature.projects.data.Project
import com.tldr.workspace.feature.work.ui.displayTime
import com.tldr.workspace.ui.EditorRoute
import com.tldr.workspace.ui.NoteRoute
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private val noteIdsSaver = listSaver<List<String>, String>(save = { it }, restore = { it })

/**
 * Shows a project's searchable notes and capture actions.
 * @param project Selected project.
 * @param actions App navigation and file import.
 * @param model Saves confirmed note and folder deletions.
 * @param busy Whether a write or import is running.
 */
@Composable
internal fun NotesPage(project: Project, actions: AppActions, model: WorkspaceModel, busy: Boolean) {
    val query = rememberTextFieldState()
    var folder by rememberSaveable(project.id) { mutableStateOf("") }
    var menu by rememberSaveable(project.id) { mutableStateOf<String?>(null) }
    var deleting by rememberSaveable(project.id) { mutableStateOf<String?>(null) }
    var folderSnapshot by rememberSaveable(project.id, stateSaver = noteIdsSaver) { mutableStateOf(emptyList()) }
    val feedback = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var sharing by remember { mutableStateOf(false) }
    val text = query.text.toString().trim()
    val relevant = remember(project.notes, text, folder) {
        project.notes.asReversed().filter {
            if (text.isEmpty()) it.folderPath == folder
            else it.title.contains(text, ignoreCase = true) || it.body.contains(text, ignoreCase = true) ||
                it.folderPath.contains(text, ignoreCase = true) || it.addedBy.orEmpty().contains(text, ignoreCase = true)
        }
    }
    val folders = remember(project.notes, folder) { childFolders(project.notes, folder) }
    val browseParent = { folder = folder.substringBeforeLast('/', "") }
    BackHandler(enabled = folder.isNotEmpty() && text.isEmpty(), onBack = browseParent)
    val create = { actions.open(EditorRoute(project.id, folderPath = folder)) }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier.widthIn(max = 800.dp).fillMaxSize(),
            contentPadding = PaddingValues(start = 24.dp, top = 14.dp, end = 24.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
                ActionHeading("Notes", folder.takeIf { it.isNotEmpty() }) {
                    Button(onClick = create, enabled = !busy) { Text("New note") }
                    ActionMenu("Notes actions", !busy, listOf(MenuAction("Import files") {
                        folder = ""
                        query.setTextAndPlaceCursorAtEnd("")
                        actions.importFiles(project.id)
                    }))
                }
                if (folder.isNotEmpty() && text.isEmpty()) TextButton(onClick = browseParent) {
                    TldrIcon(AppIcon.Back)
                    Text("Parent folder", Modifier.padding(start = 8.dp))
                }
            }
            if (project.notes.isNotEmpty()) item {
                NotesSearch(query)
            }
            if (text.isEmpty()) items(folders, key = { "folder-$it" }) { path ->
                EntryCard(path.substringAfterLast('/'), "Folder", AppIcon.Projects,
                    longPress = { if (!busy && !sharing) menu = "folder:$path" }) { folder = path }
            }
            when {
                project.notes.isEmpty() -> item {
                    EmptyPanel("No notes yet", "Create a note or import documents from this device.")
                }
                relevant.isEmpty() && text.isNotEmpty() -> item {
                    EmptyPanel("No matching notes", "Search by title or note text.", "Clear search") {
                        query.setTextAndPlaceCursorAtEnd("")
                    }
                }
                else -> items(relevant, key = Note::id) { note ->
                    val preview = remember(note.body) { notePreview(note.body) }
                        .trimStart('#', ' ').take(120)
                    val detail = listOfNotNull(
                        note.attribution(),
                        note.folderPath.takeIf { text.isNotEmpty() && it.isNotEmpty() },
                        if (note.usesWriterName) null else preview.ifBlank { "Empty note" },
                    ).joinToString(" · ")
                    val label = if (note.usesWriterName) preview.ifBlank { "Empty note" } else note.title
                    EntryCard(label, detail, AppIcon.Notes, longPress = { if (!busy && !sharing) menu = "note:${note.id}" }) {
                        if (!busy) actions.open(NoteRoute(project.id, note.id))
                    }
                }
            }
        }
        WorkspaceFeedbackHost(feedback, Modifier.align(Alignment.BottomCenter))
    }
    val target = menu
    if (target != null) {
        val selectedFolder = target.removePrefix("folder:").takeIf { target.startsWith("folder:") }
        val selectedNote = project.notes.firstOrNull { target == "note:${it.id}" }
        val notes = if (selectedFolder == null) listOfNotNull(selectedNote)
            else project.notes.filter { it.folderPath.isInNoteFolder(selectedFolder) }
        val title = selectedFolder?.substringAfterLast('/') ?: selectedNote?.displayTitle()
        if (title != null && notes.isNotEmpty()) {
            val kind = if (selectedFolder == null) "note" else "folder"
            ItemActionsSheet(title, listOf(
                ItemAction("Share $kind", AppIcon.Share) {
                    sharing = true
                    scope.launch {
                        try {
                            val export = notes.map {
                                NoteExport(it.displayTitle(), selectedFolder?.let { path ->
                                    it.folderPath.removePrefix(path).trimStart('/')
                                }.orEmpty(), it.body)
                            }
                            shareNoteExport(context, title, export, selectedFolder != null)
                        } catch (error: Exception) {
                            if (error is CancellationException) throw error
                            feedback.showSnackbar("Could not share this $kind.")
                        } finally {
                            sharing = false
                        }
                    }
                },
                ItemAction("Delete $kind", AppIcon.Delete, destructive = true) {
                    folderSnapshot = notes.map(Note::id)
                    deleting = target
                },
            )) { menu = null }
        }
    }
    deleting?.let { targetId ->
        val path = targetId.removePrefix("folder:").takeIf { targetId.startsWith("folder:") }
        val note = project.notes.firstOrNull { targetId == "note:${it.id}" }
        val title = path?.substringAfterLast('/') ?: note?.displayTitle()
        if (title != null) NoteRemovalDialog(title, folderSnapshot.size.takeIf { path != null }, busy, { deleting = null }) {
            val expectedIds = folderSnapshot.toSet()
            val noteId = note?.id
            deleting = null
            model.save({
                if (path != null) deleteNoteFolder(project.id, path, expectedIds)
                else deleteNote(project.id, checkNotNull(noteId))
            }) {
                scope.launch { feedback.showSnackbar(if (path == null) "Note deleted." else "Folder deleted.") }
            }
        }
    }
}

/**
 * Resolves the visible name used for written notes and imported notes.
 * @return A short title for the popup and export.
 */
private fun Note.displayTitle(): String =
    if (usesWriterName) notePreview(body).trimStart('#', ' ').take(120).ifBlank { "Empty note" } else title

/**
 * Finds the next visible level in the project folder tree.
 * @param notes Notes with persisted folder paths.
 * @param parent Currently open folder or an empty root path.
 * @return Distinct immediate child paths.
 */
private fun childFolders(notes: List<Note>, parent: String): List<String> {
    val prefix = if (parent.isEmpty()) "" else "$parent/"
    return notes.mapNotNull { note ->
        val path = note.folderPath
        if (!path.startsWith(prefix)) return@mapNotNull null
        path.removePrefix(prefix).substringBefore('/').takeIf { it.isNotEmpty() }?.let { prefix + it }
    }.distinct().sortedWith(String.CASE_INSENSITIVE_ORDER)
}

/**
 * Renders a state-based note search field.
 * @param state Search query and cursor.
 */
@Composable
private fun NotesSearch(state: TextFieldState) {
    WorkspaceSearchField(state, "Search notes")
}

/**
 * Displays the note reader and anchored comment threads.
 * @param projectId Owning project.
 * @param note Note and its persisted threads.
 * @param model Workspace operations.
 * @param actions App navigation.
 * @param saving Whether a write is in progress.
 */
@Composable
internal fun NotePage(
    projectId: String, note: Note, model: WorkspaceModel, actions: AppActions, saving: Boolean,
    writerName: String = "",
) {
    var selectedThreadId by rememberSaveable(note.id) { mutableStateOf<String?>(null) }
    var showResolved by rememberSaveable(note.id) { mutableStateOf(false) }
    var selection by remember(note.id, note.body) { mutableStateOf<TextRange?>(null) }
    val blocks = remember(note.body) { readerBlocks(note.body) }
    val openComments = remember(note.comments) { note.comments.filterNot(NoteComment::resolved) }
    val resolvedComments = remember(note.comments) { note.comments.filter(NoteComment::resolved) }
    val activeThread = note.comments.firstOrNull { it.id == selectedThreadId }
    val beginComment: (TextRange) -> Unit = { range -> if (!saving) selection = range }
    val openThread: (String) -> Unit = { selectedThreadId = it }
    val toggleChecklist: (Int) -> Unit = { offset ->
        if (!saving) model.save({ toggleChecklist(projectId, note.id, note.body, offset) })
    }

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier.widthIn(max = 850.dp).fillMaxSize(),
            contentPadding = PaddingValues(start = 24.dp, top = 20.dp, end = 24.dp, bottom = 30.dp),
            verticalArrangement = Arrangement.spacedBy(15.dp),
        ) {
            item {
                val edit = { actions.open(EditorRoute(projectId, note.id)) }
                if (note.usesWriterName) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            note.attribution(), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        TextButton(onClick = edit, enabled = !saving) { Text("Edit note") }
                    }
                } else {
                    ActionHeading(note.title, note.attribution()) {
                        TextButton(onClick = edit, enabled = !saving) { Text("Edit note") }
                    }
                }
            }
            if (blocks.isEmpty()) item {
                EmptyPanel("This note is empty", "Use Edit note to add text.")
            }
            items(blocks, key = { it.start }) { block ->
                NoteReaderBlock(block, note, beginComment, openThread, toggleChecklist)
            }
            item {
                Box(
                    Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 4.dp)
                        .height(2.5.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary)
                )
            }
            item {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        "Comments (${openComments.size})",
                        modifier = Modifier.weight(1f).headingLabel(),
                        style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold,
                    )
                    if (resolvedComments.isNotEmpty()) {
                        OutlinedButton(onClick = { showResolved = true }, enabled = !saving) {
                            Text("Resolved (${resolvedComments.size})")
                        }
                    }
                }
                if (openComments.isEmpty()) Text(
                    when {
                        note.body.isBlank() -> "No comments yet."
                        resolvedComments.isNotEmpty() -> "All comments are resolved. Select text to add a new comment."
                        else -> "Select text to add a comment."
                    },
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            items(openComments, key = { "comment-${it.id}" }) { thread ->
                val meta = listOfNotNull(
                    thread.author ?: "Unknown",
                    thread.createdAt?.displayTime(),
                    if (thread.start < 0) "Original selection" else null,
                    "${thread.replies.size} ${if (thread.replies.size == 1) "reply" else "replies"}",
                ).joinToString(" · ")
                EntryCard("“${thread.quote.take(96)}”", "$meta\n${thread.message}", AppIcon.Drafts) {
                    openThread(thread.id)
                }
            }
        }
    }

    selection?.let { range ->
        CommentComposer(note.body.substring(range.start, range.end), saving, { selection = null }) { message ->
            model.save({ comment(projectId, note.id, note.body, range.start, range.end, message, author = writerName) }) {
                selection = null
            }
        }
    }
    if (showResolved) {
        ResolvedCommentsSheet(
            comments = resolvedComments,
            dismiss = { showResolved = false },
            open = { id ->
                showResolved = false
                selectedThreadId = id
            },
        )
    }
    activeThread?.let { thread ->
        CommentThread(
            thread = thread, saving = saving, dismiss = { selectedThreadId = null },
            reply = { message, done ->
                model.save({ replyToComment(projectId, note.id, thread.id, message, author = writerName) }) { done() }
            },
            toggle = {
                val resolving = !thread.resolved
                model.save({ setCommentResolved(projectId, note.id, thread.id, resolving, resolvedBy = writerName) }) {
                    if (resolving) selectedThreadId = null
                }
            },
        )
    }
}

/**
 * Shows resolved comment threads separately from the active note discussion.
 * @param comments Resolved threads for this note.
 * @param dismiss Closes the sheet.
 * @param open Opens the selected resolved thread for inspection or reopening.
 */
@Composable
private fun ResolvedCommentsSheet(
    comments: List<NoteComment>, dismiss: () -> Unit, open: (String) -> Unit,
) {
    NoteSheet("Resolved comments (${comments.size})", "Tap any resolved thread to inspect or reopen it.", dismiss = dismiss) {
        if (comments.isEmpty()) {
            EmptyPanel("No resolved comments", "Resolved discussions will appear here.")
        } else {
            comments.forEach { thread ->
                val detail = buildList {
                    add(thread.author ?: "Unknown")
                    thread.createdAt?.let { add(it.displayTime()) }
                    val resolvedInfo = listOfNotNull(
                        thread.resolvedBy?.let { "Resolved by $it" } ?: "Resolved",
                        thread.resolvedAt?.displayTime(),
                    ).joinToString(" · ")
                    add(resolvedInfo)
                }.joinToString(" · ")
                EntryCard("“${thread.quote.take(96)}”", "$detail\n${thread.message}", AppIcon.StatusDone) {
                    open(thread.id)
                }
            }
        }
    }
}

/**
 * Shows the selected quote and collects the initial comment.
 * @param quote Selected text shown to the author.
 * @param saving Whether a write is in progress.
 * @param dismiss Closes the composer.
 * @param submit Saves the comment.
 */
@Composable
private fun CommentComposer(quote: String, saving: Boolean, dismiss: () -> Unit, submit: (String) -> Unit) {
    val message = rememberTextFieldState()
    NoteSheet(
        "Add comment", dismiss = dismiss, canDismiss = !saving,
        footer = {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                Button(onClick = { submit(message.text.toString().trim()) }, enabled = !saving && message.text.isNotBlank()) {
                    Text("Save comment")
                }
            }
        },
    ) {
        CommentQuote(quote.take(240))
        OutlinedTextField(state = message, label = { Text("Comment") }, modifier = Modifier.fillMaxWidth(), enabled = !saving)
    }
}

/**
 * Opens the anchored quote, replies, and resolution controls in a bottom sheet.
 * @param thread Selected discussion.
 * @param saving Whether a write is in progress.
 * @param dismiss Closes the thread.
 * @param reply Saves a reply and calls the completion callback when it is committed.
 * @param toggle Resolves or reopens the thread.
 */
@Composable
private fun CommentThread(
    thread: NoteComment,
    saving: Boolean,
    dismiss: () -> Unit,
    reply: (String, () -> Unit) -> Unit,
    toggle: () -> Unit,
) {
    val draft = rememberTextFieldState()
    val detail = buildList {
        if (thread.resolved) {
            add(listOfNotNull(thread.resolvedBy?.let { "Resolved by $it" } ?: "Resolved", thread.resolvedAt?.displayTime()).joinToString(" · "))
        }
        if (thread.start < 0) add("Original selection")
    }.joinToString(" · ").ifEmpty { null }
    NoteSheet(
        "Comment thread", detail = detail,
        dismiss = dismiss, canDismiss = !saving,
        footer = {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    enabled = draft.text.isNotBlank() && !saving,
                    onClick = { reply(draft.text.toString().trim()) { draft.setTextAndPlaceCursorAtEnd("") } },
                ) { Text("Save reply") }
                OutlinedButton(enabled = !saving, onClick = toggle) { Text(if (thread.resolved) "Reopen" else "Resolve") }
            }
        },
    ) {
        CommentQuote(thread.quote)
        Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(thread.author ?: "Unknown", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                    thread.createdAt?.let {
                        Text(it.displayTime(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Text(thread.message, style = MaterialTheme.typography.bodyLarge)
            }
        }
        thread.replies.forEach { replyItem ->
            Surface(
                Modifier.fillMaxWidth().padding(start = 12.dp),
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(Modifier.width(2.dp).height(34.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text(replyItem.author ?: "Unknown", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                            replyItem.createdAt?.let {
                                Text(it.displayTime(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        Text(replyItem.message, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
        OutlinedTextField(state = draft, label = { Text("Reply") }, modifier = Modifier.fillMaxWidth(), enabled = !saving)
    }
}

/**
 * Distinguishes the selected note passage from the discussion.
 * @param quote Selected text from the note.
 */
@Composable
private fun CommentQuote(quote: String) {
    Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.secondaryContainer) {
        Text("“$quote”", Modifier.fillMaxWidth().padding(14.dp), style = MaterialTheme.typography.bodyMedium)
    }
}

/**
 * Describes who originally added this note.
 * @return A display label for attributed and legacy notes.
 */
private fun Note.attribution(): String = addedBy?.let { "Added by $it" } ?: "Author unknown"
