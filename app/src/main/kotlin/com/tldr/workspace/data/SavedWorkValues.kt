package com.tldr.workspace.data

/** Stable enum types persisted by the Android UI's saved instance state. */
internal enum class WorkStatus(val storedValue: String) {
    NotStarted("Not started"), InProgress("In progress"), InReview("In review"), Done("Done"),
}

internal enum class IssuePriority { Low, Normal, High, Urgent }
