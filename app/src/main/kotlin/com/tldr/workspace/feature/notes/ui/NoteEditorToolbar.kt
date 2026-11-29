package com.tldr.workspace.feature.notes.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tldr.workspace.core.design.AppIcon
import com.tldr.workspace.core.design.TldrIcon
import com.tldr.workspace.core.design.accessibleLabel
import com.tldr.workspace.core.design.headingLabel
import com.tldr.workspace.feature.notes.markdown.InlineFormat
import com.tldr.workspace.feature.notes.markdown.ParagraphFormat

/**
 * Keeps note-level actions directly available and gives Save its own primary control.
 * @param enabled Whether the note is ready for edits.
 * @param canSave Whether the draft has changes to write.
 * @param move Opens the note's folder picker.
 * @param dictate Starts the device's speech input.
 * @param save Saves the current draft.
 */
@Composable
internal fun NoteDocumentActions(enabled: Boolean, canSave: Boolean, move: () -> Unit, dictate: () -> Unit, save: () -> Unit) {
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Row(
            Modifier.widthIn(max = 760.dp).fillMaxWidth().padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedButton(move, enabled = enabled, contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)) {
                Text("Move to folder", maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            TextButton(dictate, enabled = enabled, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)) {
                Text("Dictate", maxLines = 1)
            }
            Box(Modifier.weight(1f))
            Button(save, enabled = canSave, contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)) {
                Text("Save", maxLines = 1)
            }
        }
    }
}

/**
 * Exposes the note's paragraph style and the most common character and list actions.
 * @param active Inline styles currently applied to the selection.
 * @param paragraph Style of the current paragraph.
 * @param enabled Whether formatting controls may edit the document.
 * @param changeInline Toggles a character style.
 * @param openStyles Opens the paragraph style sheet.
 * @param toggleChecklist Toggles checklist formatting on the selected paragraphs.
 */
@Composable
internal fun NoteFormattingToolbar(
    active: Set<InlineFormat>,
    paragraph: ParagraphFormat,
    enabled: Boolean,
    changeInline: (InlineFormat) -> Unit,
    openStyles: () -> Unit,
    toggleChecklist: () -> Unit,
) {
    Box(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp), contentAlignment = Alignment.Center) {
        Surface(Modifier.widthIn(max = 760.dp).fillMaxWidth(), shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surfaceContainer) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp)) {
                Row(
                    Modifier.fillMaxWidth().padding(start = 6.dp, end = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text("Text formatting", Modifier.weight(1f).headingLabel(), style = MaterialTheme.typography.titleSmall)
                    FilledTonalButton(openStyles, Modifier.weight(1f, fill = false)
                        .accessibleLabel("Paragraph style, ${paragraph.label}"), enabled = enabled) {
                        Text(paragraph.label, Modifier.weight(1f, fill = false), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        TldrIcon(AppIcon.Switch, Modifier.size(16.dp))
                    }
                }
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.Center) {
                    InlineControl(InlineFormat.Bold, "Bold", active, enabled, changeInline)
                    InlineControl(InlineFormat.Italic, "Italic", active, enabled, changeInline)
                    InlineControl(InlineFormat.Underline, "Underline", active, enabled, changeInline)
                    InlineControl(InlineFormat.Strike, "Strikethrough", active, enabled, changeInline)
                    InlineControl(InlineFormat.Code, "Inline code", active, enabled, changeInline)
                    FormatControl("Checklist", paragraph == ParagraphFormat.Checklist, enabled, toggleChecklist) {
                        FormatSymbol(checklist = true)
                    }
                }
            }
        }
    }
}

/**
 * Shows an inline style button with an appropriate typographic symbol.
 * @param format Style tied to the button.
 * @param label Accessible action name.
 * @param active Styles currently applied to the selection.
 * @param enabled Whether the control can be pressed.
 * @param change Toggles the selected style.
 */
@Composable
private fun InlineControl(
    format: InlineFormat, label: String, active: Set<InlineFormat>, enabled: Boolean, change: (InlineFormat) -> Unit,
) {
    FormatControl(label, format in active, enabled, { change(format) }) {
        val style = MaterialTheme.typography.titleMedium
        when (format) {
            InlineFormat.Bold -> Text("B", style = style, fontWeight = FontWeight.Bold)
            InlineFormat.Italic -> Text("I", style = style, fontStyle = FontStyle.Italic)
            InlineFormat.Underline -> Text("U", style = style, textDecoration = TextDecoration.Underline)
            InlineFormat.Strike -> Text("S", style = style, textDecoration = TextDecoration.LineThrough)
            InlineFormat.Code -> FormatSymbol(checklist = false)
        }
    }
}

/**
 * Presents a trackable formatting toggle with an accessible name and a 48 dp target.
 * @param label Accessible action name.
 * @param checked Whether the current selection carries this style.
 * @param enabled Whether the control can be edited.
 * @param toggle Changes the style.
 * @param glyph Decorative symbol shown inside the button.
 */
@Composable
private fun FormatControl(label: String, checked: Boolean, enabled: Boolean, toggle: () -> Unit, glyph: @Composable () -> Unit) {
    val colors = MaterialTheme.colorScheme
    IconToggleButton(
        checked = checked,
        onCheckedChange = { toggle() },
        modifier = Modifier.size(48.dp).accessibleLabel(label),
        enabled = enabled,
        colors = IconButtonDefaults.iconToggleButtonColors(
            checkedContainerColor = colors.primaryContainer, checkedContentColor = colors.onPrimaryContainer,
        ),
    ) {
        Box(Modifier.clearAndSetSemantics {}, contentAlignment = Alignment.Center) { glyph() }
    }
}

/**
 * Draws the familiar checklist or code symbol inside a formatting control.
 * @param checklist Whether to draw a checklist instead of code brackets.
 */
@Composable
private fun FormatSymbol(checklist: Boolean) {
    val color = LocalContentColor.current
    Canvas(Modifier.size(20.dp)) {
        val unit = size.width / 20f
        val stroke = 1.55f * unit
        val line: (Float, Float, Float, Float) -> Unit = { x, y, endX, endY ->
            drawLine(color, Offset(x * unit, y * unit), Offset(endX * unit, endY * unit), stroke, StrokeCap.Round)
        }
        if (checklist) {
            drawRect(color, Offset(2f * unit, 5f * unit), Size(8f * unit, 9f * unit), style = Stroke(stroke))
            line(3.6f, 9.5f, 5.5f, 11.2f)
            line(5.5f, 11.2f, 8.3f, 8f)
            line(13f, 8f, 18f, 8f)
            line(13f, 12f, 18f, 12f)
        } else {
            line(6f, 5f, 2f, 10f)
            line(2f, 10f, 6f, 15f)
            line(14f, 5f, 18f, 10f)
            line(18f, 10f, 14f, 15f)
            line(11.4f, 4f, 8.6f, 16f)
        }
    }
}
