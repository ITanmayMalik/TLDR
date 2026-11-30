package com.tldr.workspace.feature.vault.data

import android.content.ContentResolver
import android.net.Uri
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Reads a selected UTF-8 dotenv file within the import size limit.
 * @param resolver Android document access.
 * @param uri User-selected document.
 * @return Dotenv source suitable for the existing atomic parser.
 */
internal suspend fun readDotEnvFile(resolver: ContentResolver, uri: Uri): String = withContext(Dispatchers.IO) {
    val bytes = requireNotNull(resolver.openInputStream(uri)).use { input ->
        val output = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(4096)
        try {
            while (output.size() <= 65_536) {
                val count = input.read(buffer, 0, minOf(buffer.size, 65_537 - output.size()))
                if (count < 0) break
                output.write(buffer, 0, count)
            }
            output.toByteArray()
        } finally { buffer.fill(0) }
    }
    try {
        require(bytes.size <= 65_536) { "Choose a .env file under 64 KB." }
        Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString()
    } finally { bytes.fill(0) }
}

/**
 * Validates and exports all selected environment entries in a round-trippable dotenv file.
 * @param resolver Android document access.
 * @param uri Destination chosen by the user.
 * @param secrets Current vault entries in the selected environment.
 */
internal suspend fun writeDotEnvFile(resolver: ContentResolver, uri: Uri, secrets: List<Secret>) = withContext(Dispatchers.IO) {
    require(secrets.isNotEmpty()) { "This environment has no secrets to export." }
    val names = secrets.map(Secret::label)
    require(names.distinct().size == names.size) { "Rename duplicate keys before exporting." }
    val lines = secrets.map { requireNotNull(it.asDotEnv()) { "Rename keys to valid environment variable names before exporting." } }
    val bytes = (lines.joinToString("\n") + "\n").toByteArray()
    try { requireNotNull(resolver.openOutputStream(uri, "wt")).use { it.write(bytes) } }
    finally { bytes.fill(0) }
}
