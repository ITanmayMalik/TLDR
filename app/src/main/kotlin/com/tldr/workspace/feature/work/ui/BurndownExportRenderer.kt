package com.tldr.workspace.feature.work.ui

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.text.TextPaint
import android.text.TextUtils
import androidx.core.content.FileProvider
import androidx.core.graphics.createBitmap
import com.tldr.workspace.feature.work.data.Burndown
import com.tldr.workspace.feature.work.data.BurndownExportFormat
import com.tldr.workspace.feature.work.data.BurndownPoint
import com.tldr.workspace.feature.work.data.StoryPointTotals
import com.tldr.workspace.feature.work.data.burndownAxisScale
import com.tldr.workspace.feature.work.data.burndownExportFileName
import com.tldr.workspace.feature.work.data.burndownSummaryText
import java.io.File
import java.io.OutputStream
import java.time.LocalDate
import java.time.temporal.ChronoUnit.DAYS
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

private const val PDF_WIDTH = 792
private const val PDF_HEIGHT = 612
private const val PNG_WIDTH = 1584
private const val PNG_HEIGHT = 1224
private const val EXPORT_CACHE_LIFETIME_MS = 24 * 60 * 60 * 1000L

private const val COLOR_PDF_BG = 0xFFFFFFFF.toInt()
private const val COLOR_PNG_BG = 0xFFFAF9F2.toInt()
private const val COLOR_STAT_FILL = 0xFFF4F4EC.toInt()
private const val COLOR_STAT_BORDER = 0xFFE0E2D6.toInt()
private const val COLOR_INK = 0xFF202319.toInt()
private const val COLOR_MUTED = 0xFF45493D.toInt()
private const val COLOR_PRIMARY = 0xFF425B14.toInt()
private const val COLOR_IDEAL = 0xFF73786A.toInt()
private const val COLOR_GRID = 0xFFD6D9CC.toInt()
private const val COLOR_DIVIDER = 0xFFC5C8B9.toInt()

internal data class BurndownExportReport(
    val projectTitle: String?,
    val sprintTitle: String,
    val data: Burndown,
    val totals: StoryPointTotals,
    val exportedOn: LocalDate = LocalDate.now(),
)

/**
 * Writes the burndown report to [output] in the requested [format].
 * @param output Destination stream (not closed by this function).
 * @param report Sprint burndown metrics and labels.
 * @param format Target PNG image or PDF document format.
 */
internal fun writeBurndownExport(output: OutputStream, report: BurndownExportReport, format: BurndownExportFormat) {
    when (format) {
        BurndownExportFormat.Pdf -> {
            val document = PdfDocument()
            try {
                val pageInfo = PdfDocument.PageInfo.Builder(PDF_WIDTH, PDF_HEIGHT, 1).create()
                val page = document.startPage(pageInfo)
                drawBurndownReport(page.canvas, PDF_WIDTH.toFloat(), PDF_HEIGHT.toFloat(), report, isPdf = true)
                document.finishPage(page)
                document.writeTo(output)
            } finally {
                document.close()
            }
        }
        BurndownExportFormat.Png -> {
            val bitmap = createBitmap(PNG_WIDTH, PNG_HEIGHT)
            try {
                drawBurndownReport(Canvas(bitmap), PNG_WIDTH.toFloat(), PNG_HEIGHT.toFloat(), report, isPdf = false)
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)) { "Could not encode PNG image." }
            } finally {
                bitmap.recycle()
            }
        }
    }
}

/**
 * Renders the burndown header, KPI summary cards, linear burndown chart, legend, and footer onto [canvas].
 */
