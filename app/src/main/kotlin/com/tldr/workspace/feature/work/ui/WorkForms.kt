package com.tldr.workspace.feature.work.ui

import android.app.DatePickerDialog
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tldr.workspace.core.design.AppIcon
import com.tldr.workspace.core.design.RejectionFeedback
import com.tldr.workspace.core.design.TldrIcon
import com.tldr.workspace.feature.work.data.Sprint
import com.tldr.workspace.feature.work.data.WorkItem
import com.tldr.workspace.feature.work.data.WorkType
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

internal enum class BugSeverity { Critical, High, Medium, Low }

internal data class BugReportDraft(
    val title: String = "",
    val severity: BugSeverity = BugSeverity.Medium,
    val steps: String = "",
    val expected: String = "",
    val actual: String = "",
    val deviceDetails: String = "",
    val attachmentName: String? = null,
) {
    /**
     * Formats the report for workspace records and older clients.
     * @return A readable summary with all populated report fields.
     */
    fun description(): String = buildList {
        add("Severity: ${severity.name}")
        if (steps.isNotBlank()) add("Steps to reproduce\n${steps.trim()}")
        if (expected.isNotBlank()) add("Expected behavior\n${expected.trim()}")
        if (actual.isNotBlank()) add("Actual behavior\n${actual.trim()}")
        if (deviceDetails.isNotBlank()) add("Device information\n${deviceDetails.trim()}")
        if (attachmentName != null) add("Attachment: $attachmentName")
    }.joinToString("\n\n")
}

/**
 * Shows an accessible menu anchored to a labeled button.
 * @param title Visible button label.
 * @param choices Menu choice labels.
 * @param enabled Whether the menu can open.
 * @param modifier Layout applied to the anchor container.
 * @param select Receives the chosen index.
 */
@Composable
internal fun BoardMenu(
    title: String,
    choices: List<String>,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    select: (Int) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Box(modifier) {
        OutlinedButton(onClick = { expanded = true }, enabled = enabled) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(title, modifier = Modifier.weight(1f, fill = false), maxLines = 2, overflow = TextOverflow.Ellipsis)
                TldrIcon(AppIcon.Switch)
            }
        }
        DropdownMenu(expanded = expanded && enabled, onDismissRequest = { expanded = false }) {
            choices.forEachIndexed { index, choice ->
                DropdownMenuItem(text = { Text(choice) }, onClick = { expanded = false; select(index) })
            }
        }
    }
}

/**
 * Collects a task title, optional description, and an initial estimate for new tasks.
 * @param existing Existing task when editing.
 * @param saving Whether a workspace write is pending.
 * @param close Dismisses the form.
 * @param submit Receives the title, description, and optional initial story points.
 */
@Composable
internal fun TaskDialog(
    existing: WorkItem?, saving: Boolean, close: () -> Unit, type: WorkType = WorkType.Task,
    submit: (String, String, Int?) -> Unit,
) {
    val title = rememberTextFieldState(existing?.title.orEmpty())
    val details = rememberTextFieldState(existing?.description.orEmpty())
    val estimate = rememberTextFieldState()
    val points = estimate.estimate()
    var rejected by remember { mutableIntStateOf(0) }
    val missingTitle = rejected > 0 && title.text.isBlank()
    AlertDialog(
        onDismissRequest = { if (!saving) close() },
        title = { Text(if (existing == null) "New ${type.name.lowercase()}" else "Edit ${existing.type.name.lowercase()}") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                BoardField("Title", title, saving, singleLine = true, isError = missingTitle)
                if (missingTitle) RejectionFeedback("Enter an issue title.", rejected)
                BoardField("Description", details, saving)
                if (existing == null) StoryPointsField(estimate, !saving)
            }
        },
        confirmButton = {
            TextButton(enabled = !saving && (estimate.text.isBlank() || points != null), onClick = {
                if (title.text.isBlank()) rejected++
                else submit(title.text.trim().toString(), details.text.toString(), points)
            }) {
                Text(if (existing == null) "Create ${type.name.lowercase()}" else "Save changes")
            }
        },
        dismissButton = { TextButton(onClick = close, enabled = !saving) { Text("Cancel") } },
    )
}

/**
 * Prompts for structured bug details and supports prefilled Android share content.
 * @param initial Prefilled report fields and attachment metadata.
 * @param saving Whether report submission is running.
 * @param dismiss Cancels the report.
 * @param submit Receives the completed report.
 */
