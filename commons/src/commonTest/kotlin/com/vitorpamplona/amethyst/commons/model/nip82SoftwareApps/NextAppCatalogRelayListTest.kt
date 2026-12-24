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
package com.vitorpamplona.amethyst.commons.model.nip82SoftwareApps

import com.vitorpamplona.amethyst.commons.model.nip51Lists.subscribedMuteSetsList.RefusingSigner
import com.vitorpamplona.quartz.experimental.nip82SoftwareApps.catalogRelays.AppCatalogRelayListEvent
import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip01Core.signers.SignerExceptions
import com.vitorpamplona.quartz.nip65RelayList.tags.AdvertisedRelayInfo
import com.vitorpamplona.quartz.nip65RelayList.tags.AdvertisedRelayType
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class NextAppCatalogRelayListTest {
    private val me = NostrSignerInternal(KeyPair("0000000000000000000000000000000000000000000000000000000000000007".hexToByteArray()))

    private fun relay(name: String) = RelayUrlNormalizer.normalizeOrNull("wss://$name.example.com")!!

    private val read = relay("read")
    private val hidden = relay("hidden")
    private val gone = relay("gone")
    private val added = relay("added")

    private fun List<AdvertisedRelayInfo>.pairs() = map { it.relayUrl to it.type }

    @Test
    fun theFirstListIsPublicAndUnmarked() =
        runTest {
            val list = nextAppCatalogRelayList(null, listOf(added, added), me)

            assertEquals(listOf(added to AdvertisedRelayType.BOTH), list.publicRelays().pairs())
            assertEquals(emptyList(), list.privateRelays(me).orEmpty())
        }

    @Test
    fun relaysThatStayKeepTheirMarkerAndPrivacy() =
        runTest {
            val current =
                AppCatalogRelayListEvent.create(
                    publicRelays = listOf(AdvertisedRelayInfo(read, AdvertisedRelayType.READ), AdvertisedRelayInfo(gone, AdvertisedRelayType.BOTH)),
                    privateRelays = listOf(AdvertisedRelayInfo(hidden, AdvertisedRelayType.WRITE)),
                    signer = me,
                    createdAt = 100,
                )

            val next = nextAppCatalogRelayList(current, listOf(read, hidden, added), me)

            assertEquals(listOf(read to AdvertisedRelayType.READ, added to AdvertisedRelayType.BOTH), next.publicRelays().pairs())
            assertEquals(listOf(hidden to AdvertisedRelayType.WRITE), next.privateRelays(me).orEmpty().pairs())
            assertTrue(next.createdAt > current.createdAt)
        }

    @Test
    fun aPrivateRelayTheEditorNeverShowedStays() =
        runTest {
            val current =
                AppCatalogRelayListEvent.create(
                    publicRelays = listOf(AdvertisedRelayInfo(read, AdvertisedRelayType.BOTH)),
                    privateRelays = listOf(AdvertisedRelayInfo(hidden, AdvertisedRelayType.BOTH), AdvertisedRelayInfo(gone, AdvertisedRelayType.BOTH)),
                    signer = me,
                    createdAt = 100,
                )

            // hidden wasn't decrypted yet when the list was drawn; gone was, and the user removed it.
            val next = nextAppCatalogRelayList(current, listOf(read, added), me, shown = setOf(read, gone, added))

            assertEquals(listOf(read, added), next.publicRelays().map { it.relayUrl })
            assertEquals(listOf(hidden), next.privateRelays(me).orEmpty().map { it.relayUrl })
        }

    @Test
    fun aFailedDecryptionNeverPublishesAPrivateRelay() =
        runTest {
            val current = AppCatalogRelayListEvent.create(privateRelays = listOf(AdvertisedRelayInfo(hidden, AdvertisedRelayType.BOTH)), signer = me, createdAt = 100)

            // The first decryption fails, any other would work.
            assertFailsWith<SignerExceptions.ManuallyUnauthorizedException> {
                nextAppCatalogRelayList(current, listOf(hidden, added), RefusingSigner(me, decryptRefusals = 1))
            }
        }
}
