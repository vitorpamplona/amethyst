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
package com.vitorpamplona.amethyst.commons.service.zaps

import com.vitorpamplona.amethyst.commons.model.AccountSettings
import com.vitorpamplona.amethyst.commons.model.AccountZapContext
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.muteSets.MuteSetScreenHarness
import com.vitorpamplona.amethyst.commons.muteSets.awaitValue
import com.vitorpamplona.amethyst.commons.muteSets.testAccount
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.FakeRelayAccess
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.relay
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.metadata.MetadataEvent
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import com.vitorpamplona.quartz.nip57Zaps.ZapReceiptEvent
import com.vitorpamplona.quartz.nip57Zaps.ZapRequestEvent
import com.vitorpamplona.quartz.nip57Zaps.tags.ZapRelaysTag
import com.vitorpamplona.quartz.nip65RelayList.AdvertisedRelayListEvent
import com.vitorpamplona.quartz.nip65RelayList.tags.AdvertisedRelayInfo
import com.vitorpamplona.quartz.nip65RelayList.tags.AdvertisedRelayType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The app (an [com.vitorpamplona.amethyst.commons.model.Account] over `LocalCache`) and amy
 * (a [OneShotZapContext] over its store and relays) zap through the same [ZapPlanner]: given the
 * same profiles and relay lists, they pay the same people the same shares and sign requests
 * with the same tags and the same receipt relays.
 */
class ZapPlannerParityTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @AfterTest
    fun tearDown() = scope.cancel()

    private val me = NostrSignerInternal(KeyPair())
    private val author = NostrSignerInternal(KeyPair())
    private val split = NostrSignerInternal(KeyPair())

    private suspend fun profile(
        signer: NostrSignerInternal,
        lud16: String,
    ): MetadataEvent = signer.sign(MetadataEvent.createNew(name = "x", lnAddress = lud16, createdAt = 1_700_000_000L))

    private suspend fun relays(
        signer: NostrSignerInternal,
        read: String,
        write: String,
    ): AdvertisedRelayListEvent =
        AdvertisedRelayListEvent.create(
            listOf(AdvertisedRelayInfo(relay(read), AdvertisedRelayType.READ), AdvertisedRelayInfo(relay(write), AdvertisedRelayType.WRITE)),
            signer,
            1_700_000_000L,
        )

    /** A request's tags, the `relays` tag as a set (both sides build it from sets). */
    private fun ZapRequestEvent.shape(): Pair<List<List<String>>, Set<String>> {
        val relays =
            tags
                .firstNotNullOfOrNull(ZapRelaysTag::parse)
                .orEmpty()
                .map { it.url }
                .toSet()
        return tags.filter { it[0] != ZapRelaysTag.TAG_NAME }.map { it.toList() } to relays
    }

    @Test
    fun appAndAmyBuildTheSameZap() =
        runBlocking {
            val mine = relays(me, "my-inbox", "my-outbox")
            val events: List<Event> =
                listOf(
                    mine,
                    profile(author, "author@wallet.example"),
                    relays(author, "author-inbox", "author-outbox"),
                    profile(split, "split@wallet.example"),
                    relays(split, "split-inbox", "split-outbox"),
                )
            val note = author.sign<TextNoteEvent>(1_700_000_100L, TextNoteEvent.KIND, arrayOf(arrayOf("zap", split.pubKey, "", "1"), arrayOf("zap", author.pubKey, "", "3")), "split me")

            // The app: everything is in LocalCache and the account reads its own NIP-65.
            events.forEach { LocalCache.justConsume(it, null, true) }
            val account = testAccount(AccountSettings(me.keyPair, backupNIP65RelayList = mine), me, MuteSetScreenHarness.RecordingClient(scope = scope), scope)
            account.nip65RelayList.inboxFlow.awaitValue { relay("my-inbox") in it }
            val app = AccountZapContext(account)

            // amy: the same events on a relay it has to fetch from, and its own inbox from its 10002.
            val access = FakeRelayAccess()
            events.forEach { access.publish(relay("index"), it) }
            val amy = OneShotZapContext(access, me, { mine.allReadRelaysNorm()!!.toSet() })

            assertEquals(app.ownInboxRelays(), amy.ownInboxRelays(), "the sender's inbox, never the outbox")

            val appRecipients = ZapPlanner.recipients(note, app)
            val amyRecipients = ZapPlanner.recipients(note, amy)
            assertEquals(appRecipients, amyRecipients)
            assertEquals(listOf("split@wallet.example", "author@wallet.example"), appRecipients.map { it.lnAddress })

            val total = 40_000_000L
            val appPlan = ZapPlanner.planEventZap(app, note, appRecipients, total, "great", ZapReceiptEvent.ZapType.PUBLIC, pollOption = null)
            val amyPlan = ZapPlanner.planEventZap(amy, note, amyRecipients, total, "great", ZapReceiptEvent.ZapType.PUBLIC, pollOption = null)
            assertEquals(appPlan.map { it.amountMillisats }, amyPlan.map { it.amountMillisats })
            assertEquals(listOf(10_000_000L, 30_000_000L), appPlan.map { it.amountMillisats })

            appPlan.zip(amyPlan).forEach { (a, b) ->
                assertEquals(a.request!!.shape(), b.request!!.shape())
                assertEquals(a.request.content, b.request.content)
                assertTrue(
                    a.request
                        .shape()
                        .second
                        .containsAll(listOf(relay("my-inbox").url, relay("author-inbox").url)),
                )
                assertTrue(relay("my-outbox").url !in a.request.shape().second)
            }

            val appProfile = ZapPlanner.profileZapRequest(app, split.pubKey, 5_000L, "split@wallet.example", "hi", ZapReceiptEvent.ZapType.PUBLIC)!!
            val amyProfile = ZapPlanner.profileZapRequest(amy, split.pubKey, 5_000L, "split@wallet.example", "hi", ZapReceiptEvent.ZapType.PUBLIC)!!
            assertEquals(appProfile.shape(), amyProfile.shape())
            assertEquals(setOf(relay("my-inbox").url, relay("split-inbox").url), appProfile.shape().second)
        }
}
