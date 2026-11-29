package com.tldr.workspace.core.workspace

import android.content.Context
import android.util.AtomicFile
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

internal class Workspace(context: Context) {
    private val file = AtomicFile(File(context.filesDir, "workspace.json"))
    val projects = try {
        JSONArray(file.readFully().toString(Charsets.UTF_8))
    } catch (missing: FileNotFoundException) {
        if (file.baseFile.exists()) throw missing
        JSONArray()
    }

}

/**
 * Creates a workspace record with a random identifier.
 *
 * @param name Display name for the record.
 * @return The new JSON record.
 */
internal fun item(name: String) = JSONObject().put("id", UUID.randomUUID().toString()).put("name", name)
/**
 * Gets or initializes a named collection on this record.
 *
 * @param key Storage key for the collection.
 * @return The collection attached to this record.
 */
internal fun JSONObject.items(key: String): JSONArray = optJSONArray(key) ?: JSONArray().also { put(key, it) }
/**
 * Reads the object records from a JSON collection.
 *
 * @return The object records in storage order.
 */
internal fun JSONArray.objects(): List<JSONObject> = (0 until length()).mapNotNull(::optJSONObject)


/**
 * Reads a string from a possibly absent record.
 *
 * @param key Field to read.
 * @return The stored string, or an empty string if it is absent.
 */
internal fun JSONObject?.value(key: String): String = this?.optString(key).orEmpty()

/**
 * Resolves a stable ID or reports that the record has disappeared.
 * @param id Stable record ID.
 * @return The matching JSON record.
 */
internal fun JSONArray.requireItem(id: String): JSONObject =
    objects().firstOrNull { it.value("id") == id } ?: throw IOException("This item is no longer available.")

/**
 * Removes the record with the supplied stable ID.
 * @param id ID of the record to remove.
 * @return Whether a record was present.
 */
internal fun JSONArray.removeItem(id: String): Boolean {
    val index = (0 until length()).firstOrNull { optJSONObject(it).value("id") == id } ?: return false
    remove(index)
    return true
}
