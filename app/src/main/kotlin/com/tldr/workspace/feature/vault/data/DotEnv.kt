package com.tldr.workspace.feature.vault.data

private val variableName = Regex("[A-Za-z_][A-Za-z0-9_]*")
private val plainValue = Regex("[A-Za-z0-9._/:@%+,-]*")
private val comment = Regex("""\s+#""")

/**
 * Reads dotenv assignments into a single vault batch.
 * @param document Imported dotenv source.
 * @param environment Destination for the entries.
 * @return Parsed entries in source order.
 */
internal fun parseDotEnv(document: String, environment: SecretEnvironment): List<SecretDraft> {
    require(document.length <= 65_536) { "Use a .env block under 64 KB." }
    val seen = mutableSetOf<String>()
    val drafts = mutableListOf<SecretDraft>()
    for ((index, line) in document.removePrefix("\uFEFF").lineSequence().withIndex()) {
        val assignment = line.trimStart().removePrefix("export ")
        if (assignment.isBlank() || assignment.startsWith("#")) continue
        val name = assignment.substringBefore('=').trim()
        require('=' in assignment && variableName.matches(name)) { "Line ${index + 1} needs a valid KEY=VALUE pair." }
        require(seen.add(name)) { "Line ${index + 1} repeats a variable in this block." }
        val raw = assignment.substringAfter('=').trim()
        val value = when {
            raw.startsWith('"') || raw.startsWith('\'') -> readQuotedValue(raw, index + 1)
            raw.startsWith("#") -> ""
            else -> raw.substring(0, comment.find(raw)?.range?.first ?: raw.length).trimEnd()
        }
        drafts += SecretDraft(null, name, value, environment)
    }
    require(drafts.isNotEmpty()) { "No variables were found in the .env block." }
    return drafts
}

/**
 * Formats a secret as one pasteable dotenv assignment.
 * @receiver The vault entry.
 * @return A single line, or null if the label is not a valid variable name.
 */
internal fun Secret.asDotEnv(): String? {
    if (!supportsDotEnv()) return null
    val escaped = if (plainValue.matches(value)) value else {
        "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"")
            .replace("\n", "\\n").replace("\r", "\\r").replace("\t", "\\t")
            .replace("$", "\\$") + "\""
    }
    return "$label=$escaped"
}

/**
 * Checks whether the entry label can be used as a dotenv variable name.
 * @return Whether the label fits shell-compatible variable naming.
 */
internal fun Secret.supportsDotEnv(): Boolean = variableName.matches(label)

/**
 * Reads a quoted dotenv value and an optional trailing comment.
 * @param raw Quoted value from a single assignment.
 * @param lineNumber Source line number for validation errors.
 * @return Text inside the quotes.
 */
private fun readQuotedValue(raw: String, lineNumber: Int): String {
    val delimiter = raw.first()
    val allowsEscapes = delimiter == '"'
    var index = 1
    while (index < raw.length) {
        when {
            raw[index] == delimiter -> {
                val suffix = raw.substring(index + 1).trim()
                require(suffix.isEmpty() || suffix.startsWith('#')) { "Check the quotes on line $lineNumber." }
                val value = raw.substring(1, index)
                return if (allowsEscapes) unescape(value) else value
            }
            allowsEscapes && raw[index] == '\\' -> index += 2
            else -> index++
        }
    }
    throw IllegalArgumentException("Check the quotes on line $lineNumber.")
}

/**
 * Decodes common escapes from a double-quoted dotenv value.
 * @param value Unquoted text containing escape sequences.
 * @return The decoded text.
 */
private fun unescape(value: String): String = buildString {
    var index = 0
    while (index < value.length) {
        val character = value[index++]
        if (character != '\\' || index >= value.length) {
            append(character)
            continue
        }
        when (val next = value[index++]) {
            'n' -> append('\n')
            'r' -> append('\r')
            't' -> append('\t')
            '\\', '"', '$' -> append(next)
            else -> append('\\').append(next)
        }
    }
}
