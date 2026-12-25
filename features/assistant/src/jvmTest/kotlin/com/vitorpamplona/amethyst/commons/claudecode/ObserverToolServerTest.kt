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
package com.vitorpamplona.amethyst.commons.claudecode

import com.vitorpamplona.amethyst.commons.frontpage.FrontPagePrintJob
import com.vitorpamplona.amethyst.commons.frontpage.FrontPageRun
import com.vitorpamplona.amethyst.commons.frontpage.ObserverStatus
import com.vitorpamplona.amethyst.commons.frontpage.PrintStep
import com.vitorpamplona.amethyst.commons.frontpage.PrintTrigger
import com.vitorpamplona.amethyst.commons.frontpage.SavedEdition
import com.vitorpamplona.amethyst.commons.frontpage.WritePhase
import com.vitorpamplona.amethyst.commons.frontpage.WriterFailure
import com.vitorpamplona.amethyst.commons.frontpage.WritingEffort
import com.vitorpamplona.amethyst.commons.model.nipFBScheduledTasks.ScheduleEdit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ObserverToolServerTest {
    private fun edition(
        day: String,
        published: Boolean = false,
        sha: String? = "abc",
        printedBy: String? = null,
        namesPlace: Boolean = false,
    ) = SavedEdition(day = day, code = "c", printedAt = 1, model = "m", sha256 = sha, published = published, printedBy = printedBy, namesPlace = namesPlace, headline = "Big news", costUsd = 0.123)

    @Test
    fun onlyEditionsPrintedHereAndNotOnTheSiteArePublishable() {
        val kept =
            listOf(
                edition("2026-12-01"),
                edition("2026-11-30", published = true),
                edition("2026-11-29", sha = null),
                edition("2026-11-28", printedBy = "other"),
                edition("2026-11-27", namesPlace = true),
            )
        assertEquals(listOf("2026-12-01"), ObserverToolServer.publishable(kept).map { it.day })
    }

    @Test
    fun anEditionReadsAsOneLine() {
        val line = ObserverToolServer.editionLine(edition("2026-12-01", published = true))
        assertEquals("2026-12-01 — “Big news” · m · cost $0.12 · on the public site", line)
    }

    @Test
    fun progressSaysWhereThePrintIs() {
        val job = FrontPagePrintJob(account = "a", trigger = PrintTrigger.MANUAL, startedAt = 1_000)
        val writing = ObserverToolServer.progressText(FrontPageRun.Running(PrintStep.Write(round = 1, chars = 900, phase = WritePhase.WRITING, section = "Markets")), job, ObserverStatus.Idle, 1_090)
        assertEquals("Printing (started 1 min 30 s ago): the AI is writing “Markets”, 900 characters so far.", writing)
        assertTrue(ObserverToolServer.progressText(FrontPageRun.Idle, null, ObserverStatus.Idle, 0).startsWith("Nothing"))
        val failed = ObserverToolServer.progressText(FrontPageRun.Failed(WriterFailure.NO_CREDIT, 402, "out of credits"), null, ObserverStatus.Idle, 0)
        assertEquals("The last print failed: no credit (HTTP 402): out of credits.", failed)
    }

    @Test
    fun sectionsSkipTheMastheadAndCarryALede() {
        val html =
            """
            <html><body><h1>The Nostr Observer</h1>
            <article><h2>Relays get faster</h2><p>Operators   report a doubling.</p></article>
            <section><h3>Weather</h3></section></body></html>
            """.trimIndent()
        assertEquals(listOf("- Relays get faster: Operators report a doubling.", "  - Weather"), ObserverToolServer.sectionsOf(html))
    }

    @Test
    fun printingAndPublishingAskEveryTime() {
        assertEquals(
            setOf("generate_observer", "publish_observer", "cancel_observer", "set_observer_schedule", "set_observer_model"),
            ObserverToolServer.SPEC.alwaysAsk,
        )
        assertEquals(listOf("observer_status", "observer_progress", "read_observer_edition"), ObserverToolServer.SPEC.readOnly)
    }

    @Test
    fun readsTheScheduleTime() {
        assertEquals(7 to 30, ObserverToolServer.clockOf("07:30"))
        assertEquals(7 to 5, ObserverToolServer.clockOf(" 7:05 "))
        assertEquals(19 to 0, ObserverToolServer.clockOf("19h00"))
        assertEquals(null, ObserverToolServer.clockOf("24:00"))
        assertEquals(null, ObserverToolServer.clockOf("7:60"))
        assertEquals(null, ObserverToolServer.clockOf("seven"))
        assertEquals("07:05", ObserverToolServer.clockText(7 to 5))
    }

    @Test
    fun readsTheEffort() {
        assertEquals(WritingEffort.DEEP, ObserverToolServer.effortOf("Deep"))
        assertEquals(WritingEffort.STANDARD, ObserverToolServer.effortOf("standard"))
        assertEquals(null, ObserverToolServer.effortOf("max"))
    }

    @Test
    fun saysWhyAScheduleEditDidNotSave() {
        assertEquals(null, ObserverToolServer.editProblem(ScheduleEdit.Unchanged))
        assertEquals(null, ObserverToolServer.editProblem(null))
        assertTrue(ObserverToolServer.editProblem(ScheduleEdit.NoWriteRelays)!!.contains("outbox"))
        assertTrue(ObserverToolServer.editProblem(ScheduleEdit.CannotSign)!!.startsWith("Not saved"))
    }
}
