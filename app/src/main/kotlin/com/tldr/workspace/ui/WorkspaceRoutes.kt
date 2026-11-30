package com.tldr.workspace.ui

import androidx.navigation3.runtime.NavKey
import com.tldr.workspace.core.design.AppIcon
import kotlinx.serialization.Serializable

/** Typed route identities used by Navigation 3 when restoring Android saved state. */
@Serializable internal data class HubRoute(val tab: HubTab) : NavKey
@Serializable internal data object AccountRoute : NavKey
@Serializable internal data class SectionRoute(val project: String, val tab: ProjectTab, val workView: WorkView = WorkView.Board) : NavKey
@Serializable internal data class IssueRoute(val project: String, val id: String, val origin: HubTab = HubTab.Projects) : NavKey
@Serializable internal data class NoteRoute(val project: String, val id: String) : NavKey
@Serializable internal data class EditorRoute(val project: String, val id: String? = null, val folderPath: String = "") : NavKey
@Serializable internal data class ConversationRoute(val project: String, val id: String) : NavKey
@Serializable internal data class SavedDraftsRoute(val project: String) : NavKey
@Serializable internal data class ChatSpaceRoute(val id: String) : NavKey
@Serializable internal data class SharedWorkRoute(val space: String, val ownerProject: String? = null) : NavKey
@Serializable internal data class ChatThreadRoute(val space: String, val direct: String?, val title: String) : NavKey
@Serializable internal data class BugRoute(val project: String) : NavKey
@Serializable internal enum class ProjectTab(val title: String, val icon: AppIcon) {
    Notes("Notes", AppIcon.Notes), Work("Work", AppIcon.Work),
    Drafts("Chat", AppIcon.Drafts), Vault("Vault", AppIcon.Vault),
}

@kotlinx.serialization.Serializable
internal enum class HubTab(val label: String, val icon: AppIcon) {
    Home("Home", AppIcon.Home), Projects("Projects", AppIcon.Projects), Work("All Works", AppIcon.Work),
    Insights("Insights", AppIcon.Insights), @kotlinx.serialization.SerialName("Activity") Chats("Chats", AppIcon.Drafts),
}

@kotlinx.serialization.Serializable
internal enum class WorkView(val label: String) { Board("Board"), Backlog("Backlog"), Reports("Reports") }
