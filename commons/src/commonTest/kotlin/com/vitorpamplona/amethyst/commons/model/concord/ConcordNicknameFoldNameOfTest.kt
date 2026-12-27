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
package com.vitorpamplona.amethyst.commons.model.concord

import com.vitorpamplona.quartz.concord.cord04Roles.timeouts.ConcordTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * A row that names one author (a channel's last-message preview) reads that member's nickname out of
 * the fold the way the chat does ([ConcordNicknameFold.at]). The channel list showed the profile name
 * ("Lab A3: …") where the chat showed the Concord nickname (interop lab, round 5).
 */
class ConcordNicknameFoldNameOfTest {
    private val ar1 = "a".repeat(64)
    private val ar2 = "b".repeat(64)
    private val ar3 = "c".repeat(64)
    private val timeout = ConcordTimeout(target = ar2, author = ar1, fromSecs = 100, untilSecs = 200, ms = 100_000, rumorId = "d".repeat(64))

    private val fold =
        ConcordNicknameFold(
            silenced = mapOf(ar1 to "AR1 Nick", ar2 to "AR2 ModNick"),
            open = mapOf(ar1 to "AR1 Nick", ar2 to "AR2 Own"),
            timeouts = mapOf(ar2 to timeout),
        )

    @Test
    fun nameOfMatchesTheFullFoldAtEveryTime() {
        for (now in listOf(50L, 150L, 250L)) {
            val all = fold.at(now)
            for (member in listOf(ar1, ar2, ar3)) assertEquals(all[member], fold.nameOf(member, now), "$member at $now")
        }
    }

    @Test
    fun aTimedOutMembersOwnNicknameIsSilencedUntilItEnds() {
        assertEquals("AR2 ModNick", fold.nameOf(ar2, 150))
        assertEquals("AR2 Own", fold.nameOf(ar2, 250))
    }

    @Test
    fun theKeyIsReadInLowerCaseAndAnUnnamedMemberHasNone() {
        assertEquals("AR1 Nick", fold.nameOf(ar1.uppercase(), 150))
        assertNull(fold.nameOf(ar3, 150))
        assertNull(ConcordNicknameFold.EMPTY.nameOf(ar1, 150))
    }
}
