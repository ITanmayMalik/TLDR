package com.tldr.workspace.feature.notes.ui

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.tldr.workspace.app.AppActions
import com.tldr.workspace.app.WorkspaceModel
import com.tldr.workspace.core.design.WorkspaceFeedbackHost
import com.tldr.workspace.feature.notes.data.Note
import com.tldr.workspace.feature.notes.data.saveWrittenNote
import com.tldr.workspace.feature.notes.markdown.InlineFormat
import com.tldr.workspace.feature.notes.markdown.ParagraphFormat
import com.tldr.workspace.feature.notes.markdown.hasNoteContent
import com.tldr.workspace.feature.notes.markdown.inlineActive
import com.tldr.workspace.feature.notes.markdown.inlineEdits
import com.tldr.workspace.feature.notes.markdown.paragraphAt
import com.tldr.workspace.feature.notes.markdown.paragraphEdits

/**
 * Edits a single document and retains large drafts across rotation.
 * @param projectId Owning project.
 * @param note Existing note, when editing.
 * @param model Workspace operations.
 * @param actions App navigation.
 * @param saving Whether a write is in progress.
 * @param folderPath Suggested starting folder for a new note.
 * @param accountId Current account ID used to isolate unsaved drafts.
 * @param writerName Signed-in writer's resolved display name.
 */
@Composable
internal fun EditorPage(
    projectId: String, note: Note?, model: WorkspaceModel, actions: AppActions, saving: Boolean, accountId: String,
    folderPath: String, writerName: String,
) {
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val bodyFocus = remember { FocusRequester() }
    val drafts: EditorDraftModel = viewModel(key = "note-drafts:$accountId")
    val key = projectId to note?.id
    val draft = remember(drafts, key) { drafts.drafts.getOrPut(key) { EditorDraft(note, folderPath) } }
    val paragraph by remember(draft) {
        derivedStateOf { paragraphAt(draft.body.text.toString(), draft.body.selection.min) }
    }
    val active by remember(draft) {
        derivedStateOf {
            val source = draft.body.text.toString()
            val selection = draft.body.selection
            InlineFormat.entries.filterTo(mutableSetOf()) { inlineActive(source, selection.min, selection.max, it) }
        }
    }
    var speechError by remember { mutableStateOf(false) }
    var discard by rememberSaveable { mutableStateOf(false) }
    var choosingFolder by rememberSaveable { mutableStateOf(false) }
    var choosingStyle by rememberSaveable { mutableStateOf(false) }
    val feedback = remember { SnackbarHostState() }
    val undo = draft.pendingUndo
    LaunchedEffect(undo) {
        if (undo == null) return@LaunchedEffect
        val result = feedback.showSnackbar(undo.message, actionLabel = "Undo", withDismissAction = true,
            duration = SnackbarDuration.Long)
        if (result == SnackbarResult.ActionPerformed && !draft.undo(undo)) {
            feedback.showSnackbar("Further edits prevented Undo.", withDismissAction = true)
        }
        draft.clearUndo(undo)
    }
    val dirty = draft.hasChanges()
    val dirtyOnExit by rememberUpdatedState(dirty)
    DisposableEffect(drafts, key, draft) {
        onDispose { if (!dirtyOnExit) drafts.drafts.remove(key, draft) }
    }
    val close = {
        if (dirty) {
            discard = true
        } else {
            drafts.drafts.remove(key)
            actions.back()
        }
    }
    BackHandler(enabled = dirty && !saving, onBack = close)
    val recognizer = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val transcript = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
            if (transcript.isNullOrBlank()) speechError = true
            else draft.body.edit {
                val start = selection.min
                replace(start, selection.max, transcript)
                selection = TextRange(start + transcript.length)
            }
        }
    }
    val dictate: () -> Unit = {
        speechError = false
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_PROMPT, "Dictate note text")
        try {
            recognizer.launch(intent)
        } catch (_: ActivityNotFoundException) {
            speechError = true
        }
    }

    val applyParagraph: (ParagraphFormat) -> Unit = { style ->
        val selection = draft.body.selection
        draft.format(paragraphEdits(draft.body.text.toString(), selection.min, selection.max, style))
        bodyFocus.requestFocus()
    }
    Column(Modifier.fillMaxSize().imePadding()) {
        NoteDocumentActions(
            enabled = !saving,
            canSave = !saving && dirty && (note != null || hasNoteContent(draft.body.text)),
            move = { keyboard?.hide(); choosingFolder = true },
            dictate = dictate,
            save = {
                val body = draft.body.text.toString()
                val path = draft.folder.text.toString()
                model.saveRecord({ saveWrittenNote(projectId, note?.id, body, path, writerName) }) { id ->
                    focus.clearFocus()
                    keyboard?.hide()
                    drafts.drafts.remove(key)
                    actions.openNoteAfterEdit(projectId, id)
                }
            },
        )
        NoteFormattingToolbar(
            active, paragraph, !saving,
            changeInline = { style ->
                val selection = draft.body.selection
                draft.format(inlineEdits(draft.body.text.toString(), selection.min, selection.max, style), style)
                bodyFocus.requestFocus()
            },
            openStyles = { keyboard?.hide(); choosingStyle = true },
            toggleChecklist = { applyParagraph(if (paragraph == ParagraphFormat.Checklist) ParagraphFormat.Body else ParagraphFormat.Checklist) },
        )
        if (speechError) {
            Text(
                "Voice input is unavailable.",
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp)
                    .semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
        Box(Modifier.fillMaxSize()) {
            DocumentBody(draft.body, saving, bodyFocus)
            WorkspaceFeedbackHost(feedback, Modifier.align(Alignment.BottomCenter))
        }
    }
    if (choosingStyle) NoteStyleSheet(paragraph, dismiss = { choosingStyle = false }) { style ->
        choosingStyle = false
        applyParagraph(style)
    }
    if (choosingFolder) {
        NoteFolderSheet(
            current = draft.folder.text.toString(),
            dismiss = { choosingFolder = false },
            apply = { path ->
                draft.moveTo(path)
                choosingFolder = false
            },
        )
    }
    if (discard) NoteDiscardPopup(note != null, dismiss = { discard = false }) {
        drafts.drafts.remove(key)
        actions.back()
    }
}

