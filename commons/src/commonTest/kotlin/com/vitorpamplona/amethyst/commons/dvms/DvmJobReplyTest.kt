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

import com.vitorpamplona.quartz.nip90Dvms.contentDiscoveryResponse.DvmContentDiscoveryResponseEvent
import com.vitorpamplona.quartz.nip90Dvms.status.DvmStatusEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DvmJobReplyTest {
    private val dvm = "a".repeat(64)
    private val stranger = "b".repeat(64)
    private val request = "c".repeat(64)
    private val note = "d".repeat(64)
    private var next = 0

    private fun id() = (next++).toString().padStart(64, '0')

    private fun status(
        author: String,
        code: String,
        at: Long,
        vararg more: Array<String>,
    ) = DvmStatusEvent(id(), author, at, arrayOf(arrayOf("e", request), arrayOf("status", code, "why"), *more), "", "")

    private fun result(
        author: String,
        at: Long,
    ) = DvmContentDiscoveryResponseEvent(id(), author, at, arrayOf(arrayOf("e", request)), "[[\"e\",\"$note\"]]", "")

    @Test
    fun aStrangersAnswerNeverCounts() {
        val reply = DvmJobReply.of(listOf(result(stranger, 5), status(stranger, "payment-required", 6)), dvm, request, 5300)
        assertNull(reply.result)
        assertNull(reply.statusCode)
        assertFalse(reply.isSettled)
    }

    @Test
    fun aPriceSettlesItUntilTheResultComes() {
        val price = status(dvm, "payment-required", 2, arrayOf("amount", "21000", "lnbc1"))
        val asked = DvmJobReply.of(listOf(status(dvm, "processing", 1), price), dvm, request, 5300)
        assertTrue(asked.needsPayment)
        assertEquals(21_000L, asked.amountMsats)
        assertEquals("lnbc1", asked.invoice)

        val done = DvmJobReply.of(listOf(price, result(dvm, 3)), dvm, request, 5300)
        assertFalse(done.needsPayment)
        assertEquals(listOf(note), done.references)
    }

    @Test
    fun processingIsNotAnAnswer() {
        assertFalse(DvmJobReply.of(listOf(status(dvm, "processing", 1)), dvm, request, 5300).isSettled)
        assertTrue(DvmJobReply.of(listOf(status(dvm, "error", 1)), dvm, request, 5300).failed)
    }

    @Test
    fun theResultKindFollowsTheRequests() {
        assertEquals(listOf(6300), DvmJobReply.filters(dvm, request, 5300)[0].kinds)
        assertEquals(listOf(6050), DvmJobReply.filters(dvm, request, 5050)[0].kinds)
    }
}
