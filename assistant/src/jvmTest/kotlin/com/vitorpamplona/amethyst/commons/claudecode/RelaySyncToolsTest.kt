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

import com.vitorpamplona.amethyst.commons.relays.eventsync.CopyRefusals
import com.vitorpamplona.amethyst.commons.relays.eventsync.CopyTargetState
import com.vitorpamplona.amethyst.commons.relays.eventsync.EventSync
import com.vitorpamplona.amethyst.commons.relays.eventsync.EventSync.LiveSyncActivity
import com.vitorpamplona.amethyst.commons.relays.eventsync.EventSync.LiveSyncActivity.ConnectionStatus
import com.vitorpamplona.amethyst.commons.relays.eventsync.EventSync.LiveSyncActivity.DestinationRelayInfo
import com.vitorpamplona.amethyst.commons.relays.eventsync.EventSync.LiveSyncActivity.SourceRelayInfo
import com.vitorpamplona.amethyst.commons.relays.eventsync.SyncDates
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** What the assistant is told about a Relay Sync. */
class RelaySyncToolsTest {
    private val paid = NormalizedRelayUrl("wss://paid.example/")
    private val quiet = NormalizedRelayUrl("wss://quiet.example/")
    private val fine = NormalizedRelayUrl("wss://fine.example/")

    private fun source(
        name: String,
        status: ConnectionStatus,
    ) = SourceRelayInfo(NormalizedRelayUrl("wss://$name.example/"), status, 0, 0)

    private fun activity(sources: List<SourceRelayInfo> = emptyList()) =
        LiveSyncActivity(
            emptyList(),
            sources,
            listOf(
                DestinationRelayInfo(paid, 400, 0, refusals = CopyRefusals(312, mapOf("restricted: payment required" to 300, "blocked: spam" to 12))),
                DestinationRelayInfo(fine, 400, 400),
            ),
            listOf(DestinationRelayInfo(paid, 400, 0, refusals = CopyRefusals(312, mapOf("restricted: payment required" to 300, "blocked: spam" to 12)))),
            listOf(DestinationRelayInfo(quiet, 10, 0, CopyTargetState.NOT_ANSWERING)),
        )

    @Test
    fun itSaysWhoRefusedHowMuchAndWhy() {
        val text = RelaySyncReport.of(EventSync.SyncState.Done(400, 800, 400, 5_000), activity(), null, "UTC")
        assertTrue("wss://paid.example/ refused 312 events: “restricted: payment required” (300), “blocked: spam” (12)" in text, text)
        assertTrue("Your relays that refused events (1)" in text, "once, though it is in two lists: $text")
        assertTrue("Your relays not answering now (1): wss://quiet.example/." in text, text)
        assertFalse("fine.example" in text, text)
    }

    @Test
    fun itSaysWhichSourcesQuitAndWhichWereNeverThere() {
        val sources =
            listOf(
                source("closed", ConnectionStatus.Stopped(ConnectionStatus.Stopped.Why.CLOSED, "blocked: members only")),
                source("silent", ConnectionStatus.Stopped(ConnectionStatus.Stopped.Why.SILENT, null)),
                source("done", ConnectionStatus.Completed),
            ) + (1..40).map { source("gone$it", ConnectionStatus.Error("no “route”\nto host")) }
        val text = RelaySyncReport.of(EventSync.SyncState.Running(10, 50, 1, 2, 3), activity(sources), null, "UTC")
        assertTrue("wss://closed.example/ ended the request: “blocked: members only”" in text, text)
        assertTrue("wss://silent.example/ went quiet" in text, text)
        assertTrue("(common: many it has seen are long gone) (40)" in text && "and 25 more" in text, text)
        assertTrue("“no \"route\" to host”" in text, "its words stay inside our quotes: $text")
        assertFalse("done.example" in text, text)
    }

    @Test
    fun nothingWrongIsNothingSaid() {
        val text = RelaySyncReport.of(EventSync.SyncState.Done(1, 1, 1, 5_000), LiveSyncActivity(), null, "UTC")
        assertEquals("Done in 5 s (all dates): 1 events found, 1 sent, 1 accepted as new.", text)
    }

    @Test
    fun datesReadAsTheUserWouldSayThem() {
        val first = AssistantTime.parseIso("2026-01-01", "UTC")
        assertEquals("all dates", RelaySyncReport.dates(SyncDates.ALL_TIME, "UTC"))
        assertEquals("the last 1 day", RelaySyncReport.dates(SyncDates.Last(1), "UTC"))
        assertEquals("since 2026-01-01", RelaySyncReport.dates(SyncDates.Range(since = first), "UTC"))
        assertEquals("from 2026-01-01 to 2026-02-01", RelaySyncReport.dates(SyncDates.Range(first, AssistantTime.parseIso("2026-02-01T23:59:59", "UTC")), "UTC"))
        assertEquals("until 2026-02-01 00:00", RelaySyncReport.dates(SyncDates.Range(until = AssistantTime.parseIso("2026-02-01T00:00", "UTC")), "UTC"), "that day is not part of it")
        assertEquals("until 2026-02-01 12:30", RelaySyncReport.dates(SyncDates.Range(until = AssistantTime.parseIso("2026-02-01T12:30", "UTC")), "UTC"))
    }
}
