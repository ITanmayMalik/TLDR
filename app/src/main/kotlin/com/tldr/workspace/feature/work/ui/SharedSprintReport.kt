package com.tldr.workspace.feature.work.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tldr.workspace.core.design.EmptyPanel
import com.tldr.workspace.feature.work.data.SharedSprint
import com.tldr.workspace.feature.work.data.SharedWorkRepository
import com.tldr.workspace.feature.work.data.WorkItem
import com.tldr.workspace.feature.work.data.pointBurndown
import com.tldr.workspace.feature.work.data.storyPointTotals

/**
 * Subscribes to a selected sprint's point history while its shared report is visible.
 * @param repository Shared board and history source.
 * @param spaceId Shared project ID.
 * @param sprint Selected sprint.
 * @param issues Current shared issue records, used to show unestimated work.
 * @param projectTitle Optional shared project title included in exports.
 */
@Composable
internal fun SharedSprintReport(
    repository: SharedWorkRepository,
    spaceId: String,
    sprint: SharedSprint,
    issues: List<WorkItem>,
    projectTitle: String? = null,
) {
    var retry by remember(sprint.id) { mutableIntStateOf(0) }
    val history by remember(repository, spaceId, sprint.id, retry) { repository.pointHistory(spaceId, sprint.id) }
        .collectAsStateWithLifecycle(null)
    val events = history?.getOrNull()
    when {
        events != null -> {
            val chart = remember(sprint, events) { sprint.pointBurndown(events) }
            SprintBurndown(
                chart,
                storyPointTotals(issues.filter { it.sprintId == sprint.id }),
                sprintTitle = sprint.title,
                projectTitle = projectTitle,
            )
        }
        history == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
        else -> EmptyPanel("Story point history could not load", "Check your connection and project access.", "Retry") { retry++ }
    }
}
