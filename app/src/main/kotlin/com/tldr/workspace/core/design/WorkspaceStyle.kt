package com.tldr.workspace.core.design

import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.graphics.shapes.CornerRounding
import androidx.graphics.shapes.RoundedPolygon
import androidx.graphics.shapes.toPath

private val defaults = Typography()
internal val workspaceTypography = Typography(
    displayLarge = defaults.displayLarge.balanced(),
    displayMedium = defaults.displayMedium.balanced(),
    displaySmall = defaults.displaySmall.balanced(),
    headlineLarge = defaults.headlineLarge.balanced(),
    headlineMedium = defaults.headlineMedium.balanced(),
    headlineSmall = defaults.headlineSmall.balanced(),
    titleLarge = defaults.titleLarge.balanced(),
    titleMedium = defaults.titleMedium.balanced(),
    titleSmall = defaults.titleSmall.balanced(),
    bodyLarge = defaults.bodyLarge.tabular(),
    bodyMedium = defaults.bodyMedium.tabular(),
    bodySmall = defaults.bodySmall.tabular(),
    labelLarge = defaults.labelLarge.tabular(),
    labelMedium = defaults.labelMedium.tabular(),
    labelSmall = defaults.labelSmall.tabular(),
)

/** @return The original text metrics with evenly wrapped headings and fixed-width numerals. */
private fun TextStyle.balanced(): TextStyle = tabular().copy(
    lineBreak = LineBreak.Heading.copy(strategy = LineBreak.Strategy.Balanced),
)

/** @return The same font with equal advance widths for digits. */
private fun TextStyle.tabular(): TextStyle = copy(fontFeatureSettings = "tnum")

internal val workspaceShapes = Shapes(
    small = ContinuousCornerShape(CornerSize(8.dp)),
    medium = ContinuousCornerShape(CornerSize(12.dp)),
    large = ContinuousCornerShape(CornerSize(16.dp)),
    extraLarge = ContinuousCornerShape(CornerSize(28.dp)),
)

internal val workspaceSheetShape: CornerBasedShape =
    ContinuousCornerShape(CornerSize(28.dp), bottomEnd = CornerSize(0.dp), bottomStart = CornerSize(0.dp))

/** Rounds corners with curves that ease into the straight edges. */
private class ContinuousCornerShape(
    topStart: CornerSize,
    topEnd: CornerSize = topStart,
    bottomEnd: CornerSize = topStart,
    bottomStart: CornerSize = topStart,
) : CornerBasedShape(topStart, topEnd, bottomEnd, bottomStart) {

    /**
     * Builds a smoothed outline at the resolved layout size.
     * @param size Rectangle bounds.
     * @param topStart Top leading corner radius in pixels.
     * @param topEnd Top trailing corner radius in pixels.
     * @param bottomEnd Bottom trailing corner radius in pixels.
     * @param bottomStart Bottom leading corner radius in pixels.
     * @param layoutDirection Direction used to map leading and trailing edges.
     * @return Convex continuous outline.
     */
    override fun createOutline(
        size: Size, topStart: Float, topEnd: Float, bottomEnd: Float, bottomStart: Float, layoutDirection: LayoutDirection,
    ): Outline {
        val bounds = Rect(Offset.Zero, size)
        if (size.isEmpty() || topStart + topEnd + bottomEnd + bottomStart == 0f) return Outline.Rectangle(bounds)
        val corners = if (layoutDirection == LayoutDirection.Ltr) listOf(topStart, topEnd, bottomEnd, bottomStart)
        else listOf(topEnd, topStart, bottomStart, bottomEnd)
        val polygon = RoundedPolygon(
            vertices = floatArrayOf(0f, 0f, size.width, 0f, size.width, size.height, 0f, size.height),
            perVertexRounding = corners.map { CornerRounding(it, smoothing = 0.65f) },
            centerX = size.width / 2f,
            centerY = size.height / 2f,
        )
        return Outline.Generic(polygon.toPath().asComposePath())
    }

    /**
     * Keeps smoothing when a component changes its corner sizes.
     * @param topStart Top leading corner.
     * @param topEnd Top trailing corner.
     * @param bottomEnd Bottom trailing corner.
     * @param bottomStart Bottom leading corner.
     * @return Shape with the requested corners.
     */
    override fun copy(topStart: CornerSize, topEnd: CornerSize, bottomEnd: CornerSize, bottomStart: CornerSize): CornerBasedShape =
        ContinuousCornerShape(topStart, topEnd, bottomEnd, bottomStart)
}
