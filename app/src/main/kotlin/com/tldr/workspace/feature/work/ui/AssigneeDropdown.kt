package com.tldr.workspace.feature.work.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.dp
import com.tldr.workspace.feature.chat.data.ChatMember
import com.tldr.workspace.feature.work.data.IssueDetails

/**
 * Displays an assignee and opens a dropdown containing current project members.
 * @param members Current roster, including the owner.
 * @param currentUid Signed-in account, labeled for easy self-assignment.
 * @param selectedLabel Current assignment or Unassigned.
 * @param enabled Whether changes are allowed.
 * @param rosterMessage Optional loading or connection feedback.
 * @param select Selects a member or clears the assignment.
 */
@Composable
internal fun AssigneeDropdown(
    members: List<ChatMember>,
    currentUid: String,
    selectedLabel: String,
    enabled: Boolean,
    rosterMessage: String?,
    select: (ChatMember?) -> Unit,
) {
    val names = remember(members, currentUid) {
        val duplicates = members.groupingBy { it.name.lowercase() }.eachCount()
        members.map { member ->
            when {
                member.uid == currentUid -> "${member.name} (you)"
                member.owner -> "${member.name} (owner)"
                (duplicates[member.name.lowercase()] ?: 0) > 1 || member.name.equals("Unassigned", ignoreCase = true) ->
                    "${member.name} · ${member.uid.takeLast(6)}"
                else -> member.name
            }
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        BoardMenu("Assignee · $selectedLabel", listOf("Unassigned") + names, enabled) { index ->
            if (index == 0) select(null) else members.getOrNull(index - 1)?.let(select)
        }
        if (rosterMessage != null) {
            Text(rosterMessage, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/**
 * Resolves a stored assignment against the roster while retaining legacy private assignments.
 * @param roster Current members, or null until the roster is ready.
 * @return Visible name or a label describing the current assignment.
 */
internal fun IssueDetails.assigneeLabel(roster: List<ChatMember>?): String = when {
    assigneeUid.isBlank() -> assignee.ifBlank { "Unassigned" }
    else -> roster?.firstOrNull { it.uid == assigneeUid }?.name
        ?: if (roster == null) assignee.ifBlank { "Assigned" } else "Former member"
}
