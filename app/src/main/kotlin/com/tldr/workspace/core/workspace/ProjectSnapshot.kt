package com.tldr.workspace.core.workspace

import com.tldr.workspace.feature.drafts.data.readConversations
import com.tldr.workspace.feature.notes.data.readNotes
import com.tldr.workspace.feature.projects.data.DEMO_ID
import com.tldr.workspace.feature.projects.data.Project
import com.tldr.workspace.feature.work.data.readSprints
import com.tldr.workspace.feature.work.data.readTasks
import com.tldr.workspace.feature.work.data.readWorkActivity
import org.json.JSONObject

/**
 * Assembles the workspace-facing snapshot from project feature records.
 * @return The project, its saved content, and encrypted vault availability.
 */
internal fun JSONObject.toProject(): Project {
    val tasks = readTasks()
    val vault = value("vault")
    val revision = if (vault.isEmpty()) "" else java.security.MessageDigest.getInstance("SHA-256")
        .digest(vault.toByteArray()).joinToString("") { "%02x".format(it) }
    return Project(
        value("id"), value("name"), readNotes(), tasks, readSprints(tasks), readConversations(),
        value("vault").isNotEmpty(), readWorkActivity(), optBoolean("demo") || value("id") == DEMO_ID,
        revision,
    )
}
