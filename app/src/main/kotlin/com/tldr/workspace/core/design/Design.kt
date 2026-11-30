package com.tldr.workspace.core.design

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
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
    secondary = Color(0xff535e43), onSecondary = Color.White,
    secondaryContainer = Color(0xffe2eace), onSecondaryContainer = Color(0xff25301c),
    background = Color(0xfffaf9f2), surface = Color(0xfffaf9f2), onSurface = Color(0xff202319),
    surfaceContainerLowest = Color(0xffffffff), surfaceContainerLow = Color(0xfff5f5eb),
    surfaceContainer = Color(0xfff0f0e5), surfaceContainerHigh = Color(0xffeaeadd),
    surfaceContainerHighest = Color(0xffe4e4d6), surfaceVariant = Color(0xffe3e4d7),
    onSurfaceVariant = Color(0xff45493d), outline = Color(0xff73786a), outlineVariant = Color(0xffc5c8b9),
    surfaceTint = Color.Transparent,
)
private val dark = darkColorScheme(
    primary = Color(0xffc9eb84), onPrimary = Color(0xff243207),
    primaryContainer = Color(0xff30362a), onPrimaryContainer = Color(0xffe0e9d1),
    secondary = Color(0xffc5c7cb), onSecondary = Color(0xff2d3035),
    secondaryContainer = Color(0xff303237), onSecondaryContainer = Color(0xffe4e5e8),
    background = Color(0xff131416), surface = Color(0xff131416), onSurface = Color(0xffeeeef0),
    surfaceContainerLowest = Color(0xff0e0f11), surfaceContainerLow = Color(0xff1b1c1f),
    surfaceContainer = Color(0xff212225), surfaceContainerHigh = Color(0xff2b2c30),
    surfaceContainerHighest = Color(0xff35363a), surfaceVariant = Color(0xff34363a),
    onSurfaceVariant = Color(0xffc2c3c8), outline = Color(0xff8c8f97), outlineVariant = Color(0xff414349),
    surfaceTint = Color.Transparent,
)

