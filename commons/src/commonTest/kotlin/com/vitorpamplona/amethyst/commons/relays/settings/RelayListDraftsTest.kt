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
package com.vitorpamplona.amethyst.commons.relays.settings

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip17Dm.settings.DmRelayListEvent
import kotlin.test.Test
import kotlin.test.assertEquals

class RelayListDraftsTest {
    private val kind = DmRelayListEvent.KIND

    private fun version(
        id: Int,
        at: Long,
    ): Event = Event(id.toString().padStart(64, '0'), "a".repeat(64), at, kind, emptyArray(), "", "b".repeat(128))

    @Test
    fun anEditOfThePublishedListIsSafe() {
        val published = version(1, 100)
        val edit = version(2, 200)
        val drafts = RelayListDrafts().edited(published, edit)

        assertEquals(RelayListPublishCheck.SAFE, drafts.check(kind, edit, published))
        // A relay that still holds an older version changes nothing.
        assertEquals(RelayListPublishCheck.SAFE, drafts.check(kind, edit, version(9, 50)))
    }

    @Test
    fun aSecondEditKeepsTheBaseOfTheFirst() {
        val published = version(1, 100)
        val first = version(2, 200)
        val second = version(3, 300)
        val drafts = RelayListDrafts().edited(published, first).edited(first, second)

        assertEquals(RelayListVersion(published), drafts.draftOf(kind)?.base)
        assertEquals(RelayListPublishCheck.SAFE, drafts.check(kind, second, published))
    }

    @Test
    fun anEditMadeOnNothingNeverOverwritesAPublishedList() {
        // `init` and an edit offline: dated after the user's real list, and knowing nothing of it.
        val edit = version(2, 200)
        val drafts = RelayListDrafts().edited(null, edit)

        assertEquals(RelayListPublishCheck.UNMERGED, drafts.check(kind, edit, version(1, 100)))
        assertEquals(RelayListPublishCheck.SAFE, drafts.check(kind, edit, null))
    }

    @Test
    fun aVersionPublishedAfterTheBaseIsUnmerged() {
        val base = version(1, 100)
        val edit = version(2, 200)
        val drafts = RelayListDrafts().edited(base, edit)

        assertEquals(RelayListPublishCheck.UNMERGED, drafts.check(kind, edit, version(3, 150)))
    }

    @Test
    fun aNewerPublishedVersionReplacesTheEdit() {
        val drafts = RelayListDrafts().edited(null, version(2, 200))
        val newer = version(3, 300)

        assertEquals(RelayListPublishCheck.REPLACED, drafts.check(kind, newer, newer))
        assertEquals(RelayListPublishCheck.SAFE, drafts.settled(kind).check(kind, newer, newer))
    }
}
