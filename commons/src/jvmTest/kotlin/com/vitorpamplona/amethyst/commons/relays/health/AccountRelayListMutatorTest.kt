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
package com.vitorpamplona.amethyst.commons.relays.health

import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.muteSets.MuteSetScreenHarness
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayRole
import com.vitorpamplona.amethyst.commons.relays.checkup.relaysIn
import com.vitorpamplona.amethyst.commons.relays.checkup.saveRelays
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip65RelayList.AdvertisedRelayListEvent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * [AccountRelayListMutator] on a real [Account] whose client records what it publishes: removing a
 * relay takes it out of every role list in one publish per list (the outbox and inbox share one
 * NIP-65 event), and a replace keeps the relay's place in the list.
 */
class AccountRelayListMutatorTest {
    private val harness = MuteSetScreenHarness()

    @AfterTest
    fun tearDown() = harness.close()

    private val old: NormalizedRelayUrl = RelayUrlNormalizer.normalize("wss://old.relay/")
    private val keep: NormalizedRelayUrl = RelayUrlNormalizer.normalize("wss://keep.relay/")
    private val fresh: NormalizedRelayUrl = RelayUrlNormalizer.normalize("wss://fresh.relay/")

    /** The account's lists settle on other dispatchers: poll in real time. */
    private suspend fun Account.awaitRelays(
        role: RelayRole,
        expected: List<NormalizedRelayUrl>,
    ) = withContext(Dispatchers.Default) {
        withTimeout(30_000) {
            while (relaysIn(role) != expected) delay(20)
        }
    }

    private suspend fun Account.seed(
        role: RelayRole,
        relays: List<NormalizedRelayUrl>,
    ) {
        assertTrue(saveRelays(role, relays))
        awaitRelays(role, relays)
    }

    @Test
    fun removeTakesTheRelayOutOfEveryListAndNip65InOnePublish() =
        runBlocking {
            val account = harness.account()
            account.seed(RelayRole.OUTBOX, listOf(old, keep))
            account.seed(RelayRole.INBOX, listOf(old))
            account.seed(RelayRole.DM_INBOX, listOf(keep, old))
            account.seed(RelayRole.SEARCH, listOf(keep))
            val nip65Before = harness.published(AdvertisedRelayListEvent.KIND).size

            val result = AccountRelayListMutator(account).removeFromAllUserLists(old)

            assertEquals(RelayRemovalResult.Success, result)
            account.awaitRelays(RelayRole.OUTBOX, listOf(keep))
            account.awaitRelays(RelayRole.INBOX, emptyList())
            account.awaitRelays(RelayRole.DM_INBOX, listOf(keep))
            assertEquals(listOf(keep), account.relaysIn(RelayRole.SEARCH), "a list without the relay is left alone")
            assertEquals(nip65Before + 1, harness.published(AdvertisedRelayListEvent.KIND).size, "outbox and inbox go out as one 10002")
        }

    @Test
    fun removingARelayNoListHoldsPublishesNothing() =
        runBlocking {
            val account = harness.account()
            account.seed(RelayRole.OUTBOX, listOf(keep))
            val before = harness.client.published.size

            assertEquals(RelayRemovalResult.Success, AccountRelayListMutator(account).removeFromAllUserLists(old))
            assertEquals(before, harness.client.published.size)
        }

    @Test
    fun replaceKeepsThePlaceOfTheRelayItReplaces() =
        runBlocking {
            val account = harness.account()
            account.seed(RelayRole.DM_INBOX, listOf(keep, old))

            assertTrue(AccountRelayListMutator(account).replace(RelayRole.DM_INBOX, fresh, replacing = old))
            account.awaitRelays(RelayRole.DM_INBOX, listOf(keep, fresh))
        }
}
