package com.tldr.workspace.core.design

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

internal class ItemAction(val title: String, val icon: AppIcon, val destructive: Boolean = false, val run: () -> Unit)

/**
 * Presents actions for the item selected with a long press.
 * @param title Selected item name.
 * @param actions Commands available for that item.
 * @param dismiss Closes the popup.
 */
@Composable
internal fun ItemActionsSheet(title: String, actions: List<ItemAction>, dismiss: () -> Unit) {
    WorkspaceSheet(dismiss) {
        Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 16.dp)) {
            Text(title, Modifier.padding(horizontal = 12.dp, vertical = 8.dp).headingLabel(),
                style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            actions.forEach { action ->
                val tint = if (action.destructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
                CompositionLocalProvider(LocalContentColor provides tint) {
                    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp)
                        .clickable(role = Role.Button) { dismiss(); action.run() }.padding(horizontal = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        TldrIcon(action.icon)
                        Text(action.title, style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        }
    }
}
