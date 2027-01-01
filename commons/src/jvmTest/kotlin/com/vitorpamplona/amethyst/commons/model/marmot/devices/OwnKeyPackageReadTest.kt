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
package com.vitorpamplona.amethyst.commons.model.marmot.devices

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.FetchAllResult
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip09Deletions.DeletionRequestEvent
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The sign-in check's read keeps only events that verify, and still counts every one a relay sent. */
class OwnKeyPackageReadTest {
    private val signer = NostrSignerInternal(KeyPair())
    private val one = NormalizedRelayUrl("wss://one.invalid/")
    private val two = NormalizedRelayUrl("wss://two.invalid/")

    private suspend fun deletion(n: Int): Event = signer.sign(1_000L + n, DeletionRequestEvent.KIND, arrayOf(arrayOf("a", "30443:${signer.pubKey}:${"%064x".format(n)}")), "")

    /** [event] as a relay could forge it: the account's pubkey, with content its signature does not cover. */
    private fun forged(event: Event) = Event(event.id, event.pubKey, event.createdAt, event.kind, event.tags, "forged", event.sig)

    private fun result(
        events: List<Pair<NormalizedRelayUrl, Event>>,
        done: Map<NormalizedRelayUrl, String>,
    ) = FetchAllResult(events, done, emptySet())

    /** What the fetch keeps: the events its hook accepted. */
    private fun fetch(
        read: AccountMarmotDevicesTransport.OwnKeyPackageRead,
        sent: List<Pair<NormalizedRelayUrl, Event>>,
        done: Map<NormalizedRelayUrl, String>,
    ) = read.of(result(sent.filter { (relay, event) -> read.accept(relay, event) }, done))

    @Test
    fun aForgedEventIsNoEvidenceButItsRelayStillAnswered() =
        runBlocking {
            val real = deletion(1)
            val fake = forged(deletion(2))
            val read = AccountMarmotDevicesTransport.OwnKeyPackageRead(setOf(one, two))
            val got = checkNotNull(fetch(read, listOf(one to real, two to fake), mapOf(one to "eose", two to "eose")))
            assertEquals(listOf(real.id), got.events.map { it.id })
            assertTrue("both relays ended their answers", got.complete)
        }

    @Test
    fun onlyForgeriesFromTheOnlyRelayAreAnEmptyAnswer() =
        runBlocking {
            val read = AccountMarmotDevicesTransport.OwnKeyPackageRead(setOf(one))
            val got = checkNotNull(fetch(read, listOf(one to forged(deletion(1))), mapOf(one to "eose")))
            assertTrue(got.events.isEmpty())
        }

    @Test
    fun anAnswerFilledWithForgeriesIsNotComplete() =
        runBlocking {
            val read = AccountMarmotDevicesTransport.OwnKeyPackageRead(setOf(one), verify = { false })
            val real = deletion(1)
            val sent = List(AccountMarmotDevicesTransport.READ_LIMIT) { one to real }
            val got = checkNotNull(fetch(read, sent, mapOf(one to "eose")))
            assertTrue(got.events.isEmpty())
            assertFalse("the relay may hold more than it sent", got.complete)
        }

    @Test
    fun noRelayServedIsUnknown() =
        runBlocking {
            val read = AccountMarmotDevicesTransport.OwnKeyPackageRead(setOf(one))
            assertNull(fetch(read, emptyList(), mapOf(one to "cannot:down")))
        }
}
