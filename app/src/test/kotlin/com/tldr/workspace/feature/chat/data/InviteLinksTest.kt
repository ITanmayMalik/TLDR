package com.tldr.workspace.feature.chat.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class InviteLinksTest {
    private val sampleUuid = "123e4567-e89b-12d3-a456-426614174000"

    /** Accepts canonical lowercase UUIDs as well as uppercase codes with surrounding whitespace. */
    @Test
    fun parsesRawAndUppercaseUuids() {
        assertEquals(sampleUuid, parseInviteCode(sampleUuid))
        assertEquals(sampleUuid, parseInviteCode("  ${sampleUuid.uppercase()} \n"))
    }

    /** Extracts the invite code from a full Bulletin join URL or shared invite message text. */
    @Test
    fun parsesJoinUrlAndSharedMessageText() {
        assertEquals(sampleUuid, parseInviteCode("https://$INVITE_HOST/join?code=${sampleUuid.uppercase()}"))
        assertEquals(
            sampleUuid,
            parseInviteCode("Join my project in Bulletin. https://$INVITE_HOST/join?code=$sampleUuid."),
        )
    }

    /** Rejects unrelated hosts, non-join paths, and malformed invitation codes. */
    @Test
    fun rejectsWrongHostPathAndMalformedCodes() {
        assertNull(parseInviteCode("https://example.com/join?code=$sampleUuid"))
        assertNull(parseInviteCode("https://$INVITE_HOST/other?code=$sampleUuid"))
        assertNull(parseInviteCode("https://$INVITE_HOST/join?code=not-a-uuid"))
        assertNull(parseInviteCode("not-a-uuid"))
        assertNull(parseInviteCode(""))
    }
}
