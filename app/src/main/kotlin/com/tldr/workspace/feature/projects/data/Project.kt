package com.tldr.workspace.feature.projects.data

import com.tldr.workspace.feature.drafts.data.Conversation
import com.tldr.workspace.feature.notes.data.Note
import com.tldr.workspace.feature.work.data.Sprint
import com.tldr.workspace.feature.work.data.WorkActivity
import com.tldr.workspace.feature.work.data.WorkItem

internal data class Project(
    val id: String, val title: String, val notes: List<Note>, val tasks: List<WorkItem>,
    val sprints: List<Sprint>, val conversations: List<Conversation>, val hasVault: Boolean,
    val workActivity: List<WorkActivity> = emptyList(),
    val demo: Boolean = id == DEMO_ID,
    val vaultRevision: String = "",
)

internal const val DEMO_ID = "demo-apollo"
