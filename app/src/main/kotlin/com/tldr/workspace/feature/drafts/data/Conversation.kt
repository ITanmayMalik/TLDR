package com.tldr.workspace.feature.drafts.data

internal data class Conversation(val id: String, val title: String, val messages: List<String>)

internal const val GROUP_ID = "project-group"
