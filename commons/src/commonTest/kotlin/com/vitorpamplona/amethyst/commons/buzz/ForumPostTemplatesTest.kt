/*
 * Copyright (c) 2025 Vitor Pamplona
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy of
 * this software and associated documentation files (the "Software"), to deal in
 * the Software without restriction, including without limitation the rights to use,
 * copy, modify, merge, publish, distribute, sublicense, and/or sell copies of the
 * Software, and to permit persons to whom the Software is furnished to do so,
 * subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY, FITNESS
 * FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE AUTHORS OR
 * COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER LIABILITY, WHETHER IN
 * AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM, OUT OF OR IN CONNECTION
 * WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE SOFTWARE.
 */
package com.vitorpamplona.amethyst.commons.buzz

import com.vitorpamplona.amethyst.commons.buzz.actions.ForumPostTemplates
import com.vitorpamplona.quartz.buzz.forum.ForumPostEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The forum posts the app's Buzz forum composer builds. */
class ForumPostTemplatesTest {
    private val friend = "2".repeat(64)

    @Test
    fun aPostIsScopedToItsChannelAndNamesItsMentions() {
        val template = ForumPostTemplates.forumPost("channel-1", "  hello nostr:npub  ", mentions = listOf(friend))!!
        assertEquals(ForumPostEvent.KIND, template.kind)
        assertEquals("hello nostr:npub", template.content)
        assertTrue(template.tags.any { it[0] == "h" && it[1] == "channel-1" })
        assertTrue(template.tags.any { it[0] == "p" && it[1] == friend })
        assertTrue(template.tags.none { it[0] == "content-warning" || it[0] == "expiration" })
    }

    @Test
    fun aBlankBodyIsNoPost() {
        assertNull(ForumPostTemplates.forumPost("channel-1", "   "))
    }

    @Test
    fun aPostCarriesItsContentWarningAndExpiration() {
        val template =
            ForumPostTemplates.forumPost(
                "channel-1",
                "spoilers ahead",
                contentWarning = "spoiler",
                expiration = 1_900_000_000L,
            )!!
        assertTrue(template.tags.any { it[0] == "content-warning" && it[1] == "spoiler" })
        assertTrue(template.tags.any { it[0] == "expiration" && it[1] == "1900000000" })
    }
}
