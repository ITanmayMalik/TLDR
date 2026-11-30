package com.tldr.workspace.feature.chat.data

import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatVisibilityTest {
    private val t1 = Instant.parse("2026-11-29T10:00:00Z")
    private val t2 = Instant.parse("2026-11-29T10:05:00Z")
    private val t3 = Instant.parse("2026-11-29T10:10:00Z")

    /** Produces a deterministic 64-character lowercase hex document ID per thread. */
    @Test
    fun chatStateIdIsDeterministicHex() {
        val groupId = chatStateId("space-1", null)
        val directId = chatStateId("space-1", "a~b")
        assertEquals(64, groupId.length)
        assertTrue(groupId.matches(Regex("[a-f0-9]{64}")))
        assertEquals(groupId, chatStateId("space-1", null))
        assertTrue(groupId != directId)
    }

    /** Keeps archived threads archived until another participant sends a newer message. */
    @Test
    fun archivedThreadReopensOnlyWhenPeerMessages() {
        val state = UserChatState("space-1", null, archivedAt = t2, deletedAt = null)
        assertEquals(ChatVisibility.Archived, resolveChatVisibility(state, t1, "peer", "me"))
        assertEquals(ChatVisibility.Archived, resolveChatVisibility(state, t3, "me", "me"))
        assertEquals(ChatVisibility.Active, resolveChatVisibility(state, t3, "peer", "me"))
    }

    /** Hides deleted threads until a newer message arrives, then surfaces only newer messages. */
    @Test
    fun deletedThreadReopensWithIndependentHistory() {
        val state = UserChatState("space-1", "a~b", archivedAt = null, deletedAt = t2)
        assertEquals(ChatVisibility.Deleted, resolveChatVisibility(state, null, null, "me"))
        assertEquals(ChatVisibility.Deleted, resolveChatVisibility(state, t2, "peer", "me"))
        assertEquals(ChatVisibility.Active, resolveChatVisibility(state, t3, "peer", "me"))

        val messages = listOf(
            ChatMessage("m1", "peer", "Before delete", t1, pending = false),
            ChatMessage("m2", "me", "At delete boundary", t2, pending = false),
            ChatMessage("m3", "peer", "New message", t3, pending = false),
            ChatMessage("m4", "me", "Optimistic send", null, pending = true),
        )
        assertEquals(listOf("m3", "m4"), messages.visibleAfter(t2).map(ChatMessage::id))
    }
}
