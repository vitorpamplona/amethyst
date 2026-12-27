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
package com.vitorpamplona.amethyst.commons.hosting

import com.vitorpamplona.amethyst.commons.model.AccountSettings
import com.vitorpamplona.amethyst.commons.muteSets.MuteSetScreenHarness
import com.vitorpamplona.amethyst.commons.muteSets.awaitValue
import com.vitorpamplona.amethyst.commons.muteSets.testAccount
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.normalizeRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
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

/** A server joining the account's lists goes to the top of each: it is the one the user owns. */
class PersonalServerListsOrderTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    // LocalCache is global: a fresh key per test keeps tests apart.
    private val keyPair = KeyPair()
    private val account = testAccount(AccountSettings(keyPair), NostrSignerInternal(keyPair), MuteSetScreenHarness.RecordingClient(scope = scope), scope)
    private val old = "wss://old.example.com/".normalizeRelayUrl()
    private val server = PersonalServerAddresses("203.0.113.7")

    @AfterTest
    fun tearDown() = scope.cancel()

    @Test
    fun theServerGoesFirstInEveryList() =
        runBlocking {
            account.sendNip65RelayList(listOf(AdvertisedRelayInfo(old, AdvertisedRelayType.BOTH)))
            account.saveDMRelayList(listOf(old))
            account.savePrivateOutboxRelayList(listOf(old))
            account.sendBlossomServersList(listOf("https://old.example.com/"))
            account.nip65RelayList.outboxFlowNoDefaults.awaitValue { old in it }
            account.dmRelayList.flow.awaitValue { old in it }
            account.privateStorageRelayList.flow.awaitValue { old in it }
            account.blossomServers.flow.awaitValue { it.isNotEmpty() }

            account.joinPersonalServer(server)

            assertEquals(
                listOf(server.inbox, old),
                account.nip65RelayList.outboxFlowNoDefaults
                    .awaitValue { server.inbox in it }
                    .toList(),
            )
            assertEquals(
                listOf(server.inbox, old),
                account.nip65RelayList.inboxFlowNoDefaults
                    .awaitValue { server.inbox in it }
                    .toList(),
            )
            assertEquals(
                listOf(server.dm, old),
                account.dmRelayList.flow
                    .awaitValue { server.dm in it }
                    .toList(),
            )
            assertEquals(
                listOf(server.private, old),
                account.privateStorageRelayList.flow
                    .awaitValue { server.private in it }
                    .toList(),
            )
            assertEquals(listOf(server.blossom, "https://old.example.com/"), account.blossomServers.flow.awaitValue { it.size == 2 })
        }
}
