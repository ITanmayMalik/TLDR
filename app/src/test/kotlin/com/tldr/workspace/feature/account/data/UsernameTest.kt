package com.tldr.workspace.feature.account.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UsernameTest {
    /** Normalizes alternate capitalizations and surrounding spaces to the same username. */
    @Test
    fun normalizesToOneSpelling() {
        assertEquals("team_42", normalizeUsername("  TEAM_42 "))
        assertEquals("team_42", normalizeUsername("team_42"))
        assertEquals("123", normalizeUsername("123"))
    }

    /** Uses the same length and ASCII requirements as the Firestore registry. */
    @Test
    fun rejectsInvalidUsernames() {
        listOf("", "ab", "_team", "has spaces", "two-parts", "Jalapeño", "a/b", "a".repeat(25)).forEach {
            assertNull(it, normalizeUsername(it))
        }
        assertEquals("z".repeat(24), normalizeUsername("Z".repeat(24)))
    }
}
