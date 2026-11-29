package com.tldr.workspace.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.rememberDecoratedNavEntries
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import com.tldr.workspace.ui.AccountRoute
import com.tldr.workspace.ui.HubRoute
import com.tldr.workspace.ui.HubTab
import com.tldr.workspace.ui.SectionRoute

@Stable
internal class WorkspaceNavigation(
    selection: MutableState<HubTab>,
    private val stacks: Map<HubTab, NavBackStack<NavKey>>,
) {
    var tab by selection
        private set

    private val currentStack get() = stacks.getValue(tab)
    val route get() = currentStack.last()
    val projectSection get() = currentStack.filterIsInstance<SectionRoute>().lastOrNull()

    /**
     * Selects a workspace destination and resumes its saved screen.
     * @param destination Workspace tab to open.
     */
    fun select(destination: HubTab) {
        if (destination != tab && route == AccountRoute) currentStack.removeAt(currentStack.lastIndex)
        tab = destination
    }

    /**
     * Opens a detail above its originating screen.
     * @param destination Typed detail route.
     * @param origin Tab that owns the route.
     */
    fun open(destination: NavKey, origin: HubTab = tab) {
        val stack = stacks.getValue(origin)
        if (stack.last() != destination) stack.add(destination)
    }

    /** Returns to the previous screen, using Home as the last destination before exiting. */
    fun back() {
        if (currentStack.size > 1) currentStack.removeAt(currentStack.lastIndex)
        else tab = HubTab.Home
    }

    /** Opens the projects directory from an explicit browse or manage action. */
    fun browseProjects() {
        val projects = stacks.getValue(HubTab.Projects)
        projects.subList(1, projects.size).clear()
        tab = HubTab.Projects
    }

    /**
     * Opens a project in the Projects tab with its contextual section selected.
     * @param section Project and section to open.
     */
    fun openProject(section: SectionRoute) {
        val projects = stacks.getValue(HubTab.Projects)
        projects.subList(1, projects.size).clear()
        projects.add(section)
        tab = HubTab.Projects
    }

    /**
     * Switches between peer sections of the current project.
     * @param section Contextual section to show.
     */
    fun selectProjectSection(section: SectionRoute) {
        if (route is SectionRoute && route != section) currentStack[currentStack.lastIndex] = section
    }

    /**
     * Replaces an active detail after a save changes its destination.
     * @param previous Expected route before the save.
     * @param next Route to show after the save.
     */
    fun replaceDetail(previous: NavKey, next: NavKey) {
        if (route == previous) currentStack[currentStack.lastIndex] = next
    }

    /**
     * Combines the visible stack with Home for predictive Back, retaining saved state in the other tabs.
     * @param entryProvider Converts typed keys to screen entries.
     * @return Entries for the active navigation history.
     */
    @Composable
    fun entries(entryProvider: (NavKey) -> NavEntry<NavKey>): List<NavEntry<NavKey>> {
        val decorated = stacks.mapValues { (destination, stack) ->
            key(destination) {
                rememberDecoratedNavEntries(
                    backStack = stack,
                    entryDecorators = listOf(rememberSaveableStateHolderNavEntryDecorator()),
                    entryProvider = entryProvider,
                )
            }
        }
        val home = decorated.getValue(HubTab.Home)
        return if (tab == HubTab.Home) home else home + decorated.getValue(tab)
    }
}

/**
 * Creates a saveable navigation history for each fixed workspace destination.
 * @return Workspace navigation state that survives Android activity recreation.
 */
@Composable
internal fun rememberWorkspaceNavigation(): WorkspaceNavigation {
    val selection = rememberSaveable { mutableStateOf(HubTab.Home) }
    val stacks = HubTab.entries.associateWith { destination ->
        key(destination) { rememberNavBackStack(HubRoute(destination)) }
    }
    return remember(selection, stacks) { WorkspaceNavigation(selection, stacks) }
}