/**
 * Provides one continuous, scrollable writing surface with native text selection.
 * @param body Document text and cursor position.
 * @param saving Whether editing is temporarily paused for a write.
 * @param bodyFocus Focus target used by the formatting toolbar.
 */
@Composable
private fun DocumentBody(body: TextFieldState, saving: Boolean, bodyFocus: FocusRequester) {
    val colors = MaterialTheme.colorScheme
    val typography = MaterialTheme.typography.bodyLarge
    Box(
        Modifier.fillMaxSize().background(colors.surfaceContainerLow),
        contentAlignment = Alignment.TopCenter,
    ) {
        BasicTextField(
            state = body,
            readOnly = saving,
            modifier = Modifier.widthIn(max = 760.dp).fillMaxSize().background(colors.surface).focusRequester(bodyFocus)
                .semantics { contentDescription = "Note body" },
            lineLimits = TextFieldLineLimits.MultiLine(),
            inputTransformation = noteListInput,
            outputTransformation = remember(typography.fontSize, colors.primary) { editorFormatting(typography.fontSize, colors.primary) },
            textStyle = typography.copy(color = colors.onSurface, lineHeight = 27.sp),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            cursorBrush = SolidColor(colors.primary),
            decorator = { input ->
                Box(Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 20.dp)) {
                    if (body.text.isEmpty()) Text(
                        "Start writing…",
                        Modifier.clearAndSetSemantics {},
                        style = typography.copy(lineHeight = 27.sp),
                        color = colors.onSurfaceVariant,
                    )
                    input()
                }
            },
        )
    }
}
