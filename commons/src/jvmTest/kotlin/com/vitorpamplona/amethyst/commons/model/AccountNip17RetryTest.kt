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
package com.vitorpamplona.amethyst.commons.model

import com.vitorpamplona.amethyst.commons.chats.privateDM.send.dmMessageTemplate
import com.vitorpamplona.amethyst.commons.muteSets.testAccount
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.client.EmptyNostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.INostrClient
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip01Core.tags.people.PTag
import com.vitorpamplona.quartz.nip59Giftwrap.rumors.RumorAssembler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull

class AccountNip17RetryTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @AfterTest
    fun tearDown() = scope.cancel()

    @Test
    fun theRealAccountBubbleRetryKeepsTheSentCallback() =
        runBlocking {
            val keyPair = KeyPair()
            val signer = NostrSignerInternal(keyPair)
            val client = ScriptedClient()
            val account = testAccount(AccountSettings(keyPair), signer, client, scope)
            val template = dmMessageTemplate(message = "retry me", room = listOf(PTag(KeyPair().pubKey.toHexKey())))
            val messageId = RumorAssembler.assembleRumor(signer, template).id
            var sentCallbacks = 0

            // The real sender leaves a failed bubble when publishing throws. A retry that fails
            // must retain the callback for the next retry; a later successful retry must run it.
            assertFailsWith<IllegalStateException> {
                account.sendNip17PrivateMessage(template) { sentCallbacks += 1 }
            }
            assertEquals(0, sentCallbacks)

            val firstRetry = assertNotNull(account.chatDeliveryTracker.retryFor(messageId))
            assertFailsWith<IllegalStateException> { firstRetry() }
            assertEquals(0, sentCallbacks)

            client.failPublishing = false
            assertNotNull(account.chatDeliveryTracker.retryFor(messageId)).invoke()
            assertEquals(1, sentCallbacks, "Account replaced the sender retry and dropped its callback")
        }

    private class ScriptedClient : INostrClient by EmptyNostrClient() {
        var failPublishing = true

        override fun publish(
            event: Event,
            relayList: Set<NormalizedRelayUrl>,
        ) {
            if (failPublishing) throw IllegalStateException("relay pool unavailable")
        }
    }
}
