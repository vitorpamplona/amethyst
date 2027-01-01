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
package com.vitorpamplona.amethyst.commons.relayClient.chatDelivery

import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import kotlin.test.Test
import kotlin.test.assertEquals

class ChatDeliveryTakenTest {
    private val inbox = NormalizedRelayUrl("wss://inbox.example/")
    private val local = NormalizedRelayUrl("ws://127.0.0.1:4869/")

    private fun delivery(
        other: RecipientDelivery,
        state: ChatSendState = ChatSendState.SENT,
    ) = ChatDelivery(setOf(inbox), recipients = listOf(RecipientDelivery("me", setOf(local), setOf(local), isSelf = true), other), sendState = state)

    @Test
    fun onlyARelayTheOtherPersonReadsCounts() {
        assertEquals(null, delivery(RecipientDelivery("them", setOf(inbox))).isTakenByOthers, "my own copy says nothing")
        assertEquals(null, delivery(RecipientDelivery("them", setOf(inbox), setOf(local))).isTakenByOthers, "the device's own relay says nothing")
        assertEquals(true, delivery(RecipientDelivery("them", setOf(inbox), setOf(inbox))).isTakenByOthers)
    }

    @Test
    fun withNowhereToGoItIsNeverTaken() {
        assertEquals(false, delivery(RecipientDelivery("them", emptySet())).isTakenByOthers)
        assertEquals(false, delivery(RecipientDelivery("them", setOf(inbox)), ChatSendState.FAILED).isTakenByOthers)
        assertEquals(null, ChatDelivery(emptySet(), sendState = ChatSendState.SENDING).isTakenByOthers)
    }
}