@Composable
internal fun BugReportDialog(
    initial: BugReportDraft,
    saving: Boolean,
    dismiss: () -> Unit,
    submit: (BugReportDraft) -> Unit,
) {
    val title = rememberTextFieldState(initial.title)
    val steps = rememberTextFieldState(initial.steps)
    val expected = rememberTextFieldState(initial.expected)
    val actual = rememberTextFieldState(initial.actual)
    var severityName by rememberSaveable(initial.severity) { mutableStateOf(initial.severity.name) }
    val severity = BugSeverity.valueOf(severityName)
    var rejected by remember { mutableIntStateOf(0) }
    val missingTitle = rejected > 0 && title.text.isBlank()

    AlertDialog(
        onDismissRequest = { if (!saving) dismiss() },
        title = { Text("Report a bug") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                BoardField("Title", title, saving, singleLine = true, isError = missingTitle)
                if (missingTitle) RejectionFeedback("Enter a bug title.", rejected)
                BoardMenu("Severity: ${severity.name}", BugSeverity.entries.map { it.name }, !saving) {
                    severityName = BugSeverity.entries[it].name
                }
                BoardField("Steps to reproduce", steps, saving)
                BoardField("Expected behavior", expected, saving)
                BoardField("Actual behavior", actual, saving)
                if (initial.attachmentName != null || initial.deviceDetails.isNotBlank()) {
                    Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainer) {
                        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            if (initial.attachmentName != null) Text("Attachment: ${initial.attachmentName}")
                            if (initial.deviceDetails.isNotBlank()) Text(initial.deviceDetails, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = !saving, onClick = {
                if (title.text.isBlank()) rejected++
                else submit(initial.copy(title = title.text.trim().toString(), severity = severity,
                    steps = steps.text.toString(), expected = expected.text.toString(), actual = actual.text.toString()))
            }) { Text("Save bug") }
        },
        dismissButton = { TextButton(onClick = dismiss, enabled = !saving) { Text("Cancel") } },
    )
}

/**
 * Collects a sprint name and validates its dates.
 * @param saving Whether sprint creation is pending.
 * @param close Dismisses the form.
 * @param submit Receives the title, start date, and end date.
 */
@Composable
internal fun SprintDialog(saving: Boolean, close: () -> Unit, submit: (String, LocalDate, LocalDate) -> Unit) {
    val title = rememberTextFieldState()
    val today = LocalDate.now()
    var startDay by rememberSaveable { mutableLongStateOf(today.toEpochDay()) }
    var endDay by rememberSaveable { mutableLongStateOf(today.plusDays(14).toEpochDay()) }
    val durationValid = endDay - startDay in 1L..366L
    var rejected by remember { mutableIntStateOf(0) }
    val error = when {
        title.text.isBlank() -> "Enter a sprint name."
        !durationValid -> "Choose an end date 1 to 366 days after the start."
        else -> null
    }

    AlertDialog(
        onDismissRequest = { if (!saving) close() },
        title = { Text("New sprint") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                BoardField("Sprint name", title, saving, singleLine = true, isError = rejected > 0 && title.text.isBlank())
                NativeDateButton("Starts", LocalDate.ofEpochDay(startDay), !saving) { startDay = it.toEpochDay() }
                NativeDateButton("Ends", LocalDate.ofEpochDay(endDay), !saving) { endDay = it.toEpochDay() }
                if (rejected > 0 && error != null) RejectionFeedback(error, rejected)
                else if (!durationValid) Text("Choose an end date 1 to 366 days after the start.",
                    color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            TextButton(enabled = !saving, onClick = {
                if (error != null) rejected++
                else submit(title.text.trim().toString(), LocalDate.ofEpochDay(startDay), LocalDate.ofEpochDay(endDay))
            }) { Text("Create sprint") }
        },
        dismissButton = { TextButton(onClick = close, enabled = !saving) { Text("Cancel") } },
    )
}

/**
 * Displays a date and uses Android's date picker to change it.
 * @param label Date field label.
 * @param date Currently selected date.
 * @param enabled Whether the picker can be opened.
 * @param showDate Whether to display the initial date.
 * @param select Receives the confirmed date.
 */
@Composable
internal fun NativeDateButton(label: String, date: LocalDate, enabled: Boolean, showDate: Boolean = true, select: (LocalDate) -> Unit) {
    val context = LocalContext.current
    var activeDialog by remember(context) { mutableStateOf<DatePickerDialog?>(null) }
    DisposableEffect(context) {
        onDispose { activeDialog?.dismiss() }
    }
    OutlinedButton(modifier = Modifier.fillMaxWidth(), enabled = enabled, onClick = {
        val picker = DatePickerDialog(context, { _, year, month, day -> select(LocalDate.of(year, month + 1, day)) },
            date.year, date.monthValue - 1, date.dayOfMonth)
        picker.setOnDismissListener { activeDialog = null }
        activeDialog = picker
        picker.show()
    }) { Text(if (showDate) "$label · ${date.displayDate()}" else "Set ${label.lowercase()}") }
}

/**
 * Displays a state-based text input for work forms.
 * @param label Field label shown to the user.
 * @param state Current text and selection.
 * @param saving Whether the field is disabled during a save.
 * @param singleLine Whether the entry accepts only one line.
 * @param isError Whether a rejected submission marked the field invalid.
 */
@Composable
internal fun BoardField(label: String, state: TextFieldState, saving: Boolean, singleLine: Boolean = false, isError: Boolean = false) {
    OutlinedTextField(
        state = state,
        enabled = !saving,
        isError = isError,
        label = { Text(label) },
        modifier = Modifier.fillMaxWidth(),
        lineLimits = if (singleLine) TextFieldLineLimits.SingleLine else TextFieldLineLimits.MultiLine(2, 4),
    )
}

/**
 * Formats a calendar date using the current locale.
 * @return A localized calendar date.
 */
internal fun LocalDate.displayDate(): String = format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))
