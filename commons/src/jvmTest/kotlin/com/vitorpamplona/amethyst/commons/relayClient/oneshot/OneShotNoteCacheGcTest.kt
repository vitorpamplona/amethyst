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
package com.vitorpamplona.amethyst.commons.relayClient.oneshot

import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import com.vitorpamplona.quartz.nip17Dm.settings.DmRelayListEvent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

/**
 * [OneShotNoteCache] over an [com.vitorpamplona.amethyst.commons.model.cache.EventCache], which
 * holds users and notes weakly: what it loaded must survive a GC until the command routes on it.
 * `amy dm send` lost the recipient's kind:10050 this way and failed with `no_dm_relays` at random.
 */
class OneShotNoteCacheGcTest {
    private val alice = NostrSignerInternal(KeyPair("07".padStart(64, '0').hexToByteArray()))

    private fun collectGarbage() {
        repeat(5) {
            System.gc()
            Thread.sleep(20)
        }
    }

    @Test
    fun loadedRelayListsSurviveAGc() =
        runTest {
            val access = FakeRelayAccess()
            access.storeAll(alice.sign(DmRelayListEvent.build(listOf(relay("alice-dm")))))
            val notes = OneShotNoteCache(access)
            notes.addUsers(listOf(alice.pubKey))

            collectGarbage()

            val relays =
                notes.cache
                    .getUserIfExists(alice.pubKey)
                    ?.dmInboxRelayList()
                    ?.allRelays()
            assertEquals(listOf(relay("alice-dm")), relays)
        }

    @Test
    fun addedNotesSurviveAGc() =
        runTest {
            val note = alice.sign(TextNoteEvent.build("kept"))
            val notes = OneShotNoteCache(FakeRelayAccess())
            notes.add(note)

            collectGarbage()

            assertNotNull(notes.cache.getNoteIfExists(note.id)?.event)
        }
}
