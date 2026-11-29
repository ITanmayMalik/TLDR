package com.tldr.workspace.core.design

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

internal class MenuAction(val title: String, val run: () -> Unit)

/**
 * Places the heading and its most useful actions together, with room for long titles.
 * @param title Screen or section heading.
 * @param detail Supporting context, when needed.
 * @param actions Controls shown next to the heading.
 */
@Composable
internal fun ActionHeading(title: String, detail: String? = null, actions: @Composable RowScope.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        FlowRow(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.Start),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Box(Modifier.align(Alignment.CenterVertically)) { PageHeading(title) }
            Row(
                Modifier.align(Alignment.CenterVertically),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                content = actions,
            )
        }
        if (detail != null) Text(detail, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/**
 * Keeps secondary commands together behind a labeled overflow control.
 * @param label Accessible name of the menu.
 * @param enabled Whether the menu can be opened.
 * @param actions Commands in their display order.
 */
@Composable
internal fun ActionMenu(label: String, enabled: Boolean, actions: List<MenuAction>) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { expanded = true }, enabled = enabled, modifier = Modifier.accessibleLabel(label)) {
            TldrIcon(AppIcon.More)
        }
        DropdownMenu(expanded = expanded && enabled, onDismissRequest = { expanded = false }) {
            actions.forEach { action ->
                DropdownMenuItem(text = { Text(action.title) }, onClick = {
                    expanded = false
                    action.run()
                })
            }
        }
    }
}
