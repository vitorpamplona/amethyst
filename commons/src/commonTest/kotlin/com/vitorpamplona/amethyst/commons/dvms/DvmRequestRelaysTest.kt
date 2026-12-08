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
package com.vitorpamplona.amethyst.commons.dvms

import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.User
import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip65RelayList.AdvertisedRelayListEvent
import com.vitorpamplona.quartz.nip65RelayList.tags.AdvertisedRelayInfo
import com.vitorpamplona.quartz.nip65RelayList.tags.AdvertisedRelayType
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Where a content-discovery request goes, which is also where the screen listens for a cached request's reply. */
class DvmRequestRelaysTest {
    private val dvmSigner = NostrSignerInternal(KeyPair("0000000000000000000000000000000000000000000000000000000000000008".hexToByteArray()))

    private fun relay(host: String) = RelayUrlNormalizer.normalizeOrNull("wss://$host/")!!

    private val dvmInbox = relay("inbox.dvm-example.com")
    private val dvmOutbox = relay("outbox.dvm-example.com")
    private val seenOn = relay("seen.example.com")
    private val hinted = relay("hinted.example.com")

    private fun dvm() = User(dvmSigner.pubKey) { addr -> Note(addr.toValue()) }

    private val hints = { key: String -> if (key == dvmSigner.pubKey) listOf(hinted) else emptyList() }

    @Test
    fun theDvmsInboxWhenItsRelayListIsKnown() =
        runTest {
            val dvm = dvm()
            val list =
                AdvertisedRelayListEvent.create(
                    listOf(AdvertisedRelayInfo(dvmInbox, AdvertisedRelayType.READ), AdvertisedRelayInfo(dvmOutbox, AdvertisedRelayType.WRITE)),
                    dvmSigner,
                )
            dvm.nip65RelayListNote.loadEvent(list, dvm, emptyList())
            dvm.addRelayBeingUsed(seenOn, 100)

            assertEquals(setOf(dvmInbox), dvmRequestRelays(dvm, hints))
        }

    @Test
    fun whereTheDvmWasSeenPlusHintsWhenItsRelayListIsUnknown() {
        val dvm = dvm()
        dvm.addRelayBeingUsed(seenOn, 100)

        assertEquals(setOf(seenOn, hinted), dvmRequestRelays(dvm, hints))
    }

    @Test
    fun whereTheDvmWasSeenPlusHintsWhenItsRelayListNamesNoInbox() =
        runTest {
            val dvm = dvm()
            val list = AdvertisedRelayListEvent.create(listOf(AdvertisedRelayInfo(dvmOutbox, AdvertisedRelayType.WRITE)), dvmSigner)
            dvm.nip65RelayListNote.loadEvent(list, dvm, emptyList())
            dvm.addRelayBeingUsed(seenOn, 100)

            assertEquals(setOf(seenOn, hinted), dvmRequestRelays(dvm, hints))
        }

    @Test
    fun nothingWhenNothingIsKnown() {
        assertTrue(dvmRequestRelays(dvm()) { emptyList() }.isEmpty())
    }
}
