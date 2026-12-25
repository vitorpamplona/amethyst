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
package com.vitorpamplona.amethyst.commons.model.cache

import com.vitorpamplona.quartz.buzz.oaAgentRoleGrants.AgentRoleGrantEvent
import com.vitorpamplona.quartz.buzz.relayAdmin.RelayAdminSetGrantEvent
import com.vitorpamplona.quartz.buzz.slSendLater.ScheduledSendEvent
import com.vitorpamplona.quartz.buzz.slSendLater.ScheduledSendStatusEvent
import com.vitorpamplona.quartz.nip01Core.core.AddressableEvent
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.utils.EventFactory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The cache keeps a kind Quartz has no class for, but drops a typed one it has no branch for. So a
 * kind Quartz starts to type disappears from quotes and links until it gets a branch.
 */
class BuzzKindsAreStoredTest {
    private fun event(kind: Int): Event = EventFactory.create(kind.toString().padStart(64, '0'), "a".repeat(64), 1_700_000_000L, kind, arrayOf(arrayOf("d", "x")), "", "")

    @Test
    fun typedBuzzKindsReachTheirNote() {
        listOf(AgentRoleGrantEvent.KIND, RelayAdminSetGrantEvent.KIND, ScheduledSendEvent.KIND, ScheduledSendStatusEvent.KIND).forEach { kind ->
            val cache = EventCache()
            val event = event(kind)
            assertTrue(event::class != Event::class, "kind $kind is typed")
            assertTrue(cache.justConsume(event, null, true), "kind $kind is stored")
            val note = if (event is AddressableEvent) cache.getAddressableNoteIfExists(event.address()) else cache.getNoteIfExists(event.id)
            assertEquals(event.id, note?.event?.id, "kind $kind is on its note")
        }
    }
}
