package com.tldr.workspace.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteItem
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffold
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffoldValue
import androidx.compose.material3.adaptive.navigationsuite.rememberNavigationSuiteScaffoldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tldr.workspace.core.design.TldrIcon
import com.tldr.workspace.ui.HubTab
import com.tldr.workspace.ui.ProjectTab

/**
 * Places the workspace destinations around the current screen when requested.
 * @param selected Active workspace destination.
 * @param enabled Whether navigation is accepting input.
 * @param showNavigation Whether to display the workspace bar or rail.
 * @param select Selects a workspace destination.
 * @param content Workspace screen and its contextual controls.
 */
@Composable
internal fun WorkspaceNavigationShell(
    selected: HubTab, enabled: Boolean, showNavigation: Boolean, select: (HubTab) -> Unit, content: @Composable () -> Unit,
) {
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val navigationState = rememberNavigationSuiteScaffoldState(
        if (showNavigation) NavigationSuiteScaffoldValue.Visible else NavigationSuiteScaffoldValue.Hidden,
    )
    LaunchedEffect(showNavigation) {
        if (showNavigation) navigationState.show() else navigationState.hide()
    }
    NavigationSuiteScaffold(
        state = navigationState,
        navigationItems = {
            HubTab.entries.forEach { destination ->
                NavigationSuiteItem(
                    selected = destination == selected,
                    enabled = enabled,
                    onClick = {
                        if (destination != selected) {
                            focus.clearFocus()
                            keyboard?.hide()
                            select(destination)
                        }
                    },
                    icon = { TldrIcon(destination.icon) },
                    label = { WorkspaceDestinationLabel(destination.label) },
                )
            }
        },
        content = content,
    )
}

/**
 * Fits a destination name onto one line in the narrowest part of the navigation bar.
 * @param title Destination name shared by the bar, rail, and accessibility services.
 */
@Composable
private fun WorkspaceDestinationLabel(title: String) {
    val preferredSize = LocalTextStyle.current.fontSize
    val autoSize = remember(preferredSize) {
        TextAutoSize.StepBased(minFontSize = 8.sp, maxFontSize = preferredSize)
    }
    Text(
        title,
        modifier = Modifier.padding(horizontal = 3.dp),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        autoSize = autoSize,
    )
}

/**
 * Places the project sections alongside the project title, above the current section.
 * @param selected Active section.
 * @param enabled Whether the sections are available for selection.
 * @param select Opens a project section.
 */
@Composable
internal fun ProjectSectionTabs(selected: ProjectTab, enabled: Boolean, select: (ProjectTab) -> Unit) {
    PrimaryTabRow(selectedTabIndex = selected.ordinal) {
        ProjectTab.entries.forEach { destination ->
            Tab(
                selected = destination == selected,
                enabled = enabled,
                onClick = { select(destination) },
                modifier = Modifier.heightIn(min = 52.dp),
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
                ) {
                    TldrIcon(destination.icon, Modifier.size(17.dp))
                    Text(destination.title, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center)
                }
            }
        }
    }
}