private fun drawBurndownReport(
    canvas: Canvas,
    width: Float,
    height: Float,
    report: BurndownExportReport,
    isPdf: Boolean,
) {
    val scale = minOf(width / PDF_WIDTH, height / PDF_HEIGHT)
    fun s(dp: Float): Float = dp * scale

    canvas.drawColor(if (isPdf) COLOR_PDF_BG else COLOR_PNG_BG)

    val margin = s(40f)
    val contentLeft = margin
    val contentRight = width - margin
    val contentWidth = contentRight - contentLeft

    val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = COLOR_INK
        textSize = s(22f)
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    val subtitlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = COLOR_MUTED
        textSize = s(12f)
    }
    val dateRangeText = "${report.data.start.displayDate()} – ${report.data.end.displayDate()}"
    val dateRangeWidth = subtitlePaint.measureText(dateRangeText)

    var cursorY = margin
    val projectLabel = report.projectTitle?.trim()?.takeIf { it.isNotEmpty() }
    if (projectLabel != null) {
        val clippedProject = TextUtils.ellipsize(projectLabel, subtitlePaint, contentWidth - dateRangeWidth - s(16f), TextUtils.TruncateAt.END).toString()
        canvas.drawText(clippedProject, contentLeft, cursorY - subtitlePaint.ascent(), subtitlePaint)
        cursorY += s(18f)
    }

    val titleMaxWidth = (contentWidth - dateRangeWidth - s(16f)).coerceAtLeast(s(120f))
    val clippedSprintTitle = TextUtils.ellipsize("${report.sprintTitle} · Sprint burndown", titlePaint, titleMaxWidth, TextUtils.TruncateAt.END).toString()
    val titleBaseline = cursorY - titlePaint.ascent()
    canvas.drawText(clippedSprintTitle, contentLeft, titleBaseline, titlePaint)
    subtitlePaint.textAlign = Paint.Align.RIGHT
    canvas.drawText(dateRangeText, contentRight, titleBaseline, subtitlePaint)
    subtitlePaint.textAlign = Paint.Align.LEFT
    cursorY = titleBaseline + titlePaint.descent() + s(12f)

    val dividerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = COLOR_DIVIDER
        strokeWidth = s(1f)
    }
    canvas.drawLine(contentLeft, cursorY, contentRight, cursorY, dividerPaint)
    cursorY += s(16f)

    // KPI cards row
    val cardGap = s(12f)
    val cardWidth = (contentWidth - cardGap * 2) / 3f
    val cardHeight = s(64f)
    val cardBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = COLOR_STAT_FILL }
    val cardBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = COLOR_STAT_BORDER
        style = Paint.Style.STROKE
        strokeWidth = s(1f)
    }
    val statLabelPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = COLOR_MUTED
        textSize = s(11f)
    }
    val statValuePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = COLOR_INK
        textSize = s(20f)
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    val stats = listOf(
        "Completed" to report.totals.completed,
        "Remaining" to report.totals.remaining,
        "Total" to report.totals.total,
    )
    stats.forEachIndexed { index, (label, points) ->
        val left = contentLeft + index * (cardWidth + cardGap)
        val rect = RectF(left, cursorY, left + cardWidth, cursorY + cardHeight)
        val radius = s(10f)
        canvas.drawRoundRect(rect, radius, radius, cardBgPaint)
        canvas.drawRoundRect(rect, radius, radius, cardBorderPaint)
        canvas.drawText(label, left + s(14f), cursorY + s(14f) - statLabelPaint.ascent(), statLabelPaint)
        canvas.drawText("$points pt", left + s(14f), cursorY + s(32f) - statValuePaint.ascent(), statValuePaint)
    }
    cursorY += cardHeight + s(14f)

    // Summary & supplemental notes
    val summaryPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = COLOR_MUTED
        textSize = s(12.5f)
    }
    val smallNotePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = COLOR_MUTED
        textSize = s(10.5f)
    }
    val summaryLine = burndownSummaryText(report.data)
    canvas.drawText(summaryLine, contentLeft, cursorY - summaryPaint.ascent(), summaryPaint)
    cursorY += s(18f)

    val baseline = report.data.baseline
    if (baseline != null && baseline.day > report.data.start) {
        canvas.drawText("Tracking began ${baseline.day.displayDate()}.", contentLeft, cursorY - smallNotePaint.ascent(), smallNotePaint)
        cursorY += s(15f)
    }
    if (report.totals.unestimated > 0) {
        val issues = if (report.totals.unestimated == 1) "issue" else "issues"
        canvas.drawText(
            "${report.totals.unestimated} $issues without estimates · Add story points to include this work.",
            contentLeft,
            cursorY - smallNotePaint.ascent(),
            smallNotePaint,
        )
        cursorY += s(15f)
    }
    cursorY += s(10f)

    // Chart area
    val axisTitlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = COLOR_MUTED
        textSize = s(11f)
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    canvas.drawText("Story points", contentLeft, cursorY - axisTitlePaint.ascent(), axisTitlePaint)
    cursorY += s(18f)

    val footerY = height - margin
    val legendHeight = s(22f)
    val xLabelsHeight = s(22f)
    val plotTop = cursorY + s(6f)
    val plotBottom = (footerY - legendHeight - xLabelsHeight - s(16f)).coerceAtLeast(plotTop + s(120f))
    val plotHeight = plotBottom - plotTop

    val scaleInfo = burndownAxisScale(report.data.maximum)
    val tickPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = COLOR_MUTED
        textSize = s(10.5f)
        textAlign = Paint.Align.RIGHT
    }
    val maxTickWidth = tickPaint.measureText(scaleInfo.maximum.toString()).coerceAtLeast(s(28f))
    val plotLeft = contentLeft + maxTickWidth + s(12f)
    val plotRight = contentRight - s(6f)
    val plotWidth = (plotRight - plotLeft).coerceAtLeast(s(120f))

    val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = COLOR_GRID
        strokeWidth = s(1f)
    }
    val tickTextVerticalOffset = (tickPaint.ascent() + tickPaint.descent()) / 2f
    for (tick in 0..scaleInfo.intervals) {
        val fraction = tick.toFloat() / scaleInfo.intervals
        val y = plotTop + plotHeight * fraction
        canvas.drawLine(plotLeft, y, plotRight, y, gridPaint)
        val tickValue = scaleInfo.step * (scaleInfo.intervals - tick)
        canvas.drawText(tickValue.toString(), plotLeft - s(8f), y - tickTextVerticalOffset, tickPaint)
    }

    val span = DAYS.between(report.data.start, report.data.end).coerceAtLeast(1).toFloat()
    fun xOf(day: LocalDate): Float = plotLeft + plotWidth * (DAYS.between(report.data.start, day) / span)
    fun yOf(count: Int): Float = plotTop + plotHeight * (1f - count.toFloat() / scaleInfo.maximum)

    val ideal = baseline?.takeIf { it.remaining > 0 && it.day < report.data.end }
    if (ideal != null) {
        val idealPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_IDEAL
            style = Paint.Style.STROKE
            strokeWidth = s(2f)
            pathEffect = DashPathEffect(floatArrayOf(s(6f), s(5f)), 0f)
        }
        canvas.drawLine(xOf(ideal.day), yOf(ideal.remaining), plotRight, plotBottom, idealPaint)
    }

    val latest: BurndownPoint? = report.data.points.lastOrNull()
    if (report.data.points.isNotEmpty()) {
        val linePath = Path()
        var previousX = 0f
        var previousY = 0f
        report.data.points.forEachIndexed { index, entry ->
            val px = xOf(entry.day)
            val py = yOf(entry.remaining)
            if (index == 0) {
                linePath.moveTo(px, py)
            } else {
                linePath.lineTo(px, py)
            }
            previousX = px
            previousY = py
        }
        val actualPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_PRIMARY
            style = Paint.Style.STROKE
            strokeWidth = s(2.5f)
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        canvas.drawPath(linePath, actualPaint)
        val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_PRIMARY
            style = Paint.Style.FILL
        }
        canvas.drawCircle(previousX, previousY, s(4f), dotPaint)
    }

    // X-axis date labels (start, midpoint, end)
    val xLabelY = plotBottom + s(16f)
    val xAxisPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = COLOR_MUTED
        textSize = s(10.5f)
    }
    xAxisPaint.textAlign = Paint.Align.LEFT
    canvas.drawText(report.data.start.displayDate(), plotLeft, xLabelY, xAxisPaint)
    if (DAYS.between(report.data.start, report.data.end) >= 2) {
        val midDate = report.data.start.plusDays(DAYS.between(report.data.start, report.data.end) / 2)
        xAxisPaint.textAlign = Paint.Align.CENTER
        canvas.drawText(midDate.displayDate(), (plotLeft + plotRight) / 2f, xLabelY, xAxisPaint)
    }
    xAxisPaint.textAlign = Paint.Align.RIGHT
    canvas.drawText(report.data.end.displayDate(), plotRight, xLabelY, xAxisPaint)

    // Legend row
    val legendY = plotBottom + xLabelsHeight + s(14f)
    var legendX = contentLeft
    val legendTextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = COLOR_MUTED
        textSize = s(11f)
    }
    val sampleWidth = s(22f)
    if (latest != null) {
        val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_PRIMARY
            strokeWidth = s(2.5f)
            strokeCap = Paint.Cap.ROUND
        }
        canvas.drawLine(legendX, legendY - s(4f), legendX + sampleWidth, legendY - s(4f), linePaint)
        legendX += sampleWidth + s(8f)
        val label = "Remaining story points through ${latest.day.displayDate()}"
        canvas.drawText(label, legendX, legendY, legendTextPaint)
        legendX += legendTextPaint.measureText(label) + s(24f)
    }
    if (ideal != null) {
        val dashedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_IDEAL
            strokeWidth = s(2f)
            pathEffect = DashPathEffect(floatArrayOf(s(5f), s(4f)), 0f)
        }
        canvas.drawLine(legendX, legendY - s(4f), legendX + sampleWidth, legendY - s(4f), dashedPaint)
        legendX += sampleWidth + s(8f)
        canvas.drawText("Ideal burndown", legendX, legendY, legendTextPaint)
    }

    // Footer
    val footerPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = COLOR_MUTED
        textSize = s(10f)
        textAlign = Paint.Align.RIGHT
    }
    canvas.drawText("Bulletin · Exported ${report.exportedOn.displayDate()}", contentRight, footerY, footerPaint)
}

