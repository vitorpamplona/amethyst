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

/** The KeyPackage refresher's sleep ([AccountMarmotActions.keyPackageRefreshWaitMs]) never lets it spin. */
class MarmotKeyPackageRefreshWaitTest {
    private val now = 1_800_000_000L
    private val hour = 60 * 60_000L

    @Test
    fun nothingToRefreshWaitsALook() = assertEquals(hour, AccountMarmotActions.keyPackageRefreshWaitMs(null, now, refreshedLastPass = false))

    @Test
    fun aFutureDueTimeIsWaitedFor() = assertEquals(120_000L, AccountMarmotActions.keyPackageRefreshWaitMs(now + 120, now, refreshedLastPass = true))

    @Test
    fun aDueTimeFarAwayWaitsAtMostALook() = assertEquals(hour, AccountMarmotActions.keyPackageRefreshWaitMs(now + 7 * 86_400, now, refreshedLastPass = false))

    @Test
    fun aPastDueTimeRunsAtOnceTheFirstTime() = assertEquals(0L, AccountMarmotActions.keyPackageRefreshWaitMs(now - 10, now, refreshedLastPass = true))

    @Test
    fun aPastDueTimeThatAPassLeftThereWaitsTheRetry() =
        // A dropped suite's slot, a read-only account or no relays: the pass refreshed nothing.
        assertEquals(30_000L, AccountMarmotActions.keyPackageRefreshWaitMs(now - 10, now, refreshedLastPass = false))
}
