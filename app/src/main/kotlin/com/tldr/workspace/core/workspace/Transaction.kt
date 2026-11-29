package com.tldr.workspace.core.workspace

import org.json.JSONArray
import org.json.JSONObject

/** Gives feature writes access to the same private workspace snapshot in a Room commit. */
internal class Transaction(private val projects: JSONArray) {
    /**
     * Looks up a project in the transaction's private snapshot.
     * @param id Stable project ID.
     * @return Saved project or an error if it has disappeared.
     */
    fun project(id: String): JSONObject = projects.requireItem(id)

    /**
     * Checks whether a project already exists in the transaction.
     * @param id Stable project ID.
     * @return Whether the project is present.
     */
    fun hasProject(id: String): Boolean = projects.objects().any { it.value("id") == id }

    /**
     * Adds a prepared project to the transaction.
     * @param project Project JSON maintained by the projects feature.
     */
    fun addProject(project: JSONObject) {
        projects.put(project)
    }

    /**
     * Removes the named project from this account's workspace.
     * @param id Stable project ID.
     * @param confirmation Exact saved project name.
     */
    fun deleteProject(id: String, confirmation: String) {
        if (!hasProject(id)) return
        require(project(id).value("name") == confirmation) { "Type the exact project name to confirm." }
        projects.removeItem(id)
    }

    /** @return The existing sample project's ID, including the original sample format. */
    fun demoId(): String? = projects.objects().firstOrNull {
        it.optBoolean("demo") || it.value("id") == com.tldr.workspace.feature.projects.data.DEMO_ID
    }?.value("id")
}
