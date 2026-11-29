package com.tldr.workspace.feature.work.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.tldr.workspace.core.design.AppIcon
import com.tldr.workspace.core.design.TldrIcon
import com.tldr.workspace.core.design.accessibleLabel
import com.tldr.workspace.data.WorkStatus
import com.tldr.workspace.feature.work.data.WorkType

private data class WorkMark(val icon: AppIcon, val background: Color, val foreground: Color)

/**
 * Shows an issue's progress with a labeled shape and identifies bugs with a second badge.
 * @param status Status at the point represented by this row.
 * @param type Kind of issue, used to identify bugs.
 */
@Composable
internal fun WorkIndicators(status: WorkStatus, type: WorkType) {
    val colors = MaterialTheme.colorScheme
    val dark = colors.surface.luminance() < .5f
    val mark = when (status) {
        WorkStatus.NotStarted -> WorkMark(AppIcon.StatusNotStarted, colors.surfaceContainerHigh, colors.onSurfaceVariant)
        WorkStatus.InProgress -> if (dark) {
            WorkMark(AppIcon.StatusInProgress, Color(0xff223e58), Color(0xffd2e8ff))
        } else {
            WorkMark(AppIcon.StatusInProgress, Color(0xffdceafd), Color(0xff194a7d))
        }
        WorkStatus.InReview -> if (dark) {
            WorkMark(AppIcon.StatusInReview, Color(0xff47355a), Color(0xfff1dfff))
        } else {
            WorkMark(AppIcon.StatusInReview, Color(0xffeee5fa), Color(0xff54347a))
        }
        WorkStatus.Done -> WorkMark(AppIcon.StatusDone, colors.primaryContainer, colors.onPrimaryContainer)
    }
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        WorkBadge(mark, status.storedValue, 32.dp, 22.dp)
        if (type == WorkType.Bug) {
            WorkBadge(WorkMark(AppIcon.Bug, colors.errorContainer, colors.onErrorContainer), "Bug", 24.dp, 17.dp)
        }
    }
}

/**
 * Draws a compact, screen-reader-labeled badge inside an issue's existing touch target.
 * @param mark Icon and its theme colors.
 * @param label Text announced by accessibility services.
 * @param badgeSize Size of the colored surface.
 * @param iconSize Size of the glyph.
 */
@Composable
private fun WorkBadge(mark: WorkMark, label: String, badgeSize: Dp, iconSize: Dp) {
    Surface(
        modifier = Modifier.size(badgeSize).accessibleLabel(label),
        color = mark.background,
        contentColor = mark.foreground,
        shape = MaterialTheme.shapes.small,
    ) {
        Box(contentAlignment = Alignment.Center) { TldrIcon(mark.icon, Modifier.size(iconSize)) }
    }
}
