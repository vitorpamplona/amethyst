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
package com.vitorpamplona.amethyst.commons.chats.privateDM

import com.vitorpamplona.amethyst.commons.chats.privateDM.send.Nip17DmSender
import com.vitorpamplona.amethyst.commons.chats.privateDM.send.Nip17SendPort
import com.vitorpamplona.amethyst.commons.chats.privateDM.send.dmMessageTemplate
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip01Core.tags.people.PTag
import com.vitorpamplona.quartz.nip17Dm.NIP17Factory
import com.vitorpamplona.quartz.nip17Dm.messages.ChatMessageEvent
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull

class Nip17DmSenderRetryTest {
    @Test
    fun aFailedBubbleRetryKeepsTheSentCallback() =
        runBlocking {
            var retrySend: (suspend () -> Unit)? = null
            var deliveries = 0
            var sentCallbacks = 0
            val port =
                object : Nip17SendPort {
                    override val signer = NostrSignerInternal(KeyPair())

                    override fun showLocally(
                        rumor: ChatMessageEvent,
                        retry: suspend () -> Unit,
                    ) {
                        retrySend = retry
                    }

                    override suspend fun deliver(result: NIP17Factory.Result) {
                        deliveries += 1
                        if (deliveries == 1) throw IllegalStateException("relay pool unavailable")
                    }
                }
            val template = dmMessageTemplate(message = "retry me", room = listOf(PTag(KeyPair().pubKey.toHexKey())))
            val sender = Nip17DmSender(port)

            assertFailsWith<IllegalStateException> { sender.sendMessage(template) { sentCallbacks += 1 } }
            assertNotNull(retrySend).invoke()

            assertEquals(2, deliveries)
            assertEquals(1, sentCallbacks, "the retry lost the callback that finishes draft handling")
        }
}
