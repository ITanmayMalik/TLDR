package com.tldr.workspace.feature.vault.data

import com.tldr.workspace.feature.projects.data.Project
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class VaultEnvironmentTest {
    /** Parses quoted values, empty assignments, and comments without treating hashes in quotes as comments. */
    @Test
    fun parsesDotEnvAssignments() {
        val source = """
            # Demo values
            export API_KEY="a b#c" # explanation
            EMPTY=
            URL=https://example.test/path#section
        """.trimIndent()

        assertEquals(
            listOf(
                SecretDraft(null, "API_KEY", "a b#c", SecretEnvironment.Staging),
                SecretDraft(null, "EMPTY", "", SecretEnvironment.Staging),
                SecretDraft(null, "URL", "https://example.test/path#section", SecretEnvironment.Staging),
            ),
            parseDotEnv(source, SecretEnvironment.Staging),
        )
    }

    /** Keeps clipboard formatting reversible for escapes and rejects labels unsuitable for dotenv. */
    @Test
    fun formatsDotEnvAssignments() {
        val value = "line one\n${'$'}token\\x\""
        val secret = Secret("id", "PROJECT_API", value, SecretEnvironment.Production)
        val exported = checkNotNull(secret.asDotEnv())
        assertEquals(value, parseDotEnv(exported, SecretEnvironment.Production).single().value)
        assertNull(secret.copy(label = "Project API").asDotEnv())
    }

    /** Reports bad lines without returning a partial batch or echoing the pasted secret. */
    @Test
    fun rejectsMalformedOrRepeatedAssignments() {
        val duplicate = assertThrows(IllegalArgumentException::class.java) {
            parseDotEnv("KEY=one\nKEY=two", SecretEnvironment.Development)
        }
        assertEquals("Line 2 repeats a variable in this block.", duplicate.message)
        val malformed = assertThrows(IllegalArgumentException::class.java) {
            parseDotEnv("KEY=\"unfinished", SecretEnvironment.Development)
        }
        assertEquals("Check the quotes on line 1.", malformed.message)
    }

    /** Round-trips empty dotenv assignments through the existing encrypted transfer format. */
    @Test
    fun transfersEmptyValue() {
        val password = "Vault transfer fixture".toCharArray()
        try {
            val entry = JSONObject().put("name", "EMPTY").put("value", "")
            val encoded = VaultStore.export(entry, password)
            val restored = VaultStore.importTransfer(encoded, password)
            assertEquals("EMPTY", restored.getString("name"))
            assertEquals("", restored.getString("value"))
        } finally {
            password.fill('\u0000')
        }
    }

    /** Reads legacy entries and encrypts new metadata without rewriting or losing the old secret. */
    @Test
    fun preservesLegacyVaultWhileAddingEnvironment() {
        val password = "Legacy secret test example".toCharArray()
        try {
            val legacy = VaultCrypto.encrypt(password, "legacy-project", """[{"id":"base","name":"API_KEY","value":"dev"}]""")
            val added = listOf(SecretDraft(null, "API_KEY", "stage", SecretEnvironment.Staging))
            val saved = VaultStore.write("legacy-project", legacy, password, added)
            val entries = VaultStore.unlock("legacy-project", saved.envelope, password).entries
            assertEquals("base", entries.first().getString("id"))
            assertEquals("dev", entries.first().getString("value"))
            assertEquals("Staging", entries.last().getString("environment"))
            assertEquals("stage", entries.last().getString("value"))
            val duplicate = listOf(SecretDraft(null, "API_KEY", "overwrite", SecretEnvironment.Development))
            assertThrows(IllegalArgumentException::class.java) {
                VaultStore.write("legacy-project", saved.envelope, password, duplicate)
            }
        } finally {
            password.fill('\u0000')
        }
    }
}
