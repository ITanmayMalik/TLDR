package com.tldr.workspace.feature.work.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.tldr.workspace.core.design.AppIcon
import com.tldr.workspace.core.design.ItemAction
import com.tldr.workspace.core.design.ItemActionsSheet
import com.tldr.workspace.core.design.TldrIcon
import com.tldr.workspace.core.design.headingLabel
import com.tldr.workspace.feature.work.data.Burndown
import com.tldr.workspace.feature.work.data.BurndownExportFormat
import com.tldr.workspace.feature.work.data.BurndownPoint
import com.tldr.workspace.feature.work.data.StoryPointTotals
import com.tldr.workspace.feature.work.data.burndownAxisScale
import com.tldr.workspace.feature.work.data.burndownExportFileName
import com.tldr.workspace.feature.work.data.burndownSummaryText
import java.time.LocalDate
import java.time.temporal.ChronoUnit.DAYS
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Displays sprint scope, actual work remaining, and the ideal trend, with PDF/PNG export options.
 * @param data Ideal baseline and dated sprint history.
 * @param totals Completed and incomplete estimates for the current sprint scope.
 * @param sprintTitle Display title used for exported files and document headers.
 * @param projectTitle Optional project name rendered in exported reports.
 */
@Composable
internal fun SprintBurndown(
    data: Burndown,
    totals: StoryPointTotals,
    sprintTitle: String = "Sprint",
    projectTitle: String? = null,
) {
    val colors = MaterialTheme.colorScheme
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val latest = data.points.lastOrNull()
    val baseline = data.baseline
    val ideal = baseline?.takeIf { it.remaining > 0 && it.day < data.end }
    val canExport = latest != null || ideal != null
    var showExportMenu by remember { mutableStateOf(false) }
    var exporting by remember { mutableStateOf(false) }
    var exportNotice by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(exportNotice) {
        if (exportNotice != null) {
            delay(4_000L)
            exportNotice = null
        }
    }

    val report = remember(projectTitle, sprintTitle, data, totals) {
        BurndownExportReport(projectTitle, sprintTitle, data, totals)
    }
    val runSave: (android.net.Uri?, BurndownExportFormat) -> Unit = { uri, format ->
        if (uri != null && !exporting) {
            exporting = true
            exportNotice = null
            scope.launch {
                try {
                    saveBurndownExport(context, uri, report, format)
                    exportNotice = "Saved burndown ${format.label}."
                } catch (error: Exception) {
                    if (error is CancellationException) throw error
                    exportNotice = "Could not save burndown ${format.label}."
                } finally {
                    exporting = false
                }
            }
        }
    }
    val savePdf = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(BurndownExportFormat.Pdf.mimeType),
    ) { uri -> runSave(uri, BurndownExportFormat.Pdf) }
    val savePng = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(BurndownExportFormat.Png.mimeType),
    ) { uri -> runSave(uri, BurndownExportFormat.Png) }

    val runShare: (BurndownExportFormat) -> Unit = { format ->
        if (!exporting) {
            exporting = true
            exportNotice = null
            scope.launch {
                try {
                    shareBurndownExport(context, report, format)
                } catch (error: Exception) {
                    if (error is CancellationException) throw error
                    exportNotice = "Could not share burndown ${format.label}."
                } finally {
                    exporting = false
                }
            }
        }
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = colors.surfaceContainer,
        shape = MaterialTheme.shapes.large,
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Sprint burndown",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f).headingLabel(),
                )
                if (canExport) {
                    FilledTonalButton(
                        enabled = !exporting,
                        onClick = { showExportMenu = true },
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        TldrIcon(AppIcon.Share)
                        Text(
                            text = if (exporting) "Exporting…" else "Export",
                            modifier = Modifier.padding(start = 6.dp),
                        )
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                listOf("Completed" to totals.completed, "Remaining" to totals.remaining, "Total" to totals.total).forEach { (label, points) ->
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(label, style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                        Text("$points pt", style = MaterialTheme.typography.titleLarge)
                    }
                }
            }
            Text(
                text = burndownSummaryText(data),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant,
            )
            if (baseline != null && baseline.day > data.start) {
                Text("Tracking began ${baseline.day.displayDate()}.",
                    style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
            if (totals.unestimated > 0) {
                val issues = if (totals.unestimated == 1) "issue" else "issues"
                Text("${totals.unestimated} $issues without estimates · Add story points to include this work.",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant)
            }
            if (canExport) {
                BurndownPlot(data, ideal)
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (latest != null) TrendLegend("Remaining story points through ${latest.day.displayDate()}", colors.primary)
                    if (ideal != null) TrendLegend("Ideal burndown", colors.outline, dashed = true)
                }
            }
            exportNotice?.let { notice ->
                Text(notice, style = MaterialTheme.typography.bodySmall, color = colors.primary)
            }
        }
    }

    if (showExportMenu) {
        ItemActionsSheet(
            title = "Export burndown chart",
            actions = listOf(
                ItemAction("Save as PDF", AppIcon.Import) {
                    savePdf.launch(burndownExportFileName(sprintTitle, BurndownExportFormat.Pdf))
                },
                ItemAction("Save as PNG", AppIcon.Import) {
                    savePng.launch(burndownExportFileName(sprintTitle, BurndownExportFormat.Png))
                },
                ItemAction("Share as PDF", AppIcon.Share) { runShare(BurndownExportFormat.Pdf) },
                ItemAction("Share as PNG", AppIcon.Share) { runShare(BurndownExportFormat.Png) },
            ),
            dismiss = { showExportMenu = false },
        )
    }
}