/**
 * Saves the burndown report to a user-selected [uri] from Android's document picker.
 * @param context Android context used to open the output stream.
 * @param uri Destination document URI.
 * @param report Sprint burndown data and titles.
 * @param format Output PNG or PDF format.
 */
internal suspend fun saveBurndownExport(
    context: Context,
    uri: Uri,
    report: BurndownExportReport,
    format: BurndownExportFormat,
) {
    withContext(Dispatchers.IO) {
        val stream = context.contentResolver.openOutputStream(uri)
            ?: error("Could not open the selected file for writing.")
        stream.use { output ->
            writeBurndownExport(output, report, format)
        }
    }
}

/**
 * Writes the burndown report to an app cache file and opens the Android share sheet.
 * @param context Android context used for FileProvider URIs and the share chooser.
 * @param report Sprint burndown data and titles.
 * @param format Output PNG or PDF format.
 */
internal suspend fun shareBurndownExport(
    context: Context,
    report: BurndownExportReport,
    format: BurndownExportFormat,
) {
    val file = withContext(Dispatchers.IO) {
        val cache = File(context.cacheDir, "burndown-exports").apply { mkdirs() }
        val cutoff = System.currentTimeMillis() - EXPORT_CACHE_LIFETIME_MS
        cache.listFiles()?.filter { it.isFile && it.lastModified() < cutoff }?.forEach { it.delete() }
        File.createTempFile("burndown-", ".${format.extension}", cache).also { output ->
            try {
                output.outputStream().buffered().use { stream ->
                    writeBurndownExport(stream, report, format)
                }
            } catch (error: Exception) {
                output.delete()
                throw error
            }
        }
    }
    currentCoroutineContext().ensureActive()
    val displayName = burndownExportFileName(report.sprintTitle, format)
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.attachments", file, displayName)
    val subject = "${report.sprintTitle} burndown (${format.label})"
    val send = Intent(Intent.ACTION_SEND).apply {
        type = format.mimeType
        putExtra(Intent.EXTRA_STREAM, uri)
        putExtra(Intent.EXTRA_SUBJECT, subject)
        clipData = ClipData.newRawUri(subject, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(send, null))
}
