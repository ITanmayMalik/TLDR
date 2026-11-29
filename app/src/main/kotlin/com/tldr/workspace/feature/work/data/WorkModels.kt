package com.tldr.workspace.feature.work.data

import com.tldr.workspace.data.WorkStatus

internal data class WorkItem(
    val id: String, val title: String, val description: String, val type: WorkType,
    val status: WorkStatus, val sprintId: String?, val attachment: BugAttachment? = null,
    val issueNumber: Int = 0,
    val details: IssueDetails = IssueDetails(),
    val comments: List<IssueComment> = emptyList(),
    val storyPoints: Int? = null,
)
internal enum class WorkType { Task, Bug }

internal data class Sprint(val id: String, val title: String, val chart: Burndown, val pointChart: Burndown)
