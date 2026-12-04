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
package com.vitorpamplona.amethyst.commons.dvms

import com.vitorpamplona.amethyst.commons.dvms.dal.DvmContentDiscoveryResponseFilter
import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.User
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip90Dvms.contentDiscoveryResponse.DvmContentDiscoveryResponseEvent
import com.vitorpamplona.quartz.nip90Dvms.status.DvmStatusEvent
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A NIP-90 request is public, so anyone can answer it. Only the DVM it was sent to may: a 6300
 * (feed) or 7000 (status, maybe "payment-required" with a bolt11) from another key is ignored.
 */
class DvmResponseAuthorTest {
    private val me: HexKey = "a".repeat(64)
    private val dvm: HexKey = "d".repeat(64)
    private val attacker: HexKey = "e".repeat(64)
    private val requestId: HexKey = "1".repeat(64)
    private val sig = "0".repeat(128)

    private fun response(
        author: HexKey,
        createdAt: Long,
        idChar: Char,
        content: String = "[]",
    ) = DvmContentDiscoveryResponseEvent(
        id = idChar.toString().repeat(64),
        pubKey = author,
        createdAt = createdAt,
        tags = arrayOf(arrayOf("e", requestId), arrayOf("p", me)),
        content = content,
        sig = sig,
    )

    private fun status(
        author: HexKey,
        createdAt: Long,
        idChar: Char,
    ) = DvmStatusEvent(
        id = idChar.toString().repeat(64),
        pubKey = author,
        createdAt = createdAt,
        tags = arrayOf(arrayOf("e", requestId), arrayOf("status", "payment-required"), arrayOf("amount", "1000", "lnbc10n1fake")),
        content = "",
        sig = sig,
    )

    private fun user(hex: HexKey) = mockk<User>(relaxed = true).also { every { it.pubkeyHex } returns hex }

    private fun noteOf(event: DvmContentDiscoveryResponseEvent): Note = Note(event.id).also { it.loadEvent(event, user(event.pubKey), emptyList()) }

    private fun account(): Account {
        val meUser = mockk<User>(relaxed = true).also { every { it.pubkeyHex } returns me }
        return mockk<Account>(relaxed = true).also {
            every { it.userProfile() } returns meUser
            every { it.isHidden(any<String>()) } returns false
        }
    }

    @Test
    fun responseFilterRejectsAnAnswerFromAnotherKey() {
        val filter = DvmContentDiscoveryResponseFilter(account(), dvm, requestId)

        assertTrue(filter.acceptableEvent(noteOf(response(dvm, 100, '2'))))
        assertFalse(filter.acceptableEvent(noteOf(response(attacker, 200, '3'))))
    }

    @Test
    fun aNewerForgedResponseDoesNotReplaceTheDvmsFeed() {
        val filter = DvmContentDiscoveryResponseFilter(account(), dvm, requestId)
        val genuine = noteOf(response(dvm, 100, '2', content = "[[\"e\",\"${"4".repeat(64)}\"]]"))
        val forged = noteOf(response(attacker, 200, '3', content = "[[\"e\",\"${"5".repeat(64)}\"]]"))

        val shown = filter.applyFilter(setOf(genuine, forged)).map { it.idHex }.toSet()

        assertEquals(setOf("4".repeat(64)), shown)
    }

    @Test
    fun cacheFiltersPinTheDvmAsAuthor() {
        val contentFilter = DvmResponseFilters.latestContentDiscoveryResponse(requestId, dvm)
        assertTrue(contentFilter.match(response(dvm, 100, '2')))
        assertFalse(contentFilter.match(response(attacker, 200, '3')))

        val statusFilter = DvmResponseFilters.latestStatus(requestId, dvm)
        assertTrue(statusFilter.match(status(dvm, 100, '6')))
        assertFalse(statusFilter.match(status(attacker, 200, '7')))
    }
}
