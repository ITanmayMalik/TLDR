package com.tldr.workspace.feature.account.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.tldr.workspace.R
import com.tldr.workspace.core.design.AppIcon
import com.tldr.workspace.core.design.TldrIcon
import com.tldr.workspace.core.design.headingLabel

internal data class AuthHeading(val title: String, val detail: String? = null)

/**
 * Places the brand and form above each other on a phone and side by side on a wide window.
 * @param appName Product name displayed in the header.
 * @param heading Title and instructions for the current step.
 * @param dark Whether the dark palette is in use.
 * @param busy Whether an authentication request is running.
 * @param toggleTheme Switches between light and dark.
 * @param content Controls for the current step.
 */
@Composable
internal fun AuthLayout(
    appName: String, heading: AuthHeading, dark: Boolean, busy: Boolean,
    toggleTheme: () -> Unit, content: @Composable ColumnScope.() -> Unit,
) {
    Scaffold(contentWindowInsets = WindowInsets.safeDrawing) { insets ->
        BoxWithConstraints(
            Modifier.fillMaxSize().padding(insets).consumeWindowInsets(insets).imePadding(),
            contentAlignment = Alignment.TopCenter,
        ) {
            val wide = maxWidth >= 760.dp
            val compact = maxWidth < 360.dp
            val viewport = maxHeight
            val gutter = if (compact) 14.dp else if (wide) 32.dp else 20.dp
            Column(
                Modifier.widthIn(max = if (wide) 1024.dp else 488.dp).fillMaxWidth()
                    .verticalScroll(rememberScrollState()).heightIn(min = viewport)
                    .padding(horizontal = gutter, vertical = if (wide) 28.dp else 12.dp),
                verticalArrangement = Arrangement.spacedBy(if (wide) 24.dp else 14.dp, Alignment.CenterVertically),
            ) {
                AuthBrandBar(appName, dark, toggleTheme)
                if (wide) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                        AuthBanner(heading, wide = true, modifier = Modifier.weight(0.9f))
                        AuthFormSurface(busy, compact, Modifier.weight(1f), content)
                    }
                } else {
                    AuthBanner(heading, wide = false, modifier = Modifier.fillMaxWidth())
                    AuthFormSurface(busy, compact, Modifier.fillMaxWidth(), content)
                }
            }
        }
    }
}

/**
 * Shows Bulletin's wordmark and an accessible appearance control.
 * @param name Product name.
 * @param dark Whether the current palette is dark.
 * @param toggleTheme Changes to the other palette.
 */
@Composable
private fun AuthBrandBar(name: String, dark: Boolean, toggleTheme: () -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(40.dp).clip(MaterialTheme.shapes.medium).background(Color(0xFF273117)),
            contentAlignment = Alignment.Center) {
            Image(painterResource(R.drawable.bulletin_mark), contentDescription = null, Modifier.requiredSize(76.dp))
        }
        Text(name, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        val label = if (dark) "Switch to light mode" else "Switch to dark mode"
        FilledTonalIconButton(toggleTheme, modifier = Modifier.semantics { contentDescription = label }) {
            TldrIcon(AppIcon.Appearance)
        }
    }
}

/**
 * Displays the current authentication step inside Bulletin's accent panel.
 * @param heading Step title and instructions.
 * @param wide Whether to use the large layout beside the form.
 * @param modifier Position and width allocated by the layout.
 */
@Composable
private fun AuthBanner(heading: AuthHeading, wide: Boolean, modifier: Modifier) {
    val palette = MaterialTheme.colorScheme
    val ink = palette.onPrimaryContainer
    Box(
        modifier.heightIn(min = if (wide) 368.dp else 104.dp).clip(MaterialTheme.shapes.extraLarge)
            .background(Brush.linearGradient(listOf(palette.primaryContainer, lerp(palette.primaryContainer, palette.surface, 0.28f)))),
        contentAlignment = if (wide) Alignment.BottomStart else Alignment.CenterStart,
    ) {
        Canvas(Modifier.matchParentSize()) {
            val radius = size.minDimension * if (wide) 0.36f else 0.58f
            val center = Offset(size.width * if (wide) 0.84f else 0.96f, size.height * if (wide) 0.18f else 0.2f)
            drawCircle(ink.copy(alpha = 0.08f), radius, center)
            for (scale in listOf(0.7f, 1f, 1.32f)) {
                drawCircle(ink.copy(alpha = 0.14f), radius * scale, center, style = Stroke(width = 1.dp.toPx()))
            }
            drawCircle(ink.copy(alpha = 0.2f), 4.dp.toPx(), Offset(center.x - radius, center.y))
        }
        Column(Modifier.fillMaxWidth().padding(if (wide) 32.dp else 20.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(heading.title, Modifier.headingLabel(), color = ink, fontWeight = FontWeight.Bold,
                style = if (wide) MaterialTheme.typography.displaySmall else MaterialTheme.typography.headlineMedium)
            heading.detail?.let { Text(it, color = ink, style = MaterialTheme.typography.bodyMedium) }
        }
    }
}

/**
 * Groups interactive controls on a separate surface and shows request progress in place.
 * @param busy Whether to draw the progress bar.
 * @param compact Whether this is a narrow phone.
 * @param modifier Width allocated by the layout.
 * @param content Current form fields and actions.
 */
@Composable
private fun AuthFormSurface(
    busy: Boolean, compact: Boolean, modifier: Modifier, content: @Composable ColumnScope.() -> Unit,
) {
    Surface(modifier, shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceContainer) {
        Column {
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth().semantics { contentDescription = "Checking your account" })
            Column(Modifier.fillMaxWidth().padding(if (compact) 14.dp else 20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
        }
    }
}
