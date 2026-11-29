package com.tldr.workspace.feature.projects.data

import com.tldr.workspace.core.workspace.Transaction
import com.tldr.workspace.core.workspace.item
import com.tldr.workspace.core.workspace.value
import java.util.UUID

/**
 * Seeds or reopens the sample workspace using only demo data.
 * @return Stable demo project ID.
 */
internal fun Transaction.openDemo(): String {
    return demoId() ?: UUID.randomUUID().toString().also { addProject(demoProject(it)) }
}

/**
 * Creates a project.
 * @param name Project title.
 * @return Stable project ID.
 */
internal fun Transaction.createProject(name: String): String = item(name.trim()).also { addProject(it) }.value("id")