/**
 * Plots the full sprint date range with actual data beginning at its first known day.
 * @param data Sprint dates and observed remaining story points.
 * @param ideal Baseline for the guideline, when there is positive work and time left.
 */
@Composable
private fun BurndownPlot(data: Burndown, ideal: BurndownPoint?) {
    val colors = MaterialTheme.colorScheme
    val style = MaterialTheme.typography.labelSmall
    val labelHeight = with(LocalDensity.current) { style.lineHeight.toDp() }
    val chartHeight = maxOf(156.dp, labelHeight * 6)
    val scale = burndownAxisScale(data.maximum)
    val intervals = scale.intervals
    val step = scale.step
    val maximum = scale.maximum
    val span = DAYS.between(data.start, data.end).coerceAtLeast(1).toFloat()

    Text("Story points", style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(
            Modifier.height(chartHeight).widthIn(min = 28.dp).clearAndSetSemantics {},
            verticalArrangement = Arrangement.SpaceBetween,
            horizontalAlignment = Alignment.End,
        ) {
            for (tick in intervals downTo 0) Text((step * tick).toString(), style = style)
        }
        Column(Modifier.weight(1f)) {
            Canvas(Modifier.fillMaxWidth().height(chartHeight).padding(horizontal = 3.dp, vertical = labelHeight / 2)) {
                val x = { day: LocalDate -> size.width * (DAYS.between(data.start, day) / span) }
                val y = { count: Int -> size.height * (1f - count.toFloat() / maximum) }
                val dash = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx()))
                for (tick in 0..intervals) {
                    val gridY = size.height * tick / intervals
                    drawLine(colors.outlineVariant, Offset(0f, gridY), Offset(size.width, gridY), strokeWidth = 1.dp.toPx())
                }
                if (ideal != null) {
                    drawLine(colors.outline, Offset(x(ideal.day), y(ideal.remaining)), Offset(size.width, size.height),
                        strokeWidth = 1.5.dp.toPx(), pathEffect = dash)
                }
                var previous: Offset? = null
                for (entry in data.points) {
                    val point = Offset(x(entry.day), y(entry.remaining))
                    previous?.let { last ->
                        drawLine(colors.primary, last, point, strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
                    }
                    previous = point
                }
                previous?.let { drawCircle(colors.primary, 3.dp.toPx(), it) }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(data.start.displayDate(), Modifier.weight(1f), style = style)
                Text(data.end.displayDate(), Modifier.weight(1f), style = style, textAlign = TextAlign.End)
            }
        }
    }
}

/**
 * Identifies a trend with a line sample and text that screen readers can read.
 * @param label Name or date range of the trend.
 * @param color Line color used in the plot.
 * @param dashed Whether the sample displays a dashed line.
 */
@Composable
private fun TrendLegend(label: String, color: Color, dashed: Boolean = false) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Canvas(Modifier.size(width = 22.dp, height = 10.dp)) {
            val dash = if (dashed) PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx())) else null
            drawLine(color, Offset(0f, center.y), Offset(size.width, center.y),
                strokeWidth = 2.dp.toPx(), pathEffect = dash)
        }
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
