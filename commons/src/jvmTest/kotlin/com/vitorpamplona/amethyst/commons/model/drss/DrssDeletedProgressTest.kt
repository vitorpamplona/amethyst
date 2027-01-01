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
package com.vitorpamplona.amethyst.commons.model.drss

import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.quartz.drss.listenProgress.DrssListenProgressAppDataEvent
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip09Deletions.DeletionRequestEvent
import com.vitorpamplona.quartz.utils.EventFactory
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import java.util.UUID
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** A listening record its owner deleted leaves the history, and its replacement is listed once. */
class DrssDeletedProgressTest {
    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    private val signer = NostrSignerInternal(KeyPair())
    private val me = signer.pubKey
    private val now = TimeUtils.now()
    private val sig = "0".repeat(128)
    private val dTag = DrssListenProgressAppDataEvent.dTagFor("episode")
    private val address = Address(DrssListenProgressAppDataEvent.KIND, me, dTag)

    @AfterTest
    fun tearDown() = scope.cancel()

    private fun id() = (UUID.randomUUID().toString() + UUID.randomUUID().toString()).replace("-", "")

    private fun consume(event: Event) = assertTrue(LocalCache.justConsume(event, null, true))

    private fun record(createdAt: Long): Event =
        EventFactory.create(
            id(),
            me,
            createdAt,
            DrssListenProgressAppDataEvent.KIND,
            arrayOf(
                arrayOf("d", dTag),
                arrayOf("a", "30054:${"b".repeat(64)}:episode"),
                arrayOf("position", "42"),
                arrayOf("L", DrssListenProgressAppDataEvent.NAMESPACE),
                arrayOf("l", DrssListenProgressAppDataEvent.LABEL, DrssListenProgressAppDataEvent.NAMESPACE),
            ),
            "",
            sig,
        )

    @Test
    fun aDeletedRecordLeavesTheHistory() {
        val state = DrssState(signer, LocalCache, scope)
        consume(record(now - 10))
        val note = LocalCache.getOrCreateAddressableNote(address)
        state.newNotes(setOf(note))
        assertEquals(1, state.myProgress().size)

        consume(DeletionRequestEvent(id(), me, now - 5, arrayOf(arrayOf("a", address.toValue())), "", sig))
        state.deletedNotes(setOf(note))
        assertEquals(0, state.myProgress().size)

        consume(record(now))
        state.newNotes(setOf(LocalCache.getOrCreateAddressableNote(address)))
        assertEquals(1, state.myProgress().size)
    }
}
