package com.tldr.workspace.feature.vault.data

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class VaultFileTest {
    /** Imports and exports only the requested environment with dotenv escaping intact. */
    @Test
    fun filesRoundTripAndRejectOversizedInput() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val file = File.createTempFile("vault-file-fixture-", ".env", context.cacheDir)
        try {
            val entries = listOf(
                Secret("one", "API_KEY", "example value\nsecond line", SecretEnvironment.Production),
                Secret("two", "EMPTY", "", SecretEnvironment.Production),
            )
            writeDotEnvFile(context.contentResolver, Uri.fromFile(file), entries)
            val text = readDotEnvFile(context.contentResolver, Uri.fromFile(file))
            val imported = parseDotEnv(text, SecretEnvironment.Production)
            assertEquals(entries.map(Secret::value), imported.map(SecretDraft::value))
            assertEquals(entries.map(Secret::label), imported.map(SecretDraft::label))
            file.writeText("A".repeat(65_537))
            val failure = runCatching { readDotEnvFile(context.contentResolver, Uri.fromFile(file)) }.exceptionOrNull()
            assertTrue(failure is IllegalArgumentException)
        } finally { file.delete() }
    }

    /** Validates the full export before opening its destination for writing. */
    @Test
    fun duplicateOrInvalidNamesLeaveDestinationUntouched() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val file = File.createTempFile("vault-file-fixture-", ".env", context.cacheDir)
        try {
            file.writeText("unchanged")
            val entry = Secret("one", "VALID", "example", SecretEnvironment.Development)
            val error = runCatching {
                writeDotEnvFile(context.contentResolver, Uri.fromFile(file), listOf(entry, entry.copy(id = "two")))
            }.exceptionOrNull()
            assertTrue(error is IllegalArgumentException)
            assertEquals("unchanged", file.readText())
            val invalid = runCatching {
                writeDotEnvFile(context.contentResolver, Uri.fromFile(file), listOf(entry.copy(label = "Invalid key")))
            }.exceptionOrNull()
            assertTrue(invalid is IllegalArgumentException)
            assertEquals("unchanged", file.readText())
        } finally { file.delete() }
    }
}
