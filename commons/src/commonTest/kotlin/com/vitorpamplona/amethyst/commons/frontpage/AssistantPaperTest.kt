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
package com.vitorpamplona.amethyst.commons.frontpage

import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip5aStaticWebsites.NamedSiteEvent
import com.vitorpamplona.quartz.nip5aStaticWebsites.observer.ObserverEdition
import com.vitorpamplona.quartz.nip5aStaticWebsites.observer.ObserverSite
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Which site that tags the reader is their morning paper: only the named runner's, for them. */
class AssistantPaperTest {
    /** 2026-11-12T12:00:00Z. */
    private val noon = 1_794_484_800L
    private val day = 86_400L

    private val reader = NostrSignerInternal(KeyPair())
    private val assistant = NostrSignerInternal(KeyPair())
    private val stranger = NostrSignerInternal(KeyPair())

    private fun entry(printedAt: Long) =
        ObserverEdition(
            day = ObserverSite.utcDay(printedAt),
            path = ObserverSite.dayPath(ObserverSite.utcDay(printedAt)),
            sha256 = "a".repeat(64),
            printedAt = printedAt,
        )

    private suspend fun site(
        by: NostrSignerInternal,
        forReader: String?,
        editions: List<ObserverEdition> = listOf(entry(noon - day), entry(noon)),
    ): NamedSiteEvent = by.sign(ObserverSite.build(editions, "0".repeat(64), "1".repeat(64), null, emptyList(), noon, ObserverSite.latestDay(noon), forReader))

    @Test
    fun theNamedRunnersSiteForTheReaderIsTheirPaper() =
        runTest {
            assertTrue(AssistantPaper.isPaper(site(assistant, reader.pubKey), assistant.pubKey, reader.pubKey))
        }

    @Test
    fun noRunnerMeansNoPaper() =
        runTest {
            assertFalse(AssistantPaper.isPaper(site(assistant, reader.pubKey), null, reader.pubKey))
        }

    @Test
    fun aStrangersSiteThatTagsTheReaderIsJustASite() =
        runTest {
            assertFalse(AssistantPaper.isPaper(site(stranger, reader.pubKey), assistant.pubKey, reader.pubKey))
        }

    @Test
    fun theRunnersSiteForSomeoneElseIsNotThisReadersPaper() =
        runTest {
            assertFalse(AssistantPaper.isPaper(site(assistant, stranger.pubKey), assistant.pubKey, reader.pubKey))
        }

    @Test
    fun theNewestDayIsTheLatestDatedEdition() =
        runTest {
            assertEquals(ObserverSite.utcDay(noon), AssistantPaper.newestDay(site(assistant, reader.pubKey)))
            assertNull(AssistantPaper.newestDay(site(assistant, reader.pubKey, editions = emptyList())))
        }
}
