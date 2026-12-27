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
package com.vitorpamplona.amethyst.commons.model.nip17Dms

import com.vitorpamplona.amethyst.commons.chats.privateDM.send.Nip17DmSender
import com.vitorpamplona.amethyst.commons.chats.privateDM.send.Nip17SendPort
import com.vitorpamplona.amethyst.commons.model.nip25Reactions.ReactionAction
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.hints.EventHintBundle
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip01Core.tags.people.PTag
import com.vitorpamplona.quartz.nip09Deletions.DeletionRequestEvent
import com.vitorpamplona.quartz.nip17Dm.NIP17Factory
import com.vitorpamplona.quartz.nip17Dm.messages.ChatMessageEvent
import com.vitorpamplona.quartz.nip59Giftwrap.seals.SealEvent
import com.vitorpamplona.quartz.nip89AppHandlers.clientTag.ClientTag
import com.vitorpamplona.quartz.nip89AppHandlers.clientTag.NostrSignerWithClientTag
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** A seal carries no tags (NIP-59), whatever the account's signer stamps on what it signs. */
class PrivateWrapsTest {
    private val me = NostrSignerWithClientTag(NostrSignerInternal(KeyPair()), "Amethyst")
    private val friend = NostrSignerInternal(KeyPair())
    private val template = ChatMessageEvent.build("hi", listOf(PTag(friend.pubKey)))

    /** Opens the friend's wrap: its seal is untagged, and the rumor in it is [result]'s, still tagged. */
    private suspend fun assertSealsAreBare(result: NIP17Factory.Result) {
        assertEquals(setOf(me.pubKey, friend.pubKey), result.wraps.mapNotNull { it.recipientPubKey() }.toSet())
        val wrap = result.wraps.first { it.recipientPubKey() == friend.pubKey }
        val seal = assertIs<SealEvent>(wrap.unwrapOrNull(friend))
        assertEquals(emptyList(), seal.tags.map { it.toList() }, "the seal names no client")
        val rumor = assertNotNull(wrap.unwrapAndUnsealOrNull(friend))
        assertEquals(result.msg.id, rumor.id)
        assertTrue(rumor.tags.any { it.firstOrNull() == ClientTag.TAG_NAME }, "what the recipient reads keeps the tag")
    }

    private suspend fun send(pow: Int?): NIP17Factory.Result {
        var delivered: NIP17Factory.Result? = null
        val port =
            object : Nip17SendPort {
                override val signer = me

                override fun wrapPowDifficulty() = pow

                override suspend fun deliver(result: NIP17Factory.Result) {
                    delivered = result
                }
            }
        Nip17DmSender(port).sendMessage(template)
        return assertNotNull(delivered)
    }

    @Test
    fun aMessagesSealIsBare() = runTest { assertSealsAreBare(send(pow = null)) }

    @Test
    fun aMinedMessagesSealIsBare() = runTest { assertSealsAreBare(send(pow = 1)) }

    @Test
    fun aReactionsSealIsBare() =
        runTest {
            val message = friend.sign(ChatMessageEvent.build("hello", listOf(PTag(me.pubKey))))
            var result: NIP17Factory.Result? = null
            ReactionAction.reactToWithGroupSupport(EventHintBundle<Event>(message), "+", me, onPublic = {}, onPrivate = { result = it })
            assertSealsAreBare(assertNotNull(result))
        }

    @Test
    fun aDeletionsSealIsBare() =
        runTest {
            val message = me.sign(template)
            assertSealsAreBare(PrivateWraps.signAndWrap(DeletionRequestEvent.build(listOf(message)), listOf(friend.pubKey), me))
        }
}
