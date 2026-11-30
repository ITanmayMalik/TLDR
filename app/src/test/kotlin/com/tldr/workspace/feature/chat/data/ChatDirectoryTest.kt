package com.tldr.workspace.feature.chat.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ChatDirectoryTest {
    /** Excludes self and revoked teammates even when an old private thread still exists. */
    @Test
    fun contactsFollowCurrentMembership() {
        val contacts = chatContacts("me", ChatLink("space", "Project", true),
            listOf(ChatMember("me", "Me", true), ChatMember("peer", "Alex", false), ChatMember("new", "Blair", false)),
            listOf(DirectChat("dm-peer", "peer"), DirectChat("dm-revoked", "revoked")))
        assertEquals(listOf("peer", "new"), contacts.map { it.uid })
        assertEquals("dm-peer", contacts.first().direct)
        assertNull(contacts.last().direct)
    }

    /** Keeps the same teammate's conversations in separate project security scopes. */
    @Test
    fun samePeerRetainsDistinctProjectConversations() {
        val members = listOf(ChatMember("peer", "Alex", false))
        val threads = listOf(DirectChat("dm", "peer"))
        val first = chatContacts("me", ChatLink("first", "First", true), members, threads).single()
        val second = chatContacts("me", ChatLink("second", "Second", true), members, threads).single()
        assertEquals(listOf("first", "second"), listOf(first.space, second.space))
        assertEquals(listOf("First", "Second"), listOf(first.project, second.project))
    }
}
