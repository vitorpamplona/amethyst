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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.chats.privateDM.send

import androidx.lifecycle.ViewModelStore
import com.vitorpamplona.amethyst.commons.viewmodels.previewAccountViewModel
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip17Dm.base.ChatroomKey
import com.vitorpamplona.quartz.nip17Dm.settings.DmRelayListEvent
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.collections.immutable.persistentSetOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.IO
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Send is disabled for a recipient without a usable kind:10050. "Usable" must be what the wrap
 * routing dials: a local or LAN relay in the peer's list counts when it is one of ours too.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ChatNewMessageViewModelDmRelaysTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val ownKey = KeyPair()
    private val accountViewModel = previewAccountViewModel(ownKey, scope)
    private val account = accountViewModel.account
    private val homeRelay = NormalizedRelayUrl("ws://192.168.1.20:4869/")
    private val strangersRelay = NormalizedRelayUrl("ws://192.168.1.99:4869/")

    @BeforeTest
    fun mainDispatcher() = Dispatchers.setMain(Dispatchers.Unconfined)

    // Clearing them cancels their view model scopes, which run on Dispatchers.Main: a debounced
    // autosave or To-field lookup left running would fire after resetMain and fail a later test.
    private val composers = ViewModelStore()

    private fun ViewModelStore.track(composer: ChatNewMessageViewModel) = composer.also { put("composer-${keys().size}", it) }

    @AfterTest
    fun tearDown() {
        composers.clear()
        Dispatchers.resetMain()
        scope.cancel()
    }

    private suspend fun dmInbox(
        key: KeyPair,
        relay: NormalizedRelayUrl,
    ) {
        val list: DmRelayListEvent =
            NostrSignerInternal(key).sign(TimeUtils.now(), DmRelayListEvent.KIND, DmRelayListEvent.createTagArray(listOf(relay)), "")
        assertTrue(account.cache.justConsume(list, null, true))
    }

    private fun composerFor(peer: KeyPair) =
        composers.track(ChatNewMessageViewModel()).also {
            it.init(accountViewModel)
            it.load(ChatroomKey(persistentSetOf(peer.pubKey.toHexKey())))
        }

    @Test
    fun aPeerOnALanRelayWeAlsoUseCanBeMessaged() =
        runBlocking {
            dmInbox(ownKey, homeRelay)
            val peer = KeyPair()
            dmInbox(peer, homeRelay)

            val composer = composerFor(peer)
            // The routing sends there, so the composer must not call this peer unreachable.
            withTimeout(10_000) { while (composer.roomUsers.value.isEmpty()) delay(10) }
            delay(300)
            assertEquals(emptyList(), composer.recipientsMissingDmRelays.value.map { it.pubkeyHex })
        }

    @Test
    fun aPeerOnlyOnSomeoneElsesLanRelayIsStillMissingDmRelays() =
        runBlocking {
            dmInbox(ownKey, homeRelay)
            val peer = KeyPair()
            dmInbox(peer, strangersRelay)

            val composer = composerFor(peer)
            withTimeout(10_000) { while (composer.recipientsMissingDmRelays.value.isEmpty()) delay(10) }
            assertEquals(listOf(peer.pubKey.toHexKey()), composer.recipientsMissingDmRelays.value.map { it.pubkeyHex })
        }
}
