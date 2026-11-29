package com.tldr.workspace.feature.work.ui

import android.content.ClipData
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Point
import android.view.View
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.draganddrop.dragAndDropTarget
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draganddrop.DragAndDropEvent
import androidx.compose.ui.draganddrop.DragAndDropTarget
import androidx.compose.ui.draganddrop.toAndroidDragEvent
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.tldr.workspace.data.WorkStatus

private data class DraggedIssue(val projectId: String, val issueId: String)
internal data class IssueDrop(val modifier: Modifier, val highlighted: Boolean)

/**
 * Opens the issue on tap and starts a local drag on long press.
 * @param projectId Project the issue belongs to.
 * @param issueId Issue being dragged.
 * @param issueKey Issue key shown in the drag shadow.
 * @param canDrag Whether the board can accept changes.
 * @param open Opens the issue on tap.
 * @return Modifier with both issue actions.
 */
@Composable
internal fun Modifier.issueCardGestures(projectId: String, issueId: String, issueKey: String, canDrag: Boolean,
    open: () -> Unit): Modifier {
    val view = LocalView.current
    val density = LocalDensity.current
    val background = MaterialTheme.colorScheme.primaryContainer.toArgb()
    val foreground = MaterialTheme.colorScheme.onPrimaryContainer.toArgb()
    val start: () -> Unit = {
        val size = with(density) { Point(104.dp.roundToPx(), 44.dp.roundToPx()) }
        val shadow = IssueDragShadow(issueKey, size, background, foreground)
        view.startDragAndDrop(ClipData.newPlainText("Bulletin issue", ""), shadow, DraggedIssue(projectId, issueId), 0)
    }
    return minimumInteractiveComponentSize().combinedClickable(onClick = open, onClickLabel = "Open issue", role = Role.Button,
        onLongClickLabel = "Drag issue", onLongClick = start.takeIf { canDrag })
}

/** Draws a small issue key for the system to display under the pointer during a drag. */
private class IssueDragShadow(
    private val key: String, private val size: Point, private val background: Int, private val foreground: Int,
) : View.DragShadowBuilder() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    /**
     * Sizes the shadow and puts the touch point at its center.
     * @param outShadowSize Receives the pixel size of the shadow.
     * @param outShadowTouchPoint Receives the pointer position relative to the shadow.
     */
    override fun onProvideShadowMetrics(outShadowSize: Point, outShadowTouchPoint: Point) {
        outShadowSize.set(size.x, size.y)
        outShadowTouchPoint.set(size.x / 2, size.y / 2)
    }

    /**
     * Draws a colored pill with the dragged issue key.
     * @param canvas Canvas provided by the Android drag system.
     */
    override fun onDrawShadow(canvas: Canvas) {
        val middle = size.y / 2f
        paint.color = background
        canvas.drawRoundRect(0f, 0f, size.x.toFloat(), size.y.toFloat(), middle, middle, paint)
        paint.color = foreground
        paint.textSize = size.y / 3f
        paint.textAlign = Paint.Align.CENTER
        canvas.drawText(key, size.x / 2f, middle - (paint.ascent() + paint.descent()) / 2f, paint)
    }
}

/**
 * Receives an issue dropped onto one of its project's statuses.
 * @param projectId Project allowed to send issues.
 * @param status Status applied on a successful drop.
 * @param move Validates and commits the issue move.
 * @return The target modifier and its highlight state.
 */
@Composable
internal fun rememberIssueDrop(projectId: String, status: WorkStatus, move: (String, WorkStatus) -> Boolean): IssueDrop {
    val currentMove by rememberUpdatedState(move)
    var highlighted by remember(projectId, status) { mutableStateOf(false) }
    val target = remember(projectId, status) {
        object : DragAndDropTarget {
            /** Highlights the status beneath the drag. @param event Active drag event. */
            override fun onEntered(event: DragAndDropEvent) { highlighted = true }

            /** Clears the highlight when the drag leaves. @param event Active drag event. */
            override fun onExited(event: DragAndDropEvent) { highlighted = false }

            /** Clears the highlight when dragging finishes. @param event Final drag event. */
            override fun onEnded(event: DragAndDropEvent) { highlighted = false }

            /**
             * Applies the target status to an issue from this project.
             * @param event Drop data supplied by the system.
             * @return Whether the issue move was accepted.
             */
            override fun onDrop(event: DragAndDropEvent): Boolean {
                val issue = event.toAndroidDragEvent().localState as? DraggedIssue ?: return false
                return issue.projectId == projectId && currentMove(issue.issueId, status)
            }
        }
    }
    return IssueDrop(Modifier.dragAndDropTarget(
        shouldStartDragAndDrop = { (it.toAndroidDragEvent().localState as? DraggedIssue)?.projectId == projectId },
        target = target,
    ), highlighted)
}
