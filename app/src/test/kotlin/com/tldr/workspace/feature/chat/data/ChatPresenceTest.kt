package com.tldr.workspace.feature.chat.data

import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Test

class ChatPresenceTest {
    private val t1 = Instant.parse("2026-11-29T10:00:00Z")
    private val t2 = Instant.parse("2026-11-29T10:00:05Z")
    private val t3 = Instant.parse("2026-11-29T10:00:10Z")
    private val tStale = Instant.parse("2026-11-29T09:59:45Z")

    /** Excludes self and expired typing timestamps while keeping active peer typers sorted. */
    @Test
    fun activeTypersFiltersSelfAndStaleEntries() {
        val presence = mapOf(
            "me" to ThreadPresence("me", typingAt = t2, readAt = t2),
            "peer-b" to ThreadPresence("peer-b", typingAt = t1, readAt = null),
            "peer-a" to ThreadPresence("peer-a", typingAt = t2, readAt = null),
            "peer-stale" to ThreadPresence("peer-stale", typingAt = tStale, readAt = null),
        )
        assertEquals(listOf("peer-a", "peer-b"), activeTypers(presence, "me", t2))
        assertEquals(listOf("peer-a"), activeTypers(presence, "me", t3))
    }

    /** Resolves Sending, Sent, ReadSome, and ReadAll receipts accurately for DMs and groups. */
    @Test
    fun resolvesDeliveryAndReadReceipts() {
        val sending = ChatMessage("m0", "me", "Pending", null, pending = true)
        assertEquals(MessageReceipt.Sending, resolveMessageReceipt(sending, setOf("alex"), emptyMap()))

        val delivered = ChatMessage("m1", "me", "Hello", t2, pending = false)
        val noReads = mapOf("alex" to ThreadPresence("alex", null, t1))
        assertEquals(MessageReceipt.Sent, resolveMessageReceipt(delivered, setOf("alex", "blair"), noReads))

        val oneRead = mapOf("alex" to ThreadPresence("alex", null, t2), "blair" to ThreadPresence("blair", null, t1))
        assertEquals(MessageReceipt.ReadSome(listOf("alex")), resolveMessageReceipt(delivered, setOf("alex", "blair"), oneRead))
        assertEquals(MessageReceipt.ReadAll(listOf("alex")), resolveMessageReceipt(delivered, setOf("alex"), oneRead))

        val bothRead = mapOf("alex" to ThreadPresence("alex", null, t2), "blair" to ThreadPresence("blair", null, t3))
        assertEquals(
            MessageReceipt.ReadAll(listOf("alex", "blair")),
            resolveMessageReceipt(delivered, setOf("alex", "blair"), bothRead),
        )
    }

    /** Formats receipt and typing labels for both direct messages and group chats. */
    @Test
    fun formatsReceiptAndTypingLabels() {
        val names = mapOf("a" to "Alex", "b" to "Blair", "c" to "Casey", "d" to "Drew")
        val lookup: (String) -> String = { names[it] ?: it }

        assertEquals("Sending…", formatReceiptLabel(MessageReceipt.Sending, false, lookup))
        assertEquals("Sent", formatReceiptLabel(MessageReceipt.Sent, true, lookup))
        assertEquals("Read", formatReceiptLabel(MessageReceipt.ReadAll(listOf("a")), false, lookup))
        assertEquals("Read by all", formatReceiptLabel(MessageReceipt.ReadAll(listOf("a", "b")), true, lookup))
        assertEquals("Read by Alex", formatReceiptLabel(MessageReceipt.ReadSome(listOf("a")), true, lookup))
        assertEquals("Read by Alex, Blair", formatReceiptLabel(MessageReceipt.ReadSome(listOf("a", "b")), true, lookup))
        assertEquals("Read by Alex and 2 others", formatReceiptLabel(MessageReceipt.ReadSome(listOf("a", "b", "c")), true, lookup))

        assertEquals("", formatTypingLabel(emptyList(), true, lookup))
        assertEquals("Typing", formatTypingLabel(listOf("a"), false, lookup))
        assertEquals("Alex is typing", formatTypingLabel(listOf("a"), true, lookup))
        assertEquals("Alex and Blair are typing", formatTypingLabel(listOf("a", "b"), true, lookup))
        assertEquals("Alex and 2 others are typing", formatTypingLabel(listOf("a", "b", "c"), true, lookup))
    }
}
