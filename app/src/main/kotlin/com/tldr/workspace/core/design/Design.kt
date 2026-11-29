package com.tldr.workspace.core.design

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tldr.workspace.core.preferences.ThemeMode

private val light = lightColorScheme(
    primary = Color(0xff425b14), onPrimary = Color.White,
    primaryContainer = Color(0xffd9f29d), onPrimaryContainer = Color(0xff263705),
    secondary = Color(0xff535e43), secondaryContainer = Color(0xffe2eace), onSecondaryContainer = Color(0xff25301c),
    background = Color(0xfffaf9f2), surface = Color(0xfffaf9f2), onSurface = Color(0xff202319),
    surfaceContainer = Color(0xfff0f0e5), surfaceContainerHigh = Color(0xffeaeadd),
    onSurfaceVariant = Color(0xff45493d), outline = Color(0xff73786a),
)
private val dark = darkColorScheme(
    primary = Color(0xffc9eb84), onPrimary = Color(0xff273806),
    primaryContainer = Color(0xff394f15), onPrimaryContainer = Color(0xffe1f6b6),
    secondary = Color(0xffc4cdb0), secondaryContainer = Color(0xff37422b), onSecondaryContainer = Color(0xffe2eace),
    background = Color(0xff171a14), surface = Color(0xff171a14), onSurface = Color(0xfff1f2e8),
    surfaceContainer = Color(0xff242820), surfaceContainerHigh = Color(0xff30362a),
    onSurfaceVariant = Color(0xffc4cbbb), outline = Color(0xff8e9985),
)

internal enum class AppIcon {
    Notes, Work, Drafts, Vault, Back, Add, Switch, Search, Arrow, Import, Appearance,
    Home, Projects, Insights, Activity, Bug, More, Error, Account,
    StatusNotStarted, StatusInProgress, StatusInReview, StatusDone,
    Share, Delete,
}

/**
 * Applies Bulletin's selected light or dark palette.
 * @param mode Device appearance selection.
 * @param content Workspace content.
 */
@Composable
internal fun TldrTheme(mode: ThemeMode, content: @Composable () -> Unit) {
    val colors = if (usesDarkPalette(mode)) dark else light
    MaterialTheme(colorScheme = colors, typography = workspaceTypography, shapes = workspaceShapes) {
        CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 48.dp, content = content)
    }
}

/**
 * Resolves the selected palette against Android's theme when required.
 * @param mode Device appearance selection.
 * @return Whether to draw with the dark palette.
 */
@Composable
internal fun usesDarkPalette(mode: ThemeMode): Boolean =
    mode == ThemeMode.Dark || (mode == ThemeMode.System && isSystemInDarkTheme())

/**
 * Presents a swipeable, inset-aware sheet with native back gesture support.
 * @param dismiss Closes the sheet.
 * @param canDismiss Whether gestures and scrim taps can close the sheet.
 * @param content The sheet's scrollable or bounded content.
 */
@Composable
@OptIn(ExperimentalMaterial3Api::class)
internal fun WorkspaceSheet(dismiss: () -> Unit, canDismiss: Boolean = true, content: @Composable ColumnScope.() -> Unit) {
    val sheet = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )
    ModalBottomSheet(
        onDismissRequest = { if (canDismiss) dismiss() },
        sheetState = sheet,
        sheetGesturesEnabled = canDismiss,
        properties = ModalBottomSheetProperties(shouldDismissOnBackPress = canDismiss, shouldDismissOnClickOutside = canDismiss),
        shape = workspaceSheetShape,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        contentWindowInsets = { WindowInsets.safeDrawing },
    ) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            Column(Modifier.fillMaxWidth().heightIn(max = maxHeight * 0.88f), content = content)
        }
    }
}

/**
 * Draws a small decorative icon alongside a label.
 * @param icon Shape to draw.
 * @param modifier Optional layout and size overrides.
 */
