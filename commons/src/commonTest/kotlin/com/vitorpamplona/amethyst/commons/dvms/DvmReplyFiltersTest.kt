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
@file:OptIn(ExperimentalCoroutinesApi::class)

package com.vitorpamplona.amethyst.commons.dvms

import com.vitorpamplona.amethyst.commons.model.cache.EventCache
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip90Dvms.contentDiscoveryResponse.DvmContentDiscoveryResponseEvent
import com.vitorpamplona.quartz.nip90Dvms.status.DvmStatusEvent
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Anyone can answer a DVM request: only the DVM it was sent to may fill the feed or ask for money. */
class DvmReplyFiltersTest {
    private val dvm = NostrSignerInternal(KeyPair("0000000000000000000000000000000000000000000000000000000000000001".hexToByteArray()))
    private val attacker = NostrSignerInternal(KeyPair("0000000000000000000000000000000000000000000000000000000000000002".hexToByteArray()))
    private val requestId = "a".repeat(64)

    private suspend fun status(
        signer: NostrSignerInternal,
        createdAt: Long,
    ) = signer.sign(
        DvmStatusEvent.build(createdAt) {
            add(arrayOf("e", requestId))
            add(arrayOf("status", "payment-required"))
            add(arrayOf("amount", "1000000", "lnbc10u1fake"))
        },
    )

    private suspend fun response(
        signer: NostrSignerInternal,
        createdAt: Long,
    ) = signer.sign(DvmContentDiscoveryResponseEvent.build(createdAt) { add(arrayOf("e", requestId)) })

    private suspend inline fun <reified T : Event> EventCache.latest(filter: Filter): T? = observeLatestEvent<T>(filter).first()

    @Test
    fun aNewerStatusFromAnotherKeyDoesNotReplaceTheDvms() =
        runTest {
            val cache = EventCache().apply { observerScanContext = UnconfinedTestDispatcher(testScheduler) }
            val real = status(dvm, createdAt = 10)
            cache.justConsume(real, null, true)
            // Dated later, so it would win a "newest" race on an author-less query.
            cache.justConsume(status(attacker, createdAt = 20), null, true)

            assertEquals(real.id, cache.latest<DvmStatusEvent>(dvmStatusFilter(dvm.pubKey, requestId))?.id)
        }

    @Test
    fun anotherKeysStatusAloneIsNotShown() =
        runTest {
            val cache = EventCache().apply { observerScanContext = UnconfinedTestDispatcher(testScheduler) }
            cache.justConsume(status(attacker, createdAt = 20), null, true)

            assertNull(cache.latest<DvmStatusEvent>(dvmStatusFilter(dvm.pubKey, requestId)))
        }

    @Test
    fun aNewerFeedFromAnotherKeyDoesNotReplaceTheDvms() =
        runTest {
            val cache = EventCache().apply { observerScanContext = UnconfinedTestDispatcher(testScheduler) }
            val real = response(dvm, createdAt = 10)
            cache.justConsume(real, null, true)
            cache.justConsume(response(attacker, createdAt = 20), null, true)

            assertEquals(real.id, cache.latest<DvmContentDiscoveryResponseEvent>(dvmContentDiscoveryResponseFilter(dvm.pubKey, requestId))?.id)
        }
}