internal enum class AppIcon {
    Notes, Work, Drafts, Vault, Back, Add, Switch, Search, Arrow, Import, Appearance,
    Home, Projects, Insights, Activity, Bug, More, Error, Account,
    StatusNotStarted, StatusInProgress, StatusInReview, StatusDone,
    Share, Delete, Reply, Archive, Send, Copy, Close, Group, PersonAdd, PersonRemove,
    Check, DoubleCheck,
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
        val contentProgress = remember { Animatable(0f) }
        LaunchedEffect(Unit) {
            contentProgress.animateTo(1f, tween(220, easing = FastOutSlowInEasing))
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            Column(
                Modifier.fillMaxWidth().heightIn(max = maxHeight * 0.88f).graphicsLayer {
                    alpha = contentProgress.value
                    translationY = (1f - contentProgress.value) * 20.dp.toPx()
                },
                content = content,
            )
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
            AppIcon.Reply -> {
                line(9f, 9f, 4f, 13f)
                line(4f, 13f, 9f, 17f)
                line(4f, 13f, 15f, 13f)
                drawArc(color, -90f, 90f, false, Offset(11f * unit, 13f * unit), Size(8f * unit, 8f * unit),
                    style = Stroke(stroke, cap = StrokeCap.Round))
            }
            AppIcon.Archive -> {
                box(4f, 5f, 16f, 4f)
                box(5f, 9f, 14f, 11f)
                line(10f, 13f, 14f, 13f)
            }
            AppIcon.Send -> {
                val plane = Path().apply {
                    moveTo(3f * unit, 11.5f * unit)
                    lineTo(21f * unit, 4f * unit)
                    lineTo(14.5f * unit, 21f * unit)
                    lineTo(11f * unit, 13.5f * unit)
                    close()
                }
                drawPath(plane, color, style = Stroke(stroke))
                line(11f, 13.5f, 21f, 4f)
            }
            AppIcon.Copy -> {
                box(8f, 8f, 11f, 12f)
                line(5f, 15f, 5f, 5f)
                line(5f, 5f, 15f, 5f)
            }
            AppIcon.Close -> {
                line(6f, 6f, 18f, 18f)
                line(18f, 6f, 6f, 18f)
            }
            AppIcon.Group -> {
                drawCircle(color, 2.5f * unit, Offset(9f * unit, 8.5f * unit), style = Stroke(stroke))
                drawArc(color, 200f, 140f, false, Offset(4f * unit, 13.5f * unit),
                    Size(10f * unit, 6.5f * unit), style = Stroke(stroke, cap = StrokeCap.Round))
                drawCircle(color, 2.1f * unit, Offset(15.8f * unit, 9.5f * unit), style = Stroke(stroke))
                drawArc(color, 250f, 95f, false, Offset(12.2f * unit, 14f * unit),
                    Size(7.8f * unit, 5.5f * unit), style = Stroke(stroke, cap = StrokeCap.Round))
            }
            AppIcon.PersonAdd -> {
                drawCircle(color, 2.5f * unit, Offset(9.5f * unit, 8.5f * unit), style = Stroke(stroke))
                drawArc(color, 200f, 140f, false, Offset(4.5f * unit, 13.5f * unit),
                    Size(10f * unit, 6.5f * unit), style = Stroke(stroke, cap = StrokeCap.Round))
                line(17.5f, 9f, 17.5f, 15f)
                line(14.5f, 12f, 20.5f, 12f)
            }
            AppIcon.PersonRemove -> {
                drawCircle(color, 2.5f * unit, Offset(9.5f * unit, 8.5f * unit), style = Stroke(stroke))
                drawArc(color, 200f, 140f, false, Offset(4.5f * unit, 13.5f * unit),
                    Size(10f * unit, 6.5f * unit), style = Stroke(stroke, cap = StrokeCap.Round))
                line(15f, 12f, 20.5f, 12f)
            }
            AppIcon.Check -> {
                line(5.5f, 12.5f, 9.8f, 16.8f)
                line(9.8f, 16.8f, 18.5f, 7.5f)
            }
            AppIcon.DoubleCheck -> {
                line(3.2f, 12.8f, 7.2f, 16.8f)
                line(7.2f, 16.8f, 14.8f, 8.2f)
                line(10.2f, 14.8f, 12.2f, 16.8f)
                line(12.2f, 16.8f, 20.5f, 7.8f)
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
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.surface,
            scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer,
        ),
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
            } else Text(
                title,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        actions = {
            if (account != null) IconButton(onClick = account, modifier = Modifier.accessibleLabel("Account & settings")) {
                TldrIcon(AppIcon.Account)
            }
        },
    )
}

/**
 * Displays a consistent single-line search input with a clear action when text is entered.
 * @param query Search text and cursor selection.
 * @param label Accessible field label.
 * @param modifier Layout and spacing overrides.
 * @param containerColor Optional container fill when placed over tinted surfaces.
 */
@Composable
internal fun WorkspaceSearchField(
    query: TextFieldState,
    label: String,
    modifier: Modifier = Modifier,
    containerColor: Color = Color.Unspecified,
) {
    val colors = if (containerColor == Color.Unspecified) OutlinedTextFieldDefaults.colors()
    else OutlinedTextFieldDefaults.colors(focusedContainerColor = containerColor, unfocusedContainerColor = containerColor)
    OutlinedTextField(
        state = query,
        modifier = modifier.fillMaxWidth(),
        label = { Text(label) },
        leadingIcon = { TldrIcon(AppIcon.Search) },
        trailingIcon = {
            if (query.text.isNotEmpty()) TextButton(onClick = { query.setTextAndPlaceCursorAtEnd("") }) {
                Text("Clear")
            }
        },
        lineLimits = TextFieldLineLimits.SingleLine,
        shape = MaterialTheme.shapes.large,
        colors = colors,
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
