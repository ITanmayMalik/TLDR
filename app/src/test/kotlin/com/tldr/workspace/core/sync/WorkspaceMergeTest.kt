package com.tldr.workspace.core.sync

import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkspaceMergeTest {
    /** A fresh installation restores both the workspace and the account attribution name. */
    @Test fun restoresAccount() {
        val cloud = WorkspaceDocument("""[{"id":"p","name":"Apollo"}]""", "Maya")
        val restored = mergeWorkspace(null, WorkspaceDocument("[]", ""), cloud)
        assertTrue(restored.document.sameData(cloud))
        assertEquals(0, restored.conflicts)
    }

    /** Concurrent edits to separate records or fields remain present after reconciliation. */
    @Test fun retainsIndependentEdits() {
        val base = WorkspaceDocument("""[{"id":"p","notes":[{"id":"n","name":"Title","body":"old"}]}]""", "Maya")
        val local = WorkspaceDocument(
            """[{"id":"p","notes":[{"id":"n","name":"Title","body":"new"},{"id":"local","name":"One"}]}]""", "Maya",
        )
        val remote = WorkspaceDocument(
            """[{"id":"p","notes":[{"id":"n","name":"New title","body":"old"},{"id":"remote","name":"Two"}]}]""", "Maya",
        )
        val result = mergeWorkspace(base, local, remote)
        val notes = JSONArray(result.document.projects).getJSONObject(0).getJSONArray("notes")
        assertEquals(3, notes.length())
        assertEquals("New title", notes.getJSONObject(0).getString("name"))
        assertEquals("new", notes.getJSONObject(0).getString("body"))
        assertEquals(0, result.conflicts)
    }

    /** An older edit on another device cannot recreate a deleted note or remove a new sibling. */
    @Test fun keepsNoteDeletionDuringConcurrentEdit() {
        val base = WorkspaceDocument("""[{"id":"p","notes":[{"id":"old","body":"original"}]}]""", "")
        val local = WorkspaceDocument("""[{"id":"p","notes":[{"id":"old","body":"edited"},{"id":"new"}]}]""", "")
        val remote = WorkspaceDocument("""[{"id":"p","notes":[]}]""", "")
        val result = mergeWorkspace(base, local, remote)
        val notes = JSONArray(result.document.projects).getJSONObject(0).getJSONArray("notes")
        assertEquals(1, notes.length())
        assertEquals("new", notes.getJSONObject(0).getString("id"))
    }

    /** Distinct encrypted envelopes are treated as whole values and reported for archival. */
    @Test fun reportsCompetingVaultEdits() {
        val base = WorkspaceDocument("""[{"id":"p","vault":"baseline envelope"}]""", "")
        val local = WorkspaceDocument("""[{"id":"p","vault":"local envelope"}]""", "")
        val remote = WorkspaceDocument("""[{"id":"p","vault":"remote envelope"}]""", "")
        val result = mergeWorkspace(base, local, remote)
        assertEquals(1, result.conflicts)
        assertTrue(result.document.sameData(local))
    }

    /** Unique work keys and valid comment positions survive concurrent edits. */
    @Test fun repairsDerivedIdentifiers() {
        val base = WorkspaceDocument("""[{"id":"p","notes":[{"id":"n","body":"quote"}]}]""", "")
        val local = WorkspaceDocument(
            """[{"id":"p","notes":[{"id":"n","body":"quote","comments":[{"id":"c","quote":"quote","start":0}]}],"tasks":[{"id":"a","issueNumber":1}]}]""",
            "",
        )
        val remote = WorkspaceDocument(
            """[{"id":"p","notes":[{"id":"n","body":"new quote"}],"tasks":[{"id":"b","issueNumber":1}]}]""", "",
        )
        val project = JSONArray(mergeWorkspace(base, local, remote).document.projects).getJSONObject(0)
        assertEquals(2, project.getJSONArray("tasks").getJSONObject(1).getInt("issueNumber"))
        val comment = project.getJSONArray("notes").getJSONObject(0).getJSONArray("comments").getJSONObject(0)
        assertEquals(4, comment.getInt("start"))
    }
}