@Composable
internal fun TldrIcon(icon: AppIcon, modifier: Modifier = Modifier) {
    val color = LocalContentColor.current
    Canvas(modifier.size(22.dp)) {
        val unit = size.width / 24f
        val stroke = 1.8f * unit
        val line: (Float, Float, Float, Float) -> Unit = { x, y, a, b ->
            drawLine(color, Offset(x * unit, y * unit), Offset(a * unit, b * unit), stroke, StrokeCap.Round)
        }
        val box: (Float, Float, Float, Float) -> Unit = { x, y, w, h ->
            drawRect(color, Offset(x * unit, y * unit), Size(w * unit, h * unit), style = Stroke(stroke))
        }
        when (icon) {
            AppIcon.Account -> {
                drawCircle(color, 8.5f * unit, Offset(12f * unit, 12f * unit), style = Stroke(stroke))
                drawCircle(color, 2.4f * unit, Offset(12f * unit, 9f * unit), style = Stroke(stroke))
                drawArc(color, 205f, 130f, false, Offset(7f * unit, 13f * unit),
                    Size(10f * unit, 7f * unit), style = Stroke(stroke, cap = StrokeCap.Round))
            }
            AppIcon.Error -> {
                drawCircle(color, 8f * unit, Offset(12f * unit, 12f * unit), style = Stroke(stroke))
                line(12f, 7.5f, 12f, 12.5f)
                drawCircle(color, unit, Offset(12f * unit, 16f * unit))
            }
            AppIcon.Home -> {
                line(3f, 11f, 12f, 4f)
                line(12f, 4f, 21f, 11f)
                box(6f, 11f, 12f, 9f)
                line(12f, 15f, 12f, 20f)
            }
            AppIcon.Projects -> {
                box(4f, 7f, 16f, 13f)
                line(4f, 7f, 8f, 4f)
                line(8f, 4f, 12f, 4f)
            }
            AppIcon.Insights -> {
                line(4f, 4f, 4f, 20f)
                line(4f, 20f, 21f, 20f)
                line(9f, 16f, 9f, 11f)
                line(14f, 16f, 14f, 6f)
                line(19f, 16f, 19f, 9f)
            }
            AppIcon.Activity -> {
                drawCircle(color, 8f * unit, Offset(12f * unit, 12f * unit), style = Stroke(stroke))
                line(12f, 7f, 12f, 12f)
                line(12f, 12f, 16f, 14f)
            }
            AppIcon.StatusNotStarted -> {
                drawCircle(color, 8f * unit, Offset(12f * unit, 12f * unit), style = Stroke(stroke))
            }
            AppIcon.StatusInProgress -> {
                drawArc(color, -90f, 270f, false, Offset(4f * unit, 4f * unit), Size(16f * unit, 16f * unit),
                    style = Stroke(stroke, cap = StrokeCap.Round))
                drawCircle(color, 2.3f * unit, Offset(12f * unit, 12f * unit))
            }
            AppIcon.StatusInReview -> {
                val eye = Path().apply {
                    moveTo(3f * unit, 12f * unit)
                    quadraticTo(12f * unit, 1f * unit, 21f * unit, 12f * unit)
                    quadraticTo(12f * unit, 23f * unit, 3f * unit, 12f * unit)
                    close()
                }
                drawPath(eye, color, style = Stroke(stroke))
                drawCircle(color, 2.3f * unit, Offset(12f * unit, 12f * unit))
            }
            AppIcon.StatusDone -> {
                drawCircle(color, 8f * unit, Offset(12f * unit, 12f * unit), style = Stroke(stroke))
                line(8.5f, 12f, 11f, 14.5f)
                line(11f, 14.5f, 15.5f, 9.5f)
            }
            AppIcon.Bug -> {
                box(8f, 7f, 8f, 12f)
                line(9f, 4f, 11f, 7f)
                line(15f, 4f, 13f, 7f)
                line(5f, 10f, 19f, 10f)
                line(5f, 15f, 19f, 15f)
            }
            AppIcon.More -> {
                for (y in listOf(6f, 12f, 18f)) drawCircle(color, unit, Offset(12f * unit, y * unit))
            }
            AppIcon.Notes -> {
                box(5f, 3f, 14f, 18f)
                line(8f, 8f, 16f, 8f)
                line(8f, 12f, 16f, 12f)
                line(8f, 16f, 14f, 16f)
            }
            AppIcon.Work -> {
                box(4f, 7f, 16f, 13f)
                box(9f, 4f, 6f, 3f)
                line(4f, 12f, 20f, 12f)
            }
            AppIcon.Drafts -> {
                val path = Path().apply {
                    moveTo(4f * unit, 5f * unit)
                    lineTo(20f * unit, 5f * unit)
                    lineTo(20f * unit, 16f * unit)
                    lineTo(9f * unit, 16f * unit)
                    lineTo(4f * unit, 20f * unit)
                    close()
                }
                drawPath(path, color, style = Stroke(stroke))
                line(8f, 10f, 16f, 10f)
            }
            AppIcon.Vault -> {
                box(5f, 10f, 14f, 11f)
                drawArc(color, 180f, 180f, false, Offset(8f * unit, 3f * unit),
                    Size(8f * unit, 10f * unit), style = Stroke(stroke))
                line(12f, 14f, 12f, 17f)
            }
            AppIcon.Back -> {
                line(5f, 12f, 19f, 12f)
                line(5f, 12f, 11f, 6f)
                line(5f, 12f, 11f, 18f)
            }
            AppIcon.Arrow -> {
                line(9f, 6f, 15f, 12f)
                line(9f, 18f, 15f, 12f)
            }
            AppIcon.Add -> {
                line(5f, 12f, 19f, 12f)
                line(12f, 5f, 12f, 19f)
            }
            AppIcon.Switch -> {
                line(6f, 9f, 12f, 15f)
                line(12f, 15f, 18f, 9f)
            }
            AppIcon.Search -> {
                drawCircle(color, 5f * unit, Offset(10f * unit, 10f * unit), style = Stroke(stroke))
                line(14f, 14f, 20f, 20f)
            }
            AppIcon.Import -> {
                line(12f, 4f, 12f, 15f)
                line(8f, 11f, 12f, 15f)
                line(16f, 11f, 12f, 15f)
                line(5f, 20f, 19f, 20f)
            }
            AppIcon.Appearance -> {
                drawCircle(color, 8f * unit, Offset(12f * unit, 12f * unit), style = Stroke(stroke))
                drawArc(color, 90f, 180f, true, Offset(7f * unit, 7f * unit), Size(10f * unit, 10f * unit))
            }
            AppIcon.Share -> {
                line(8f, 11f, 16f, 6f)
                line(8f, 13f, 16f, 18f)
                for ((x, y) in listOf(6f to 12f, 18f to 5f, 18f to 19f)) {
                    drawCircle(color, 2f * unit, Offset(x * unit, y * unit), style = Stroke(stroke))
                }
            }
            AppIcon.Delete -> {
                line(5f, 7f, 19f, 7f)
                line(10f, 4f, 14f, 4f)
                box(7f, 7f, 10f, 13f)
                line(10f, 10f, 10f, 17f)
                line(14f, 10f, 14f, 17f)
            }
        }
    }
}

