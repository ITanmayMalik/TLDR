package com.tldr.workspace.feature.work.data

import com.tldr.workspace.data.WorkStatus

internal data class StoryPointTotals(val completed: Int, val remaining: Int, val unestimated: Int) {
    val total: Int get() = completed + remaining
}

/**
 * Sums estimates for the supplied sprint issues using workflow completion.
 * @param issues Issues assigned to the selected sprint.
 * @return Completed and incomplete story points, plus the number of unestimated issues.
 */
internal fun storyPointTotals(issues: List<WorkItem>): StoryPointTotals {
    val completed = issues.filter { it.status == WorkStatus.Done }.sumOf { it.storyPoints ?: 0 }
    val remaining = issues.filter { it.status != WorkStatus.Done }.sumOf { it.storyPoints ?: 0 }
    return StoryPointTotals(completed, remaining, issues.count { it.storyPoints == null })
}
