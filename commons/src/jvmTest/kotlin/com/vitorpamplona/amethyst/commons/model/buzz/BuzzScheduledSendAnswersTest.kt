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
package com.vitorpamplona.amethyst.commons.model.buzz

import com.vitorpamplona.amethyst.commons.model.AccountSettings
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.model.nip29RelayGroups.RelayGroupChannel
import com.vitorpamplona.amethyst.commons.muteSets.MuteSetScreenHarness
import com.vitorpamplona.amethyst.commons.muteSets.testAccount
import com.vitorpamplona.quartz.buzz.slSendLater.ScheduledSendEvent
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.client.INostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.listeners.RelayConnectionListener
import com.vitorpamplona.quartz.nip01Core.relay.client.single.IRelayClient
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.OkMessage
import com.vitorpamplona.quartz.nip01Core.relay.commands.toRelay.Command
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import com.vitorpamplona.quartz.nip29RelayGroups.GroupId
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * NIP-SL: an instruction must carry the generation the relay stored plus one, and a refused one changes
 * nothing there. So what the account keeps as the stored instruction is only what the relay took.
 */
class BuzzScheduledSendAnswersTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val me = KeyPair()
    private val relay = RelayUrlNormalizer.normalizeOrNull("wss://buzz.example.com")!!
    private val client = AnsweringClient(MuteSetScreenHarness.RecordingClient(scope = scope))
    private val account = testAccount(AccountSettings(me), NostrSignerInternal(me), client, scope)

    @AfterTest
    fun tearDown() = scope.cancel()

    private fun address(sendId: String) = Address(ScheduledSendEvent.KIND, account.signer.pubKey, sendId)

    @Test
    fun aRefusedCancelIsSentAgainUnderTheSameGeneration() =
        runBlocking {
            val sendId = ScheduledSendEvent.newSendId()
            val pin = LocalCache.getOrCreateAddressableNote(address(sendId)) // LocalCache holds notes weakly

            client.refusal = "error: try again"
            assertEquals("try again", account.relayGroups.cancelBuzzScheduledSend(relay, sendId))
            assertNull(pin.event)
            client.refusal = null
            assertNull(account.relayGroups.cancelBuzzScheduledSend(relay, sendId))

            assertEquals(listOf<Long?>(2, 2), client.instructions().map { it.generation() })
            assertEquals(client.instructions().last().id, pin.event?.id)
        }

    @Test
    fun aRefusedScheduleIsNotKeptAsAPendingSend() =
        runBlocking {
            client.refusal = "invalid: not_before too far"
            val result = account.relayGroups.scheduleBuzzMessage(RelayGroupChannel(GroupId("general", relay)), TextNoteEvent.build("later"), TimeUtils.now() + 60)

            assertEquals("not_before too far", result.refusal)
            assertNull(LocalCache.getAddressableNoteIfExists(address(result.sendId))?.event)
        }

    /** Answers each scheduled send with an OK: accepted, or refused with [refusal]. */
    private inner class AnsweringClient(
        private val inner: INostrClient,
    ) : INostrClient by inner {
        private val listeners = CopyOnWriteArrayList<RelayConnectionListener>()
        private val sent = CopyOnWriteArrayList<Event>()

        @Volatile
        var refusal: String? = null

        fun instructions() = sent.filterIsInstance<ScheduledSendEvent>()

        override fun addConnectionListener(listener: RelayConnectionListener) {
            listeners.add(listener)
        }

        override fun removeConnectionListener(listener: RelayConnectionListener) {
            listeners.remove(listener)
        }

        override fun publish(
            event: Event,
            relayList: Set<NormalizedRelayUrl>,
        ) {
            if (event !is ScheduledSendEvent) return
            sent.add(event)
            val answer = OkMessage(event.id, refusal == null, refusal.orEmpty())
            scope.launch { listeners.forEach { it.onIncomingMessage(FakeRelay(relay), "", answer) } }
        }
    }

    private class FakeRelay(
        override val url: NormalizedRelayUrl,
    ) : IRelayClient {
        override fun connect() {}

        override fun needsToReconnect() = false

        override fun connectAndSyncFiltersIfDisconnected(ignoreRetryDelays: Boolean) {}

        override fun isConnected() = true

        override fun sendOrConnectAndSync(cmd: Command) {}

        override fun sendIfConnected(cmd: Command) {}

        override fun disconnect() {}
    }
}
