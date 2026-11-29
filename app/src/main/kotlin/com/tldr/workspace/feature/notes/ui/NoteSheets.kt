package com.tldr.workspace.feature.notes.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.tldr.workspace.core.design.AppIcon
import com.tldr.workspace.core.design.TldrIcon
import com.tldr.workspace.core.design.WorkspaceSheet
import com.tldr.workspace.core.design.accessibleLabel
import com.tldr.workspace.core.design.headingLabel
import com.tldr.workspace.feature.notes.markdown.ParagraphFormat

/**
 * Presents a swipeable note sheet with a fixed header and a scrolling body.
 * @param title Sheet title.
 * @param detail Optional supporting text below the title.
 * @param dismiss Closes the sheet without applying changes.
 * @param canDismiss Whether the sheet can close while an operation is in flight.
 * @param footer Optional actions pinned below the scrolling content.
 * @param content Scrollable content between the header and footer.
 */
@Composable
internal fun NoteSheet(
    title: String, detail: String? = null, dismiss: () -> Unit, canDismiss: Boolean = true,
    footer: (@Composable () -> Unit)? = null, content: @Composable () -> Unit,
) {
    WorkspaceSheet(dismiss, canDismiss) {
        Column(Modifier.fillMaxWidth().semantics { paneTitle = title }) {
            Row(
                Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(title, Modifier.headingLabel(), style = MaterialTheme.typography.titleLarge)
                    if (detail != null) Text(detail, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium)
                }
                IconButton(dismiss, enabled = canDismiss, modifier = Modifier.accessibleLabel("Close $title")) {
                    Text("×", Modifier.clearAndSetSemantics {}, style = MaterialTheme.typography.headlineSmall)
                }
            }
            Column(
                Modifier.weight(1f, fill = false).fillMaxWidth().verticalScroll(rememberScrollState())
                    .padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) { content() }
            if (footer != null) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Box(Modifier.padding(horizontal = 20.dp, vertical = 10.dp)) { footer() }
            }
        }
    }
}

/**
 * Gives paragraph styles a visual preview and separates text styles from lists.
 * @param current Style applied at the caret or selection.
 * @param dismiss Closes the style picker.
 * @param apply Applies the selected style.
 */
@Composable
internal fun NoteStyleSheet(current: ParagraphFormat, dismiss: () -> Unit, apply: (ParagraphFormat) -> Unit) {
    NoteSheet("Paragraph style", dismiss = dismiss) {
        StyleGroup("Text", listOf(ParagraphFormat.Body, ParagraphFormat.Heading, ParagraphFormat.Subheading,
            ParagraphFormat.Quote), current, apply)
        StyleGroup("Lists", listOf(ParagraphFormat.Bullets, ParagraphFormat.Numbered, ParagraphFormat.Checklist),
            current, apply)
    }
}

/**
 * Displays the styles in one section as compact tiles.
 * @param title Group heading.
 * @param styles Available styles in this group.
 * @param current Active item.
 * @param apply Applies a style from this group.
 */
@Composable
private fun StyleGroup(title: String, styles: List<ParagraphFormat>, current: ParagraphFormat, apply: (ParagraphFormat) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, Modifier.headingLabel(), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        styles.chunked(2).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { style -> StyleTile(style, style == current, { apply(style) }, Modifier.weight(1f)) }
                if (row.size == 1) Box(Modifier.weight(1f))
            }
        }
    }
}

/**
 * Draws a selectable tile with a paragraph style sample.
 * @param style Available paragraph style.
 * @param selected Whether this style is active.
 * @param choose Applies this style.
 * @param modifier Tile width and placement constraints.
 */
@Composable
private fun StyleTile(style: ParagraphFormat, selected: Boolean, choose: () -> Unit, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    Surface(
        modifier = modifier,
        shape = MaterialTheme.shapes.medium,
        color = if (selected) colors.primaryContainer else colors.surface,
        contentColor = if (selected) colors.onPrimaryContainer else colors.onSurface,
    ) {
        Column(
            Modifier.selectable(selected, onClick = choose, role = Role.RadioButton)
                .heightIn(min = 62.dp).padding(horizontal = 12.dp, vertical = 7.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
        ) {
            val sample = when (style) {
                ParagraphFormat.Bullets -> "•  —"
                ParagraphFormat.Numbered -> "1.  —"
                ParagraphFormat.Checklist -> "☐  —"
                ParagraphFormat.Quote -> "│  Aa"
                else -> "Aa"
            }
            Text(sample, Modifier.clearAndSetSemantics {}, style = when (style) {
                ParagraphFormat.Heading -> type.titleLarge.copy(fontWeight = FontWeight.Bold)
                ParagraphFormat.Subheading -> type.titleMedium.copy(fontWeight = FontWeight.SemiBold)
                else -> type.bodyLarge
            })
            Text(style.label, style = type.labelLarge)
        }
    }
}

/**
 * Collects a folder path and keeps the action reachable when the keyboard is open.
 * @param current Current draft folder.
 * @param dismiss Closes the picker.
 * @param apply Applies the entered path to the draft.
 */
@Composable
internal fun NoteFolderSheet(current: String, dismiss: () -> Unit, apply: (String) -> Unit) {
    val folder = rememberTextFieldState(current)
    NoteSheet(
        "Move to folder", dismiss = dismiss,
        footer = {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically) {
                TextButton({ folder.setTextAndPlaceCursorAtEnd("") }) { Text("Project root") }
                Button({ apply(folder.text.toString()) }) { Text("Apply") }
            }
        },
    ) {
        OutlinedTextField(
            state = folder,
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Folder path") },
            placeholder = { Text("Project root") },
            supportingText = { Text("Use / between nested folders.") },
            lineLimits = TextFieldLineLimits.SingleLine,
        )
    }
}

/**
 * Confirms leaving a dirty document in a rounded, themed two-action dialog.
 * @param existing Whether a saved version exists.
 * @param dismiss Keeps the editor and its current unsaved changes.
 * @param discard Discards the unsaved draft.
 */
@Composable
internal fun NoteDiscardPopup(existing: Boolean, dismiss: () -> Unit, discard: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Dialog(onDismissRequest = dismiss) {
        Surface(shape = MaterialTheme.shapes.extraLarge, color = colors.surfaceContainerHigh,
            modifier = Modifier.semantics { paneTitle = "Discard unsaved changes?" }) {
            Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Surface(shape = MaterialTheme.shapes.medium, color = colors.errorContainer, contentColor = colors.onErrorContainer) {
                    Box(Modifier.size(42.dp), contentAlignment = Alignment.Center) { TldrIcon(AppIcon.Notes) }
                }
                Text("Discard unsaved changes?", Modifier.headingLabel(), style = MaterialTheme.typography.titleLarge)
                Text(if (existing) "Your saved note will stay as it is." else "The text in this draft will be lost.",
                    color = colors.onSurfaceVariant)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                    TextButton(dismiss) { Text("Keep editing") }
                    Button(discard, colors = ButtonDefaults.buttonColors(containerColor = colors.error, contentColor = colors.onError)) {
                        Text("Discard")
                    }
                }
            }
        }
    }
}
