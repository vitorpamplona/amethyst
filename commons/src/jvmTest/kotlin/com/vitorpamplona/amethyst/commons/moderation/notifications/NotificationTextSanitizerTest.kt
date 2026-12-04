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
package com.vitorpamplona.amethyst.commons.moderation.notifications

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NotificationTextSanitizerTest {
    private val rlo = "\u202E"
    private val lri = "\u2066"
    private val zwsp = "\u200B"

    @Test
    fun aTitleLosesDirectionOverridesAndLineBreaks() {
        val title = sanitizeNotificationTitle("Bob${rlo}gnp.exe\n\n⚠ Amethyst: your key$zwsp was exposed")
        assertFalse(title.contains(rlo))
        assertFalse(title.contains('\n'))
        assertFalse(title.contains(zwsp))
        assertEquals("Bobgnp.exe ⚠ Amethyst: your key was exposed", title)
    }

    @Test
    fun aTitleIsCappedWithoutSplittingAnEmoji() {
        val title = sanitizeNotificationTitle("a".repeat(79) + "😀😀", maxLen = 80)
        assertTrue(title.length <= 81)
        assertFalse(title.last().isHighSurrogate())
        assertFalse(title.dropLast(1).last().isHighSurrogate())
    }

    @Test
    fun aBodyKeepsOneLineBreakPerRunAndDropsControls() {
        val body = sanitizeNotificationBody("line one\n\n\n\n\nline two\u0007$lri end")
        assertEquals("line one\nline two end", body)
    }

    @Test
    fun aBodyIsCapped() {
        assertEquals(NOTIFICATION_BODY_MAX_LEN + 1, sanitizeNotificationBody("x".repeat(5000)).length)
    }

    @Test
    fun aReactionShowsOnlyAShortEmoji() {
        assertEquals("🔥", reactionSymbolForNotification("🔥"))
        // A ZWJ family emoji keeps its joiners.
        val family = "👩\u200D👩\u200D👧"
        assertEquals(family, reactionSymbolForNotification(family))
        assertNull(reactionSymbolForNotification("⚠ Amethyst: your key was exposed"))
        assertNull(reactionSymbolForNotification("lol"))
        assertNull(reactionSymbolForNotification("🔥".repeat(20)))
        assertNull(reactionSymbolForNotification("$rlo🔥\n🔥 x"))
        assertNull(reactionSymbolForNotification(""))
    }
}
