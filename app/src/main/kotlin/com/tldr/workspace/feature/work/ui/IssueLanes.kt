package com.tldr.workspace.feature.work.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.tldr.workspace.core.design.AppIcon
import com.tldr.workspace.core.design.TldrIcon
import com.tldr.workspace.core.design.headingLabel
import com.tldr.workspace.data.WorkStatus
import com.tldr.workspace.feature.work.data.WorkItem

/**
 * Displays individually scrollable issue columns with visible counts and empty states.
 * @param projectId Project accepting issue drops.
 * @param statuses Columns to display, in workflow order.
 * @param grouped Matching issues grouped by status.
 * @param searching Whether a search query is active.
 * @param move Callback to change the status of an issue.
 * @param create Opens the creation form for a status when available.
 * @param card Renders an issue and its available actions.
 */
@Composable
internal fun IssueLanes(
    projectId: String, statuses: List<WorkStatus>, grouped: Map<WorkStatus, List<WorkItem>>,
    searching: Boolean, move: (String, WorkStatus) -> Boolean, create: ((WorkStatus) -> Unit)?,
    card: @Composable (WorkItem) -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val available = maxWidth
        val laneWidth = when {
            statuses.size == 1 -> available
            available >= 780.dp -> (available - 12.dp * (statuses.size - 1)) / statuses.size
            else -> (available - 32.dp).coerceIn(210.dp, 300.dp)
        }
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (statuses.size > 1 && available < laneWidth * statuses.size + 12.dp * (statuses.size - 1)) {
                Text("Swipe to see more statuses", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                items(statuses, key = { it.name }) { status ->
                    val issues = grouped[status].orEmpty()
                    val drop = rememberIssueDrop(projectId, status, move)
                    Surface(modifier = Modifier.width(laneWidth).then(drop.modifier), shape = MaterialTheme.shapes.large,
                        color = if (drop.highlighted) MaterialTheme.colorScheme.primaryContainer
                        else MaterialTheme.colorScheme.surfaceContainerHigh) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically) {
                                Text(status.storedValue, style = MaterialTheme.typography.titleSmall,
                                    modifier = Modifier.weight(1f).headingLabel())
                                Surface(shape = MaterialTheme.shapes.small, color = MaterialTheme.colorScheme.secondaryContainer) {
                                    Text(issues.size.toString(), Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                        style = MaterialTheme.typography.labelMedium)
                                }
                            }
                            if (issues.isEmpty()) {
                                Text(if (searching) "No matching issues" else "No issues",
                                    modifier = Modifier.heightIn(min = 72.dp).padding(top = 8.dp),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            } else {
                                LazyColumn(Modifier.heightIn(max = 420.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    items(issues, key = WorkItem::id) { card(it) }
                                }
                            }
                            if (create != null) TextButton(
                                onClick = { create(status) }, modifier = Modifier.fillMaxWidth(),
                            ) {
                                TldrIcon(AppIcon.Add)
                                Text("Add issue", Modifier.padding(start = 6.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}