/**
 * Shows the active project and navigation controls.
 * @param title Current project title or app brand.
 * @param projectSelected Whether a project is open.
 * @param canGoBack Whether a nested destination is active.
 * @param back Returns to the previous destination.
 * @param switch Opens the project list.
 * @param account Opens account and app settings where available.
 */
@Composable
internal fun WorkspaceBar(
    title: String, projectSelected: Boolean, canGoBack: Boolean, back: () -> Unit,
    switch: () -> Unit, account: (() -> Unit)? = null,
) {
    TopAppBar(
        navigationIcon = {
            if (canGoBack) IconButton(onClick = back, modifier = Modifier.accessibleLabel("Back")) {
                TldrIcon(AppIcon.Back)
            }
        },
        title = {
            if (projectSelected) TextButton(onClick = switch) {
                Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false))
                Spacer(Modifier.width(6.dp))
                TldrIcon(AppIcon.Switch)
            } else Text(title, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
        },
        actions = {
            if (account != null) IconButton(onClick = account, modifier = Modifier.accessibleLabel("Account & settings")) {
                TldrIcon(AppIcon.Account)
            }
        },
    )
}

/**
 * Shows a screen title and useful context.
 * @param title Screen heading.
 * @param detail Supporting information.
 */
@Composable
internal fun PageHeading(title: String, detail: String? = null) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold,
            modifier = Modifier.headingLabel())
        if (detail != null) Text(detail, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/**
 * Presents an empty, unavailable, or loading state.
 * @param title State heading.
 * @param detail Explanation of the state.
 * @param action Label for the recovery action.
 * @param click Recovery action.
 */
@Composable
internal fun EmptyPanel(title: String, detail: String, action: String? = null, click: () -> Unit = {}) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(detail, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (action != null) TextButton(onClick = click) { Text(action) }
        }
    }
}

/**
 * Displays a recovery action for a stale navigation key.
 * @param back Returns to a valid destination.
 */
@Composable
internal fun MissingPage(back: () -> Unit) {
    Box(Modifier.padding(24.dp)) { EmptyPanel("Item unavailable", "This item could not be found.", "Go back", back) }
}

/**
 * Offers a single radio selection.
 * @param title Option label.
 * @param selected Whether the option is selected.
 * @param longPress Optional contextual action for this row.
 * @param click Selects the option.
 */
@Composable
internal fun SelectableRow(title: String, selected: Boolean, longPress: (() -> Unit)? = null, click: () -> Unit) {
    val interaction = if (longPress == null) Modifier.selectable(selected, role = Role.RadioButton, onClick = click)
    else Modifier.combinedClickable(role = Role.RadioButton, onClick = click, onLongClick = longPress,
        onLongClickLabel = "Show actions").semantics { this.selected = selected }
    Row(
        Modifier.fillMaxWidth().minimumInteractiveComponentSize().then(interaction),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null)
        Spacer(Modifier.width(12.dp))
        Text(title)
    }
}

/**
 * Displays a list item with a title and summary.
 * @param title Item title.
 * @param detail Item summary.
 * @param icon Optional leading icon.
 * @param longPress Opens contextual actions when supplied.
 * @param click Opens the item.
 */
@Composable
internal fun EntryCard(title: String, detail: String, icon: AppIcon? = null, longPress: (() -> Unit)? = null, click: () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        Row(Modifier.fillMaxWidth().combinedClickable(role = Role.Button, onClick = click, onLongClick = longPress,
            onLongClickLabel = if (longPress == null) null else "Show actions").padding(16.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            if (icon != null) Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.primaryContainer) {
                Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) { TldrIcon(icon) }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                if (detail.isNotBlank()) Text(detail, style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            TldrIcon(AppIcon.Arrow)
        }
    }
}
