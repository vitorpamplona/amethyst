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
package com.vitorpamplona.amethyst.commons.relays

import com.vitorpamplona.amethyst.commons.relays.checkup.RelayRole
import com.vitorpamplona.amethyst.commons.relays.checkup.RoleExpectations
import com.vitorpamplona.amethyst.commons.relays.eventsync.EventCopier
import com.vitorpamplona.quartz.nip59Giftwrap.wraps.EphemeralGiftWrapEvent
import com.vitorpamplona.quartz.nip59Giftwrap.wraps.GiftWrapEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Reads of stored DMs leave out the ephemeral kind 21059: relays are not meant to store it, and relay.nostr.com hides
 * the gift wraps, with no login challenge, from a REQ that also asks for it. A copy would then find
 * nothing to move, and the Checkup would say the relay lost the user's DMs.
 */
class GiftWrapReadFiltersTest {
    private val me = "aa".repeat(32)

    @Test
    fun theCheckupComparesStoredWrapsOnly() {
        assertEquals(listOf(GiftWrapEvent.KIND), RoleExpectations.holdsFilter(RelayRole.DM_INBOX, me, since = null)?.kinds)
    }

    @Test
    fun aCopyOfDmsReadsStoredKindsOnly() {
        assertEquals(setOf(EventCopier.LEGACY_DM_KIND, GiftWrapEvent.KIND), EventCopier.DM_KINDS.toSet())
    }

    @Test
    fun anEphemeralWrapStillCountsAsADm() {
        assertTrue(EventCopier.isDmKind(EphemeralGiftWrapEvent.KIND))
    }
}
