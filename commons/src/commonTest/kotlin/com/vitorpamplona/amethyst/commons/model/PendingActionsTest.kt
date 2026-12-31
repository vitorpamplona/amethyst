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
package com.vitorpamplona.amethyst.commons.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PendingActionsTest {
    private val like = PendingActions.Key.React("a".repeat(64))

    @Test
    fun whatTheButtonsReadFollowsEveryStep() {
        val pending = PendingActions()
        assertNull(pending.entryShown(like))

        val entry = pending.begin(like, "+")!!
        assertEquals(entry, pending.entryShown(like))

        val finished = pending.succeeded(like, entry)!!
        assertEquals(finished, pending.entryShown(like))

        pending.forget(like, finished)
        assertNull(pending.entryShown(like))
    }

    @Test
    fun theTapShowsBeforeTheCacheKnows() {
        val pending = PendingActions()
        pending.begin(like, "+")

        assertEquals("+", PendingActions.shown(null as String?, pending.entryNow(like)))
    }

    @Test
    fun aSecondTapWhileSigningIsRefused() {
        val pending = PendingActions()
        assertNotNull(pending.begin(like, "+"))

        assertNull(pending.begin(like, null), "nothing may be signed twice")
        assertEquals("+", pending.entryNow(like)?.target)
    }

    @Test
    fun aFailureShowsTheCacheAgain() {
        val pending = PendingActions()
        val entry = pending.begin(like, "+")!!

        pending.failed(like, entry)

        assertNull(pending.entryNow(like))
        assertEquals(null, PendingActions.shown(null as String?, pending.entryNow(like)))
    }

    @Test
    fun aDoneActionHoldsUntilTheCacheAgrees() {
        val pending = PendingActions()
        val entry = pending.begin(like, "+")!!
        pending.succeeded(like, entry)

        assertEquals("+", PendingActions.shown(null as String?, pending.entryNow(like)), "the consume has not reached the observer yet")
        assertEquals("+", PendingActions.shown("+", pending.entryNow(like)))
    }

    @Test
    fun aQueuedEditReplacesTheRunningOne() {
        val pending = PendingActions()
        val status = PendingActions.Key.Answer("status:new")
        val first = pending.begin(status, "one")!!
        val second = assertNotNull(pending.begin(status, "two", replaceRunning = true))

        assertEquals("two", pending.entryNow(status)?.target)
        pending.failed(status, first)
        assertEquals("two", pending.entryNow(status)?.target, "the older edit's failure settles nothing")
        assertNull(pending.succeeded(status, first))
        assertNotNull(pending.succeeded(status, second))
    }

    @Test
    fun aDoneActionAcceptsTheNextTap() {
        val pending = PendingActions()
        val entry = pending.begin(like, "+")!!
        pending.succeeded(like, entry)

        assertNotNull(pending.begin(like, null), "an unlike right after the like went through")
    }

    @Test
    fun anOldTimerDoesNotDropANewerTap() {
        val pending = PendingActions()
        val first = pending.begin(like, "+")!!
        val firstDone = pending.succeeded(like, first)!!
        val second = pending.begin(like, null)!!

        pending.forget(like, firstDone)

        assertTrue(pending.entryNow(like) === second)
    }

    @Test
    fun countsMoveOnlyWhileTheCacheDisagrees() {
        assertEquals(1, PendingActions.countDelta(observedOn = false, shownOn = true))
        assertEquals(-1, PendingActions.countDelta(observedOn = true, shownOn = false))
        assertEquals(0, PendingActions.countDelta(observedOn = true, shownOn = true), "no double count once the like lands")
        assertEquals(0, PendingActions.countDelta(observedOn = false, shownOn = false))
    }

    @Test
    fun otherTargetsAreUntouched() {
        val pending = PendingActions()
        pending.begin(like, "+")

        assertNull(pending.entryNow(PendingActions.Key.React("b".repeat(64))))
        assertNull(pending.entryNow(PendingActions.Key.Boost("a".repeat(64))))
    }
}
