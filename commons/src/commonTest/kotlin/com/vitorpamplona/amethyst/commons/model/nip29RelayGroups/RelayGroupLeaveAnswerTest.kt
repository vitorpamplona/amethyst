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
package com.vitorpamplona.amethyst.commons.model.nip29RelayGroups

import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.PublishResult
import kotlin.test.Test
import kotlin.test.assertEquals

class RelayGroupLeaveAnswerTest {
    private fun of(
        accepted: Boolean,
        message: String,
    ) = RelayGroupLeaveAnswer.of(listOf(PublishResult(accepted, message)))

    @Test
    fun aGroupGoesFromTheListUnlessTheRelayRefused() {
        assertEquals(RelayGroupLeaveAnswer.ACCEPTED, of(true, ""))
        for (gone in listOf(PublishResult.NO_RESPONSE, PublishResult.DISCONNECTED, PublishResult.CANNOT_CONNECT_PREFIX + "refused")) {
            assertEquals(RelayGroupLeaveAnswer.UNREACHABLE, of(false, gone))
        }
        // Not dialed at all: a relay the user blocked.
        assertEquals(RelayGroupLeaveAnswer.UNREACHABLE, RelayGroupLeaveAnswer.of(emptyList()))
        for (words in listOf("restricted: you are not a member", "blocked: unknown member", "invalid: group 'x' doesn't exist", "error: Group not found", "restricted: not in this group")) {
            assertEquals(RelayGroupLeaveAnswer.NOT_A_MEMBER, of(false, words), words)
        }
        for (words in listOf("rate-limited: slow down", "auth-required: log in", "error: could not store", "restricted: members only")) {
            assertEquals(RelayGroupLeaveAnswer.REFUSED, of(false, words), words)
        }
        assertEquals(listOf(RelayGroupLeaveAnswer.REFUSED), RelayGroupLeaveAnswer.entries.filterNot { it.leavesTheList })
    }
}
