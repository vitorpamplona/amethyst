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
package com.vitorpamplona.amethyst.commons.model.marmotGroups

import com.vitorpamplona.amethyst.commons.model.AccountMarmotActions
import com.vitorpamplona.amethyst.commons.model.cache.EventCache
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerSync
import com.vitorpamplona.quartz.nip56Reports.ReportEvent
import com.vitorpamplona.quartz.nipC7Chats.ChatEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * A report a member files inside a Marmot group (an unsigned kind 1984) lands on the message it
 * names, so the group's members see the message is reported and its admins can review it.
 */
class MarmotInGroupReportsTest {
    private val alice = NostrSignerSync(KeyPair())
    private val bob = NostrSignerSync(KeyPair())

    private fun message(text: String): ChatEvent {
        val signed = alice.sign<ChatEvent>(1_000, ChatEvent.KIND, emptyArray(), text)
        return ChatEvent(signed.id, signed.pubKey, signed.createdAt, signed.tags, signed.content, "")
    }

    private fun groupReport(tags: Array<Array<String>>): ReportEvent {
        val signed = bob.sign<ReportEvent>(1_001, ReportEvent.KIND, tags, "")
        return ReportEvent(signed.id, signed.pubKey, signed.createdAt, signed.tags, signed.content, "")
    }

    @Test
    fun aWhiteNoiseReportLandsOnItsMessage() {
        val cache = EventCache()
        val message = AccountMarmotActions.indexMarmotInnerEvent(cache, message("m7")).note

        // White Noise's in-group report from the interop walk: `["e",id,"spam"]` and `["p",author]`.
        val report =
            groupReport(arrayOf(arrayOf("e", message.idHex, "spam"), arrayOf("p", alice.pubKey)))
        AccountMarmotActions.indexMarmotInnerEvent(cache, report)

        assertEquals(listOf(report.id), inGroupReports(message).map { it.idHex })
    }

    @Test
    fun aPublicReportIsNotAnInGroupOne() {
        val cache = EventCache()
        val message = AccountMarmotActions.indexMarmotInnerEvent(cache, message("m7")).note

        // Signed and from a relay: someone outside the group who learned the id.
        val public = bob.sign<ReportEvent>(1_000, ReportEvent.KIND, arrayOf(arrayOf("e", message.idHex, "spam")), "")
        cache.justConsume(public, null, false)

        assertTrue(message.reports.isNotEmpty())
        assertTrue(inGroupReports(message).isEmpty())
    }
}
