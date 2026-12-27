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
package com.vitorpamplona.amethyst.commons.moderation.actions

import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.hints.EventHintBundle
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import com.vitorpamplona.quartz.nip56Reports.ReportType
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ReportTemplatesTest {
    private val signer = NostrSignerInternal(KeyPair())
    private val author = NostrSignerInternal(KeyPair())

    @Test
    fun aReportOfANoteIsNotOneOfItsAuthor() =
        runTest {
            val note = author.sign(TextNoteEvent.build("hi"))
            val ofNote = signer.sign(ReportTemplates.report(note, ReportType.SPAM))
            val ofUser = signer.sign(ReportTemplates.reportUser(author.pubKey, ReportType.SPAM))

            assertEquals(ofNote, ReportTemplates.alreadyReported(listOf(ofNote), author.pubKey, note, ReportType.SPAM))
            assertNull(ReportTemplates.alreadyReported(listOf(ofNote), author.pubKey, note, ReportType.NUDITY))
            assertNull(ReportTemplates.alreadyReported(listOf(ofNote), author.pubKey, null, ReportType.SPAM))
            assertNull(ReportTemplates.alreadyReported(listOf(ofUser), author.pubKey, note, ReportType.SPAM))
            assertEquals(ofUser, ReportTemplates.alreadyReported(listOf(ofUser), author.pubKey, null, ReportType.SPAM))
        }

    @Test
    fun labelsAreCleanedOnlyAsHashtags() =
        runTest {
            val note = author.sign(TextNoteEvent.build("hi"))
            val hashtags = ReportTemplates.eventLabels(EventHintBundle(note), listOf("#Bitcoin", "bitcoin", " "))!!
            assertEquals(listOf(listOf("L", "#t"), listOf("l", "bitcoin", "#t")), hashtags.tags.filter { it[0].lowercase() == "l" }.map { it.toList() })

            val licence = ReportTemplates.userLabels(author.pubKey, null, listOf("MIT"), "license", " ok ")!!
            assertEquals(listOf(listOf("L", "license"), listOf("l", "MIT", "license")), licence.tags.filter { it[0].lowercase() == "l" }.map { it.toList() })
            assertEquals("ok", licence.content)
            assertNull(ReportTemplates.eventLabels(EventHintBundle(note), listOf("#", " ")))
        }
}
